// Thoreau's macOS notifications (ADR 0221): every call into UNUserNotificationCenter and every block and delegate
// method macOS calls. macOS's threads (GCD queues) only run this native code: they put an event into a queue, and a
// Java thread of Thoreau's own takes it with sluideNextEvent. No Java code runs on a thread macOS owns: JFR suspends
// Java threads with pthread_kill, which fails on GCD threads and aborts the JVM.
//
// Every function and block that messages Objective-C runs in an autorelease pool and catches what it raises: an
// Objective-C exception that leaves native code ends the process.

#import <Foundation/Foundation.h>
#import <UserNotifications/UserNotifications.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>

// Return codes of the exported functions.
#define SLUIDE_OK 0
#define SLUIDE_NO_BUNDLE 1
#define SLUIDE_EXCEPTION 2
#define SLUIDE_NOT_SET_UP 3

// Event kinds.
#define SLUIDE_ANSWERED 1
#define SLUIDE_SETTINGS 2
#define SLUIDE_CLICKED 3

#define SLUIDE_TEXT_SIZE 512
#define SLUIDE_QUEUE_SIZE 128

// One event, mirrored by NativeEvent in Kotlin. The int64_t comes first, so that no field needs padding before it.
typedef struct {
    int64_t number;   // answered: the error's code; settings: the authorization status
    int32_t kind;     // SLUIDE_ANSWERED, SLUIDE_SETTINGS or SLUIDE_CLICKED
    int32_t granted;  // answered: 1 when granted
    int32_t hasError; // answered: 1 when macOS gave an error
    char text[SLUIDE_TEXT_SIZE]; // answered: the error's domain; clicked: the identifier; UTF-8, NUL-terminated
} SluideEvent;

typedef void (^SluideAuthorizationHandler)(BOOL granted, NSError * _Nullable error);
typedef void (^SluideSettingsHandler)(UNNotificationSettings *settings);

// Runs body in an autorelease pool and turns whatever it raises into SLUIDE_EXCEPTION.
static int32_t guarded(int32_t (^body)(void)) {
    int32_t result = SLUIDE_EXCEPTION;
    @autoreleasepool {
        @try {
            result = body();
        } @catch (NSException *exception) {
            result = SLUIDE_EXCEPTION;
        } @catch (id exception) {
            result = SLUIDE_EXCEPTION;
        }
    }
    return result;
}

// The queue: a ring under a lock, and a semaphore that counts its events. A full queue drops the new event.
static pthread_mutex_t queueLock = PTHREAD_MUTEX_INITIALIZER;
static SluideEvent ring[SLUIDE_QUEUE_SIZE];
static int queueHead = 0;
static int queueCount = 0;

static dispatch_semaphore_t available(void) {
    static dispatch_semaphore_t semaphore;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        semaphore = dispatch_semaphore_create(0);
    });
    return semaphore;
}

static void enqueue(const SluideEvent *event) {
    BOOL added = NO;
    pthread_mutex_lock(&queueLock);
    if (queueCount < SLUIDE_QUEUE_SIZE) {
        ring[(queueHead + queueCount) % SLUIDE_QUEUE_SIZE] = *event;
        queueCount++;
        added = YES;
    }
    pthread_mutex_unlock(&queueLock);
    if (added) dispatch_semaphore_signal(available());
}

// Copies text as UTF-8, cut before a character that would not fit, never past the field.
static void copyText(SluideEvent *event, NSString *text) {
    memset(event->text, 0, SLUIDE_TEXT_SIZE);
    const char *utf8 = text.UTF8String;
    if (utf8 == NULL) return;
    size_t length = strlen(utf8);
    if (length > SLUIDE_TEXT_SIZE - 1) {
        length = SLUIDE_TEXT_SIZE - 1;
        // utf8[length] is the first byte left out: while it continues a character, leave that character out too.
        while (length > 0 && (((unsigned char) utf8[length]) & 0xC0) == 0x80) length--;
    }
    memcpy(event->text, utf8, length);
}

static SluideAuthorizationHandler authorizationHandler(void) {
    return ^(BOOL granted, NSError * _Nullable error) {
        guarded(^int32_t {
            SluideEvent event;
            memset(&event, 0, sizeof event);
            event.kind = SLUIDE_ANSWERED;
            event.granted = granted ? 1 : 0;
            if (error != nil) {
                event.hasError = 1;
                event.number = (int64_t) error.code;
                copyText(&event, error.domain);
            }
            enqueue(&event);
            return SLUIDE_OK;
        });
    };
}

static SluideSettingsHandler settingsHandler(void) {
    return ^(UNNotificationSettings *settings) {
        guarded(^int32_t {
            SluideEvent event;
            memset(&event, 0, sizeof event);
            event.kind = SLUIDE_SETTINGS;
            // Nil settings: UNAuthorizationStatusNotDetermined.
            event.number = settings != nil ? (int64_t) settings.authorizationStatus : 0;
            enqueue(&event);
            return SLUIDE_OK;
        });
    };
}

@interface SluideNotificationDelegate : NSObject <UNUserNotificationCenterDelegate>
@end

@implementation SluideNotificationDelegate

// Shows a notification while Thoreau is the active app too (another of its windows has the focus).
- (void)userNotificationCenter:(UNUserNotificationCenter *)center
       willPresentNotification:(UNNotification *)notification
         withCompletionHandler:(void (^)(UNNotificationPresentationOptions options))completionHandler {
    guarded(^int32_t {
        if (completionHandler != nil) {
            completionHandler(UNNotificationPresentationOptionBanner | UNNotificationPresentationOptionList);
        }
        return SLUIDE_OK;
    });
}

// Queues the click of the request's identifier, then completes: once, also when reading the response fails.
- (void)userNotificationCenter:(UNUserNotificationCenter *)center
didReceiveNotificationResponse:(UNNotificationResponse *)response
         withCompletionHandler:(void (^)(void))completionHandler {
    guarded(^int32_t {
        if (response == nil) return SLUIDE_OK;
        NSString *identifier = response.notification.request.identifier;
        if (identifier == nil) return SLUIDE_OK;
        SluideEvent event;
        memset(&event, 0, sizeof event);
        event.kind = SLUIDE_CLICKED;
        copyText(&event, identifier);
        enqueue(&event);
        return SLUIDE_OK;
    });
    guarded(^int32_t {
        if (completionHandler != nil) completionHandler();
        return SLUIDE_OK;
    });
}

@end

// Set up once per process; the delegate is kept, as the center holds it weakly.
static UNUserNotificationCenter *sharedCenter = nil;
static SluideNotificationDelegate *delegate = nil;

static UNUserNotificationCenter *setUpCenter(void) {
    @synchronized ([SluideNotificationDelegate class]) {
        return sharedCenter;
    }
}

// Whether the main bundle is an app: its path ends in .app and it has an identifier. Elsewhere (the plain jar, the
// Gradle test JVM) currentNotificationCenter raises; some JDKs' java has a bundle identifier, but its folder is no app.
static BOOL isAppBundle(NSString *path, NSString *identifier) {
    return [path hasSuffix:@".app"] && identifier != nil;
}

// Gets the center and sets the delegate, only from an app bundle.
int32_t sluideSetUp(void) {
    return guarded(^int32_t {
        @synchronized ([SluideNotificationDelegate class]) {
            if (sharedCenter != nil) return SLUIDE_OK;
            NSBundle *bundle = [NSBundle mainBundle];
            if (!isAppBundle(bundle.bundlePath, bundle.bundleIdentifier)) return SLUIDE_NO_BUNDLE;
            if (delegate == nil) delegate = [[SluideNotificationDelegate alloc] init];
            UNUserNotificationCenter *found = [UNUserNotificationCenter currentNotificationCenter];
            found.delegate = delegate;
            sharedCenter = found;
            return SLUIDE_OK;
        }
    });
}

// Asks for alerts (no sound, no badge); the answer comes as an SLUIDE_ANSWERED event.
int32_t sluideRequestAuthorization(void) {
    return guarded(^int32_t {
        UNUserNotificationCenter *current = setUpCenter();
        if (current == nil) return SLUIDE_NOT_SET_UP;
        [current requestAuthorizationWithOptions:UNAuthorizationOptionAlert completionHandler:authorizationHandler()];
        return SLUIDE_OK;
    });
}

// Reads the stored permission; it comes as an SLUIDE_SETTINGS event.
int32_t sluideReadSettings(void) {
    return guarded(^int32_t {
        UNUserNotificationCenter *current = setUpCenter();
        if (current == nil) return SLUIDE_NOT_SET_UP;
        [current getNotificationSettingsWithCompletionHandler:settingsHandler()];
        return SLUIDE_OK;
    });
}

// Shows title and body (UTF-8) under identifier, at once and without a sound.
int32_t sluidePost(const char *identifier, const char *title, const char *body) {
    return guarded(^int32_t {
        UNUserNotificationCenter *current = setUpCenter();
        if (current == nil) return SLUIDE_NOT_SET_UP;
        UNMutableNotificationContent *content = [[UNMutableNotificationContent alloc] init];
        content.title = [NSString stringWithUTF8String:title];
        content.body = [NSString stringWithUTF8String:body];
        content.sound = nil;
        UNNotificationRequest *request =
            [UNNotificationRequest requestWithIdentifier:[NSString stringWithUTF8String:identifier]
                                                 content:content
                                                 trigger:nil];
        [current addNotificationRequest:request withCompletionHandler:nil];
        return SLUIDE_OK;
    });
}

// Waits up to timeoutMillis for the next event and copies it into event: 1 when it did, 0 on a timeout.
int32_t sluideNextEvent(SluideEvent *event, int32_t timeoutMillis) {
    if (event == NULL) return 0;
    dispatch_time_t deadline = dispatch_time(DISPATCH_TIME_NOW, (int64_t) timeoutMillis * (int64_t) NSEC_PER_MSEC);
    if (dispatch_semaphore_wait(available(), deadline) != 0) return 0;
    pthread_mutex_lock(&queueLock);
    *event = ring[queueHead];
    queueHead = (queueHead + 1) % SLUIDE_QUEUE_SIZE;
    queueCount--;
    pthread_mutex_unlock(&queueLock);
    return 1;
}

// --- Test entry points: they exist only for UserNotificationsTest (macOS), which has neither an app bundle nor the
// permission. Each drives the real blocks or delegate from a GCD worker thread, as macOS does.

// Runs body on a GCD worker and waits for it: 1 when it ran on a thread other than the caller's, 0 when on the
// caller's, -1 when it did not end within 10 s. dispatch_async, not dispatch_sync: the latter may run the block on
// the calling thread.
static int32_t onWorkerThread(void (^body)(void)) {
    pthread_t caller = pthread_self();
    __block int32_t other = 0;
    dispatch_semaphore_t done = dispatch_semaphore_create(0);
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_DEFAULT, 0), ^{
        other = pthread_equal(pthread_self(), caller) ? 0 : 1;
        body();
        dispatch_semaphore_signal(done);
    });
    if (dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 10 * (int64_t) NSEC_PER_SEC)) != 0) return -1;
    return other;
}

// The authorization block's answer: granted, and an NSError of domain (UTF-8) and code when domain is not NULL.
// As onWorkerThread, or -2 when the domain could not be read.
int32_t sluideTestAnswer(int32_t granted, const char *domain, int64_t code) {
    __block NSString *errorDomain = nil;
    int32_t read = guarded(^int32_t {
        if (domain != NULL) errorDomain = [NSString stringWithUTF8String:domain];
        return SLUIDE_OK;
    });
    if (read != SLUIDE_OK) return -2;
    return onWorkerThread(^{
        guarded(^int32_t {
            NSError *error = nil;
            if (errorDomain != nil) error = [NSError errorWithDomain:errorDomain code:(NSInteger) code userInfo:nil];
            authorizationHandler()(granted != 0, error);
            return SLUIDE_OK;
        });
    });
}

// The settings block with nil settings.
int32_t sluideTestSettings(void) {
    return onWorkerThread(^{
        UNNotificationSettings *none = nil;
        settingsHandler()(none);
    });
}

// The delegate's willPresent without a notification: the options it passed to its handler, -1 when it did not call
// it. otherThread (may be NULL) gets onWorkerThread's answer.
int64_t sluideTestPresent(int32_t *otherThread) {
    __block int64_t options = -1;
    int32_t other = onWorkerThread(^{
        guarded(^int32_t {
            SluideNotificationDelegate *instance = [[SluideNotificationDelegate alloc] init];
            UNUserNotificationCenter *noCenter = nil;
            UNNotification *noNotification = nil;
            [instance userNotificationCenter:noCenter
                     willPresentNotification:noNotification
                       withCompletionHandler:^(UNNotificationPresentationOptions given) {
                options = (int64_t) given;
            }];
            return SLUIDE_OK;
        });
    });
    if (otherThread != NULL) *otherThread = other;
    return options;
}

// The delegate's didReceive without a real response: how often it called its handler. A nil response unless raising
// is not 0; then a plain NSObject posing as the response, which raises when read (unrecognized selector).
// otherThread as above.
int32_t sluideTestReceive(int32_t raising, int32_t *otherThread) {
    __block int32_t calls = 0;
    int32_t other = onWorkerThread(^{
        guarded(^int32_t {
            SluideNotificationDelegate *instance = [[SluideNotificationDelegate alloc] init];
            UNUserNotificationCenter *noCenter = nil;
            UNNotificationResponse *response = nil;
            if (raising != 0) response = (UNNotificationResponse *) [[NSObject alloc] init];
            [instance userNotificationCenter:noCenter
              didReceiveNotificationResponse:response
                       withCompletionHandler:^{
                calls++;
            }];
            return SLUIDE_OK;
        });
    });
    if (otherThread != NULL) *otherThread = other;
    return calls;
}

// Raises an NSException inside the guard the exported functions use: its return code.
int32_t sluideTestRaise(void) {
    return guarded(^int32_t {
        [[NSException exceptionWithName:@"SluideTestException" reason:@"raised by the test" userInfo:nil] raise];
        return SLUIDE_OK;
    });
}

// The bundle rule of sluideSetUp for path and identifier (UTF-8, either may be NULL): 1 for an app bundle, 0 if not,
// -2 when they could not be read.
int32_t sluideTestIsAppBundle(const char *path, const char *identifier) {
    __block BOOL app = NO;
    int32_t code = guarded(^int32_t {
        NSString *bundlePath = path != NULL ? [NSString stringWithUTF8String:path] : nil;
        NSString *bundleIdentifier = identifier != NULL ? [NSString stringWithUTF8String:identifier] : nil;
        app = isAppBundle(bundlePath, bundleIdentifier);
        return SLUIDE_OK;
    });
    if (code != SLUIDE_OK) return -2;
    return app ? 1 : 0;
}
