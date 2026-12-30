package dev.sluide.osnotifications

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/** Size of a block literal on 64-bit: isa, flags and reserved, invoke, descriptor. */
private const val BLOCK_SIZE = 32L

/** Where a block literal keeps its invoke function. */
private const val BLOCK_INVOKE = 16L

/** `BLOCK_IS_GLOBAL`: the runtime never copies or frees the literal. */
private const val BLOCK_IS_GLOBAL = 1 shl 28

/**
 * A global block literal (ADR 0221) that calls [invoke] with the block as its first argument. The literal, its
 * descriptor and [invoke] stay referenced as long as this object: keep it for as long as the block may be called.
 */
internal class GlobalBlock(
    private val invoke: Callback,
    isa: Pointer,
) {
    private val descriptor =
        Memory(16).apply {
            setLong(0, 0)
            setLong(8, BLOCK_SIZE)
        }

    /** The block, as Objective-C methods take it. */
    val pointer: Pointer =
        Memory(BLOCK_SIZE).apply {
            setPointer(0, isa)
            setInt(8, BLOCK_IS_GLOBAL)
            setInt(12, 0)
            setPointer(BLOCK_INVOKE, CallbackReference.getFunctionPointer(invoke))
            setPointer(24, descriptor)
        }
}

/**
 * The Objective-C runtime through JNA (ADR 0221). `objc_msgSend` is called through [Function] with an argument array,
 * which JNA passes as a fixed prototype of the arguments' types, never as a variadic call: on arm64 the two calling
 * conventions differ. Arguments are `Pointer`, `Long` (`NSUInteger`, `NSInteger`), byte arrays (C strings), callbacks
 * or `null`. The libraries load at the first use, which throws an `Error` on other systems.
 */
internal object ObjC {
    private val objc = NativeLibrary.getInstance("objc")
    private val msgSend = objc.getFunction("objc_msgSend")
    private val getClass = objc.getFunction("objc_getClass")
    private val registerName = objc.getFunction("sel_registerName")
    private val poolPush = objc.getFunction("objc_autoreleasePoolPush")
    private val poolPop = objc.getFunction("objc_autoreleasePoolPop")

    /** The isa of global blocks: the address of `_NSConcreteGlobalBlock`, not its content. */
    private val globalBlockClass =
        NativeLibrary
            .getInstance(
                "System",
            ).getGlobalVariableAddress("_NSConcreteGlobalBlock")

    init {
        // Loaded so that objc_getClass finds NSString, NSBundle and NSObject.
        NativeLibrary.getInstance("Foundation")
    }

    /** A function of the runtime, e.g. `objc_allocateClassPair`. */
    fun runtime(name: String): Function = objc.getFunction(name)

    fun cls(name: String): Pointer = getClass.invokePointer(arrayOf(name)) ?: error("No Objective-C class $name")

    fun sel(name: String): Pointer = registerName.invokePointer(arrayOf(name))

    fun send(
        receiver: Pointer?,
        selector: String,
        vararg args: Any?,
    ): Pointer? = msgSend.invokePointer(arrayOf(receiver, sel(selector), *args))

    fun sendLong(
        receiver: Pointer?,
        selector: String,
    ): Long = msgSend.invokeLong(arrayOf(receiver, sel(selector)))

    fun sendVoid(
        receiver: Pointer?,
        selector: String,
        vararg args: Any?,
    ) = msgSend.invokeVoid(arrayOf(receiver, sel(selector), *args))

    /** An autoreleased `NSString` of [text]. */
    fun nsString(text: String): Pointer? =
        send(cls("NSString"), "stringWithUTF8String:", Native.toByteArray(text, "UTF-8"))

    /** The text of [nsString], `null` for nil. */
    fun string(nsString: Pointer?): String? = nsString?.let { send(it, "UTF8String") }?.getString(0, "UTF-8")

    /** Runs [block] in an autorelease pool: the threads that call in have none of their own. */
    fun <T> withPool(block: () -> T): T {
        val pool = poolPush.invokePointer(arrayOf<Any?>())
        try {
            return block()
        } finally {
            poolPop.invokeVoid(arrayOf(pool))
        }
    }

    fun globalBlock(invoke: Callback) = GlobalBlock(invoke, globalBlockClass)
}

/** Calls a block macOS handed in through its invoke function, with the block itself as the first argument. */
internal fun callBlock(
    block: Pointer,
    vararg args: Any?,
) = Function.getFunction(block.getPointer(BLOCK_INVOKE)).invokeVoid(arrayOf(block, *args))
