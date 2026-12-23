// The page of the maximized view (FigureView, ADR 0219): shows one figure at a time, which preview.js zooms, and moves it
// with the pointer. Extends the window.sluide of preview.js: figureView.show, which Kotlin calls.
(function () {
    // How far the pointer moves, in CSS pixels, before a press is a drag and no click.
    var DRAG = 4;

    // From here on no script runs but this page's, which is there already: a drawing brings what its document has, and its
    // handlers (onclick, onerror) would run.
    var policy = document.createElement('meta');
    policy.httpEquiv = 'Content-Security-Policy';
    policy.content = "script-src 'none'";
    document.head.appendChild(policy);

    // Where an image is loaded before it is shown, and measured: a page without any room, outside the body, as swap
    // replaces what is in there. An SVG image without a size of its own (only a viewBox) has no natural size to WebKit: it
    // answers with the width of what is around it, and with its view box where that has none, as FigureRasterizer has it,
    // which copies it. (An image outside a page has the view box too, but also if it has a width of its own.)
    var ruler = document.createElement('iframe');
    ruler.style.cssText = 'position: fixed; width: 0; height: 0; border: 0; visibility: hidden';
    document.documentElement.appendChild(ruler);

    // Calls then with the size the image html has at 100%, once it is loaded, null if it cannot be; at once and without a
    // size for a drawing, which preview.js measures itself.
    function measure(html, then) {
        var template = document.createElement('template');
        template.innerHTML = html;
        var image = template.content.firstElementChild;
        if (!image || image.tagName !== 'IMG') return then(null);
        var inside = ruler.contentDocument;
        var loading = inside.createElement('img');
        loading.onload = function () {
            // Lays the page out: a load can end before that, and the image then has the view box whatever its own size.
            loading.getBoundingClientRect();
            then({ width: loading.naturalWidth, height: loading.naturalHeight });
        };
        loading.onerror = function () { then(null); };
        loading.src = image.getAttribute('src');
        inside.body.replaceChildren(loading);
    }

    // Gives a drawing without a view box the one of its size at 100% (naturalSize in preview.js), so that its content is
    // scaled with it, as in a copy.
    function addViewBox(drawing) {
        var box = drawing.viewBox.baseVal;
        if (box && box.width) return;
        var drawn = drawing.getBoundingClientRect();
        var width = parseFloat(drawing.style.maxWidth) || drawn.width;
        if (width && drawn.height) drawing.setAttribute('viewBox', '0 0 ' + width + ' ' + drawn.height);
    }

    // Makes the links of a drawing that have only an xlink:href, which WebKit would follow, links to preview.js.
    function unifyLinks(drawing) {
        drawing.querySelectorAll('a').forEach(function (link) {
            var target = link.getAttributeNS('http://www.w3.org/1999/xlink', 'href');
            if (target && !link.hasAttribute('href')) link.setAttribute('href', target);
        });
    }

    // Counts the figures asked for: only the last one shows, whatever loads when.
    var asked = 0;

    // Which of them shows, null before the first.
    var shown = null;

    // Whether the next one that shows is fitted: one asked for so may have been overtaken by a change of it.
    var fitNext = false;

    function show(html, dark, fit) {
        var turn = ++asked;
        fitNext = fitNext || fit;
        measure(html, function (size) {
            if (turn !== asked) return;
            window.sluide.setDark(dark);
            window.sluide.swap(html);
            var figure = document.querySelector(document.body.getAttribute('data-zoom-target'));
            if (size) {
                // What preview.js takes as the size at 100%.
                figure.setAttribute('data-width', size.width);
                figure.setAttribute('data-height', size.height);
            } else if (figure && figure.viewBox) {
                addViewBox(figure);
                unifyLinks(figure);
            }
            shown = turn;
            if (fitNext) {
                fitNext = false;
                window.sluide.setZoom(null);
            } else {
                window.sluide.applyZoom();
                window.sluide.restoreScroll();
            }
        });
    }

    // Where the primary button was pressed and the page scrolled to then, null while it is up.
    var press = null;

    // Whether the pointer was moved so far since the last press that no click follows.
    var dragged = false;

    document.addEventListener('mousedown', function (event) {
        dragged = false;
        press = event.button === 0 &&
            { x: event.clientX, y: event.clientY, left: window.scrollX, top: window.scrollY };
    });
    document.addEventListener('mousemove', function (event) {
        if (!press) return;
        var x = event.clientX - press.x;
        var y = event.clientY - press.y;
        if (!dragged && Math.hypot(x, y) < DRAG) return;
        dragged = true;
        document.body.classList.add('panning');
        window.scrollTo(press.left - x, press.top - y);
    });
    document.addEventListener('mouseup', function () {
        press = null;
        document.body.classList.remove('panning');
    });

    // Before preview.js, which zooms at a click and opens links.
    window.addEventListener('click', function (event) {
        if (!dragged) return;
        dragged = false;
        event.stopPropagation();
        event.preventDefault();
    }, true);
    // WebKit follows a link at a middle click itself, without a click event: here it is a click like any other.
    document.addEventListener('auxclick', function (event) {
        if (event.button !== 1 || !event.target.closest || !event.target.closest('a[href]')) return;
        event.preventDefault();
        event.target.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    });
    // WebKit's own drag of an image or a link.
    document.addEventListener('dragstart', function (event) { event.preventDefault(); });

    // The body is as large as the view, or as the figure if that is larger.
    new ResizeObserver(function () {
        var view = document.documentElement;
        document.body.classList.toggle('pannable',
            view.scrollWidth > view.clientWidth || view.scrollHeight > view.clientHeight);
    }).observe(document.body);

    window.sluide.figureView = {
        // Shows the figure html (FigureContent), one <img>, or one <svg> in a <div>, in the colours of a dark or light
        // page: fitted if fit, or if one asked for so has not been shown yet, else at the zoom and the scroll position the
        // page has.
        show: show,

        // Whether the figure last asked for shows: until it has loaded, the one before does.
        showsLast: function () { return shown === asked; }
    };
})();
