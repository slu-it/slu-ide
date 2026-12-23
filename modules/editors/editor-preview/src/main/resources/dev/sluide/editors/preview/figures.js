// The figures of a page, its images and diagrams, for the view that maximizes one (FigureAssets, ADR 0219). Extends the
// window.sluide of preview.js: figures.list and figures.content, which Kotlin asks (PageFigures), and figuresChanged,
// which owners' scripts call. Shows the Maximize icon on the figure under the pointer; a click on it goes to
// sluideBridge.maximize.
//
// A figure is an element that says so, a block (a diagram), or any other <img> outside such blocks. What draws a block
// describes it by attributes, so that this script knows no diagram language:
// - data-figure: the selector of the drawing in the block, an <img> or an <svg>. If it matches several, the drawing is
//   the first that is rendered (a drawing per colour scheme, of which the stylesheet hides one);
// - data-figure-failed (optional): the selector of the error, which can match the block itself (a block that only shows
//   an error) or an element in it;
// - data-source (optional): what identifies the diagram, such as its source; else its first image does, rendered or
//   not, else its text.
// Selectors are matched as querySelectorAll does, so they may name the block too ("pre.mermaid > svg").
//
// Every figure in the document has a state, the first of these that applies:
// - hidden: it is not rendered (display: none, or in a closed <details>);
// - failed: the block has its error, even beside a drawing;
// - pending: the block has no drawing yet, or its image or the plain image is not loaded yet;
// - failed: its image could not be loaded;
// - hidden: a plain image is shown smaller than MIN_SIZE in either direction (an icon, a badge);
// - drawn.
(function () {
    // In CSS pixels.
    var MIN_SIZE = 48;

    // The icon's size (figures.css) and its distance from the corner of its figure.
    var ICON_SIZE = 24;
    var ICON_GAP = 6;

    // The elements of a drawing that hold text, and what a stylesheet of the document can give them, itself or through
    // what is around the drawing: the styles of text, which are inherited, and for HTML those of its box. Not its width
    // and height, which follow.
    var LABELS = 'text, text *, foreignObject, foreignObject *';
    var TEXT_STYLES = ['color', 'direction', 'font-family', 'font-feature-settings', 'font-kerning', 'font-size',
        'font-stretch', 'font-style', 'font-variant', 'font-weight', 'hyphens', 'letter-spacing', 'line-break',
        'line-height', 'list-style-position', 'list-style-type', 'overflow-wrap', 'tab-size', 'text-align',
        'text-indent', 'text-rendering', 'text-shadow', 'text-transform', 'white-space', 'word-break', 'word-spacing'];
    var BOX_STYLES = ['background-color', 'border-bottom', 'border-collapse', 'border-left', 'border-radius',
        'border-right', 'border-spacing', 'border-top', 'box-sizing', 'display', 'float', 'margin-bottom',
        'margin-left', 'margin-right', 'margin-top', 'max-height', 'max-width', 'min-height', 'min-width', 'opacity', 'overflow',
        'padding-bottom', 'padding-left', 'padding-right', 'padding-top', 'position', 'text-decoration',
        'vertical-align'];

    // The ids of the sources on the page, each hashed once: a data: URI can have 13 million characters.
    var ids = new Map();

    // The length of text and two hashes over all of its characters.
    function hash(text) {
        var a = 0xdeadbeef;
        var b = 0x41c6ce57;
        for (var i = 0; i < text.length; i++) {
            var code = text.charCodeAt(i);
            a = Math.imul(a ^ code, 0x9e3779b1);
            b = Math.imul(b ^ code, 0x5f356495);
        }
        return text.length + '-' + (a >>> 0).toString(16) + '-' + (b >>> 0).toString(16);
    }

    // The elements that are figures, in document order.
    function candidates() {
        return Array.from(document.querySelectorAll('[data-figure], img')).filter(function (element) {
            return !element.parentElement.closest('[data-figure]');
        });
    }

    function isBlock(element) {
        return element.hasAttribute('data-figure');
    }

    // What identifies a figure: the same before and after it is drawn, and in either colour scheme.
    function sourceOf(element) {
        if (element.hasAttribute('data-source')) return element.getAttribute('data-source');
        var image = isBlock(element) ? element.querySelector('img') : element;
        return image ? image.getAttribute('src') || '' : element.textContent;
    }

    // An SVG without a size of its own has the natural size it is laid out with.
    function imageState(image) {
        if (!image.complete) return 'pending';
        return image.naturalWidth > 0 ? 'drawn' : 'failed';
    }

    // The figure of a candidate: its element, its state (as above) and, if it has one, its drawing. checkVisibility, as
    // the content of a closed <details> has client rects.
    function figure(element) {
        var block = isBlock(element);
        var drawing = block ? drawingOf(element) : element;
        var state = 'hidden';
        if (element.checkVisibility()) state = block ? blockState(element, drawing) : plainState(element);
        return { element: element, state: state, drawing: drawing };
    }

    function plainState(image) {
        var state = imageState(image);
        var box = image.getBoundingClientRect();
        // Rounded, as the page's zoom leaves fractions (47.97 for 48).
        var small = Math.round(box.width) < MIN_SIZE || Math.round(box.height) < MIN_SIZE;
        return state === 'drawn' && small ? 'hidden' : state;
    }

    function drawingOf(block) {
        return Array.from(block.querySelectorAll(block.getAttribute('data-figure'))).find(function (element) {
            return element.checkVisibility();
        });
    }

    function blockState(block, drawing) {
        var error = block.getAttribute('data-figure-failed');
        if (error && (block.matches(error) || block.querySelector(error))) return 'failed';
        if (!drawing) return 'pending';
        return isImage(drawing) ? imageState(drawing) : 'drawn';
    }

    function isImage(element) {
        return element.tagName === 'IMG';
    }

    function figures() {
        return candidates().map(figure);
    }

    function list() {
        var known = new Map();
        var answer = figures().map(function (shown) {
            var source = sourceOf(shown.element);
            if (!known.has(source)) known.set(source, ids.has(source) ? ids.get(source) : hash(source));
            return { id: known.get(source), state: shown.state };
        });
        ids = known;
        return JSON.stringify(answer);
    }

    // An <img> of the source alone, made in a document that loads nothing.
    function imageHtml(image) {
        var copy = document.implementation.createHTMLDocument('').createElement('img');
        copy.setAttribute('alt', '');
        copy.setAttribute('src', image.getAttribute('src'));
        return copy.outerHTML;
    }

    function isSvgImage(image) {
        var source = image.getAttribute('src');
        return (/^data:/i.test(source) ? /^data:image\/svg\+xml[;,]/i : /^[^?#]*\.svg([?#]|$)/i).test(source);
    }

    // The page's zoom (1 for 100%), by which WebKit divides the lengths of an SVG element's own styles when asked for
    // them, though it draws them as they are: 1000px at the icon's path.
    function pageZoom() {
        return 1000 / parseFloat(getComputedStyle(icon.querySelector('path')).letterSpacing);
    }

    // The styles of these names for a stylesheet, the lengths times scale and to three digits: the page's zoom leaves
    // noise in the later ones (18.487497px for 18.4875px), by which an unchanged drawing would seem another. The offset
    // moves the ties away from lengths of few digits, which are common.
    function declarations(element, names, scale, priority) {
        var styles = getComputedStyle(element);
        return names.map(function (name) {
            var value = styles.getPropertyValue(name).replace(/\d+(\.\d+)?(?=px)/g, function (length) {
                return Math.round(length * scale * 1000 + 0.137) / 1000;
            });
            return name + ':' + value + priority;
        }).join(';');
    }

    // A copy of the drawing, an <svg> in a <div>, that lays out on a page without the document's stylesheets as it does
    // here: the <div> has the text styles around the drawing (its em lengths follow them), and each label those it has
    // here, by a rule of a stylesheet in the copy, one for all labels of the same styles.
    function drawingHtml(drawing) {
        var inert = document.implementation.createHTMLDocument('');
        var wrapper = inert.createElement('div');
        wrapper.setAttribute('style', declarations(drawing.parentElement, TEXT_STYLES, 1, ''));
        var copy = wrapper.appendChild(inert.importNode(drawing, true));
        var copies = copy.querySelectorAll(LABELS);
        var numbers = new Map();
        var zoom = pageZoom();
        drawing.querySelectorAll(LABELS).forEach(function (label, i) {
            var names = label instanceof HTMLElement ? TEXT_STYLES.concat(BOX_STYLES) : TEXT_STYLES;
            // What is in a <foreignObject> has no zoom to WebKit, itself included.
            var styles = declarations(label, names, label.closest('foreignObject') ? 1 : zoom, '!important');
            if (!numbers.has(styles)) numbers.set(styles, numbers.size);
            copies[i].setAttribute('data-figure-style', numbers.get(styles));
        });
        var sheet = copy.appendChild(inert.createElementNS('http://www.w3.org/2000/svg', 'style'));
        numbers.forEach(function (number, styles) {
            sheet.textContent += '[data-figure-style="' + number + '"]{' + styles + '}';
        });
        return wrapper.outerHTML;
    }

    function content(index) {
        var shown = figures()[index];
        if (!shown || shown.state !== 'drawn') return null;
        var image = isImage(shown.drawing);
        return JSON.stringify({
            html: image ? imageHtml(shown.drawing) : drawingHtml(shown.drawing),
            kind: image ? (isSvgImage(shown.drawing) ? 'svg' : 'bitmap') : 'drawing',
            dark: document.body.classList.contains('dark')
        });
    }

    // The icon: outside the body, so that no update of the page (sluide.morph, sluide.swap) touches it.
    var icon = document.createElement('div');
    icon.className = 'figure-maximize';
    icon.title = 'Maximize';
    // The letter spacing of the path is for pageZoom.
    icon.innerHTML = '<svg viewBox="0 0 24 24"><path style="letter-spacing: 1000px" d="M5,5H10V7H7V10H5V5M14,5H19V10H17' +
        'V7H14V5M17,14H19V19H14V17H17V14M10,17V19H5V14H7V17H10Z"/></svg>';
    document.documentElement.appendChild(icon);

    // The element of the figure the icon shows on, null while it does not show.
    var hovered = null;

    // Where the pointer is on the page, null while it is elsewhere, and whether the page moved under it since: it
    // scrolled, or its size or zoom changed.
    var pointer = null;
    var shifted = false;

    // The drawn figure at the viewport point (x, y): the pointer is on its drawing, not only in its block.
    function drawnAt(x, y) {
        var element = document.elementsFromPoint(x, y).find(function (hit) { return !icon.contains(hit); });
        // Of the listed ones, as a diagram's label can carry a data-figure of the user's.
        var candidate = candidates().find(function (listed) { return listed.contains(element); });
        var shown = candidate && figure(candidate);
        if (!shown || shown.state !== 'drawn') return null;
        var box = shown.drawing.getBoundingClientRect();
        return x >= box.left && x < box.right && y >= box.top && y < box.bottom ? shown : null;
    }

    // Shows the icon at the top right of what can be seen of the drawing: the part in the viewport and in every block
    // around it that cuts off what overflows it (a scrolling <pre>); whole in the viewport if that part is smaller.
    function show(shown) {
        var viewport = document.documentElement;
        var box = shown.drawing.getBoundingClientRect();
        var right = Math.min(box.right, viewport.clientWidth);
        var top = Math.max(box.top, 0);
        for (var around = shown.drawing.parentElement; around !== document.body; around = around.parentElement) {
            // An inline element, which has no clientWidth, cuts nothing off either.
            if (getComputedStyle(around).overflow === 'visible' || !around.clientWidth) continue;
            var clip = around.getBoundingClientRect();
            right = Math.min(right, clip.left + around.clientLeft + around.clientWidth);
            top = Math.max(top, clip.top + around.clientTop);
        }
        hovered = shown.element;
        icon.style.left = Math.max(right - ICON_GAP - ICON_SIZE, ICON_GAP) + 'px';
        icon.style.top = Math.min(top + ICON_GAP, viewport.clientHeight - ICON_GAP - ICON_SIZE) + 'px';
        icon.classList.add('shown');
    }

    function hide() {
        hovered = null;
        icon.classList.remove('shown');
    }

    // Shows the icon on the figure now under the pointer, if any.
    function update() {
        var shown = pointer && !shifted ? drawnAt(pointer.x, pointer.y) : null;
        if (shown) show(shown); else hide();
    }

    document.addEventListener('mousemove', function (event) {
        // After a scroll WebKit sends a move of its own to where the pointer is.
        if (shifted && pointer && pointer.x === event.clientX && pointer.y === event.clientY) return;
        shifted = false;
        pointer = { x: event.clientX, y: event.clientY };
        // The icon can reach beyond a figure of which the viewport shows little.
        if (!icon.contains(event.target)) update();
    });
    document.documentElement.addEventListener('mouseleave', function () {
        pointer = null;
        hide();
    });
    window.addEventListener('scroll', function () {
        shifted = true;
        hide();
    }, true);
    // Another size or zoom of the view: images may cross MIN_SIZE.
    window.addEventListener('resize', function () {
        shifted = true;
        window.sluide.figuresChanged();
    });

    icon.addEventListener('click', function () {
        // The list may have changed since the icon came up.
        var index = figures().findIndex(function (shown) {
            return shown.element === hovered && shown.state === 'drawn';
        });
        if (index >= 0 && window.sluideBridge) window.sluideBridge.maximize(index);
    });

    // An image that arrives, or fails to, after the page has loaded, and a fold opened or closed: these events do not
    // bubble.
    ['load', 'error', 'toggle'].forEach(function (type) {
        document.addEventListener(type, function () { window.sluide.figuresChanged(); }, true);
    });

    window.sluide.onUpdate(update);
    window.sluide.figures = {
        // The page's figures as a JSON string: [{"id": …, "state": "drawn" | "pending" | "failed" | "hidden"}]. The id
        // stands for the figure's source; the place in the list is the figure's index, as long as nothing else ran.
        list: list,
        // What the figure at index shows, as a JSON string {"html": …, "kind": "bitmap" | "svg" | "drawing",
        // "dark": …}: one <img>, or one <svg> in a <div>; null if it is not drawn.
        content: content
    };
    // For owners' scripts: what the page's figures show, or their states, changed other than by an update (a diagram
    // was drawn). Tells the view, which asks for the list if it needs it.
    window.sluide.figuresChanged = function () {
        update();
        if (window.sluideBridge && window.sluideBridge.figuresChanged) window.sluideBridge.figuresChanged();
    };
})();
