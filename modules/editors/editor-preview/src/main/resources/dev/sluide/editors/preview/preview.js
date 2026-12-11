// Behaviour of every preview page (PreviewPage, and the pages that HtmlPage builds) in PreviewFileView and
// ImageFileView. Kotlin calls window.sluide, which the owners' scripts loaded after this one extend (Mermaid's, the
// Markdown math's); link clicks and zoom changes go to window.sluideBridge, which the view sets once the page has
// loaded.
(function () {
    function top(element) {
        return element.getBoundingClientRect().top + window.scrollY;
    }

    // Zoom of a zoomable page (body class "zoomable": ImagePage, MermaidPreview, PlantUmlPage). The image or diagram
    // gets an explicit size in px: its natural size times the scale; a stack of parts (a PlantUML file's diagrams) is
    // zoomed as one, each of its parts so sized. zoom is null while it fits the view, else the fixed scale; scale is
    // the one last applied. Every change is reported to sluideBridge.zoomed, so that the view's toolbar follows.
    // The page's body says what zooms, by data attributes its owner sets (none: the page's image, fitted to the
    // window, zoomed by a click anywhere):
    // - data-zoom-target: the selector of what zooms;
    // - data-zoom-parts: the selector, within the target, of the parts sized as one stack;
    // - data-zoom-click: the selector of where a click zooms;
    // - data-zoom-fit="room": fitted into the room the page leaves it (below a note, beside error boxes).
    var MIN_SCALE = 0.1;
    var MAX_SCALE = 16;
    var MARGIN = 16;
    var zoom = null;
    var scale = 1;

    function isZoomable() {
        return document.body.classList.contains('zoomable');
    }

    function zoomData(name) {
        return document.body.getAttribute('data-zoom-' + name);
    }

    // What the zoom sizes: what the page names, else its image.
    function zoomTarget() {
        if (!isZoomable()) return null;
        return document.querySelector(zoomData('target') || 'img');
    }

    // The elements the zoom gives a size: the parts of a stack (a PlantUML file's images, both variants of each
    // diagram), else the target.
    function sizedParts(target) {
        var parts = zoomData('parts');
        return parts ? Array.prototype.slice.call(target.querySelectorAll(parts)) : [target];
    }

    // The target's size at 100%: a stack's, or its own.
    function targetSize(target) {
        return zoomData('parts') ? stackSize(target) : naturalSize(target);
    }

    // A stack's size at 100%: as wide as its widest shown part, as high as all of them; a part the theme hides does
    // not count. Error boxes and gaps keep their size and are not part of it.
    function stackSize(stack) {
        var width = 0;
        var height = 0;
        sizedParts(stack).forEach(function (image) {
            if (getComputedStyle(image).display === 'none') return;
            var size = naturalSize(image);
            if (!size) return;
            width = Math.max(width, size.width);
            height += size.height;
        });
        return width && height ? { width: width, height: height } : null;
    }

    // The target's size at 100%, remembered in data-width and data-height before the zoom first sizes it.
    function naturalSize(target) {
        if (!target.hasAttribute('data-width')) {
            var width;
            var height;
            if (target.tagName.toLowerCase() === 'img') {
                width = target.naturalWidth;
                height = target.naturalHeight;
                if (!width || !height) {
                    // An SVG without a size of its own: as large as it is laid out without ours.
                    target.style.width = '';
                    target.style.height = '';
                    var laidOut = target.getBoundingClientRect();
                    width = laidOut.width;
                    height = laidOut.height;
                }
            } else {
                // Mermaid's drawing is as wide as the max-width Mermaid sets; its height follows its view box.
                var box = target.viewBox && target.viewBox.baseVal;
                var drawn = target.getBoundingClientRect();
                width = parseFloat(target.style.maxWidth) || (box && box.width) || drawn.width;
                height = box && box.width ? width * box.height / box.width : drawn.height;
            }
            if (!width || !height) return null;
            target.setAttribute('data-width', width);
            target.setAttribute('data-height', height);
        }
        return {
            width: parseFloat(target.getAttribute('data-width')),
            height: parseFloat(target.getAttribute('data-height'))
        };
    }

    // The scale at which the target is visible as a whole, never above 1; below MIN_SCALE for huge content.
    function fitScale(target, size) {
        var width;
        var height;
        if (zoomData('fit') === 'room') {
            // Measured without the drawing: the room the page leaves it, below the note above it (and, of a stack,
            // beside its error boxes and gaps).
            sizedParts(target).forEach(function (part) {
                part.style.width = '0px';
                part.style.height = '0px';
            });
            var box = target.parentNode;
            var style = getComputedStyle(box);
            width = box.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
            height = window.innerHeight - document.body.getBoundingClientRect().height;
        } else {
            width = window.innerWidth - 2 * MARGIN;
            height = window.innerHeight - 2 * MARGIN;
        }
        // Whole pixels, so that no fraction overflows and shows a scrollbar; at least one (a tiny view).
        width = Math.max(1, Math.floor(width));
        height = Math.max(1, Math.floor(height));
        return Math.min(1, width / size.width, height / size.height);
    }

    function applyZoom() {
        // A view not laid out yet (e.g. a preview opened beside the source alone) has no room to fit into: the target
        // stays as it is until the view gets a size (resize).
        if (zoom === null && (window.innerWidth <= 0 || window.innerHeight <= 0)) return;
        var target = zoomTarget();
        var size = target && targetSize(target);
        if (!size) return;
        scale = zoom === null ? fitScale(target, size) : zoom;
        sizedParts(target).forEach(function (part) {
            var partSize = part === target ? size : naturalSize(part);
            if (!partSize) return;
            part.style.maxWidth = 'none';
            part.style.width = partSize.width * scale + 'px';
            part.style.height = partSize.height * scale + 'px';
        });
        document.body.classList.toggle('fitted', zoom === null);
        if (window.sluideBridge && window.sluideBridge.zoomed) window.sluideBridge.zoomed(scale, zoom === null);
    }

    // Sets the zoom to value (null: fit), keeping the point at (x, y) in the viewport where it is, if given. A fixed
    // value is trusted (the view clamps it, ZoomSteps.clamp), only kept from exceeding MAX_SCALE; one that is no size
    // is ignored.
    function setZoom(value, x, y) {
        if (value !== null && value !== undefined && !(value > 0)) return;
        var target = zoomTarget();
        var anchored = target && typeof x === 'number' && typeof y === 'number';
        var before = anchored ? target.getBoundingClientRect() : null;
        zoom = value === null || value === undefined ? null : Math.min(MAX_SCALE, value);
        applyZoom();
        if (!before || !before.width || !before.height) return;
        var after = target.getBoundingClientRect();
        var newX = after.left + (x - before.left) * after.width / before.width;
        var newY = after.top + (y - before.top) * after.height / before.height;
        window.scrollBy(newX - x, newY - y);
    }

    // Lays out the outermost of the given <details> anew, keeping the scroll position. JavaFX's WebKit keeps the open
    // height of a <details> closed while inside a closed one (as setAllOpen(false) closes them), which shows as a gap
    // below its line once its parent is opened. Closing innermost first does not avoid it (layout waits for the end
    // of the script); laying the tree out again from scratch drops that height.
    function relayout(details) {
        var outermost = [];
        for (var i = 0; i < details.length; i++) {
            if (!details[i].parentElement.closest('details')) outermost.push(details[i]);
        }
        var x = window.scrollX;
        var y = window.scrollY;
        for (var j = 0; j < outermost.length; j++) outermost[j].style.display = 'none';
        void document.body.offsetHeight;
        for (var k = 0; k < outermost.length; k++) outermost[k].style.display = '';
        window.scrollTo(x, y);
    }

    // Called after a change of the colour scheme; owners' scripts add theirs (Mermaid draws its diagrams again).
    var themeListeners = [];

    // In-place updates (ADR 0209): the view hands a new body (its content, as the page's body was built) to
    // sluide.morph or sluide.swap instead of loading the page again; the frame (head, body classes and attributes) is
    // the shown one's. Inline scripts of the new body do not run (the page's init calls are not part of it). Called
    // after each update, so that owners' scripts can do their part for the new nodes (draw diagrams, typeset math).
    var updateListeners = [];

    // The scroll position when the last swap began.
    var updateScroll = null;

    // The new body content as nodes, parsed as the page's body is.
    function parse(body) {
        var template = document.createElement('template');
        template.innerHTML = body;
        return template.content;
    }

    function isBlank(node) {
        return !!node && node.nodeType === 3 && !node.data.trim();
    }

    // Gives element the attributes of next; a <details> keeps its open state, the user's fold, while it stands for the
    // same node (equal data-path, both none counting as equal): children are paired by position, so after an insert
    // the element at a place may be another node's, which takes the open state the new page gives it.
    function syncAttributes(element, next) {
        var keepOpen = element.tagName === 'DETAILS' &&
            element.getAttribute('data-path') === next.getAttribute('data-path');
        var i;
        var name;
        for (i = element.attributes.length - 1; i >= 0; i--) {
            name = element.attributes[i].name;
            if (!next.hasAttribute(name) && !(keepOpen && name === 'open')) element.removeAttribute(name);
        }
        for (i = 0; i < next.attributes.length; i++) {
            name = next.attributes[i].name;
            var value = next.attributes[i].value;
            if (!(keepOpen && name === 'open') && element.getAttribute(name) !== value) element.setAttribute(name, value);
        }
    }

    // A drawing an owner's script made of an element (a diagram, a typeset formula) and marked with data-drawn, the
    // source it drew from: its nodes are the drawing's, not the page's, so it is kept or replaced whole, never diffed.
    function isDrawn(node) {
        return node.nodeType === 1 && node.hasAttribute('data-drawn');
    }

    // Whether the drawing shown stays for next: an element of the same tag whose source (its data-source, else its
    // text) is the one the drawing was made from.
    function keepsDrawing(shown, next) {
        if (!isDrawn(shown) || next.nodeType !== 1 || shown.tagName !== next.tagName) return false;
        var source = next.hasAttribute('data-source') ? next.getAttribute('data-source') : next.textContent;
        return shown.getAttribute('data-drawn') === source;
    }

    // Turns the children of shown into those of next, pairing them by position: an equal child stays as it is (with
    // the selection in it), one of the same kind is updated in place, any other replaced; extra ones are added or
    // removed. next's nodes are moved into the page.
    function morph(shown, next) {
        var old = shown.firstChild;
        var child = next.firstChild;
        while (child) {
            var following = child.nextSibling;
            if (!old) {
                shown.appendChild(child);
            } else if (keepsDrawing(old, child)) {
                // Its source's attributes move on (a block's data-line); the drawing's own (data-drawn, its size) stay.
                for (var i = 0; i < child.attributes.length; i++) {
                    old.setAttribute(child.attributes[i].name, child.attributes[i].value);
                }
                old = old.nextSibling;
            } else if (old.isEqualNode(child)) {
                old = old.nextSibling;
            } else if (old.nodeType === child.nodeType && old.nodeName === child.nodeName &&
                    !isDrawn(old) && !isDrawn(child)) {
                if (old.nodeType === 1) {
                    syncAttributes(old, child);
                    morph(old, child);
                } else {
                    old.nodeValue = child.nodeValue;
                }
                old = old.nextSibling;
            } else {
                var replaced = old.nextSibling;
                shown.replaceChild(child, old);
                old = replaced;
            }
            child = following;
        }
        while (old) {
            var extra = old.nextSibling;
            shown.removeChild(old);
            old = extra;
        }
    }

    // After an update: the owners' scripts do their part, then the page is laid out, so that the view's call ends
    // when the update is done (the view measures it, ADR 0209). One owner's failure does not keep the others from theirs.
    function updated() {
        updateListeners.forEach(function (listener) {
            try {
                listener();
            } catch (e) {
                // The page stays as the update left it.
            }
        });
        void document.body.offsetHeight;
    }

    // The task box under the viewport point (x, y) in CSS pixels, or null: a disabled checkbox that is the first
    // content of its list item, or of the paragraph that is the item's first element child (nothing but whitespace
    // before it). A checkbox written in the file's own HTML is enabled or sits in the text, and is no task box.
    function taskBoxAt(x, y) {
        var element = document.elementFromPoint(x, y);
        if (!element || !element.matches('li input[type=checkbox]') || !element.disabled) return null;
        var container = element.parentNode;
        var item = container;
        if (container.tagName === 'P') {
            item = container.parentNode;
            if (item.tagName !== 'LI') return null;
            // Text before the paragraph is the item's own content: the box is not its first.
            if (hasContentBefore(item, container)) return null;
        } else if (container.tagName !== 'LI') {
            return null;
        }
        return hasContentBefore(container, element) ? null : element;
    }

    // Whether an element or non-whitespace text comes before the child `child` inside `parent`.
    function hasContentBefore(parent, child) {
        for (var node = parent.firstChild; node && node !== child; node = node.nextSibling) {
            if (node.nodeType === 1 || (node.nodeType === 3 && node.data.trim() !== '')) return true;
        }
        return false;
    }

    window.sluide = {
        // The source offset (data-offset) of the node under the viewport point (x, y) in CSS pixels, -1 for none. The view
        // asks it for a right-click: a WebView with its own menu disabled gets no contextmenu event from the page.
        nodeOffsetAt: function (x, y) {
            var element = document.elementFromPoint(x, y);
            // Not a copy either, where no row is hit (the gap in a fold): its offset is that of its alias.
            var node = element ? element.closest('[data-offset]:not(.copied)') : null;
            // A copied row of the resolved YAML view has no place in the source of its own: no menu for it. The row
            // is a line (a div, or the summary of a fold, which the fold's own class marks), not the fold around rows.
            var row = element ? element.closest('.fold-tree div:not(.children), .fold-tree summary') : null;
            var fold = row && row.tagName === 'SUMMARY' ? row.parentNode : null;
            if (row && (row.classList.contains('copied') || (fold && fold.classList.contains('copied')))) return -1;
            return node ? parseInt(node.getAttribute('data-offset'), 10) : -1;
        },
        // Where the viewport point (x, y) in CSS pixels is in the source, as a JSON string {"o": N or null,
        // "line": L or null} for the view's double-click: o is the source offset of the character under it (a
        // data-o text run, the text marks' offsetAt), line the data-line of the nearest block around it; null on a link
        // or a task box.
        sourceAt: function (x, y) {
            var marks = window.sluide && window.sluide.marks;
            var offset = marks && marks.offsetAt ? marks.offsetAt(x, y) : null;
            var element = document.elementFromPoint(x, y);
            // A link is the user's to follow, a task box to click (taskBoxAt), not a place to jump to.
            if (element && element.closest('a[href]')) return null;
            if (taskBoxAt(x, y)) return null;
            var block = element ? element.closest('[data-line]') : null;
            return JSON.stringify({
                o: typeof offset === 'number' ? offset : null,
                line: block ? parseInt(block.getAttribute('data-line'), 10) : null
            });
        },
        // The source line (0-based) of the task item whose box (a checkbox in a list item) is under the viewport point
        // (x, y) in CSS pixels: the data-line of the box's own item; -1 off such a box or without one.
        // A click on it flips the box in the source (PreviewTaskToggle).
        taskBoxAt: function (x, y) {
            var box = taskBoxAt(x, y);
            // Only the box's own item names its line: a raw item inside a task item is none of the outer one's.
            var item = box ? box.closest('li') : null;
            var line = item && item.hasAttribute('data-line') ? parseInt(item.getAttribute('data-line'), 10) : -1;
            return line >= 0 ? line : -1;
        },
        // Scrolls so that source line `line` (0-based) is at the top, interpolating between the blocks around it.
        scrollToLine: function (line) {
            // The nearest blocks before and after the line, wherever they are on the page (a sorted table reorders them).
            var blocks = document.querySelectorAll('[data-line]');
            var before = null;
            var after = null;
            for (var i = 0; i < blocks.length; i++) {
                // Not rendered (e.g. in a closed <details>): its position is meaningless.
                if (blocks[i].getClientRects().length === 0) continue;
                var blockLine = Number(blocks[i].getAttribute('data-line'));
                if (blockLine <= line) {
                    if (!before || blockLine > before.line) before = { element: blocks[i], line: blockLine };
                } else if (!after || blockLine < after.line) {
                    after = { element: blocks[i], line: blockLine };
                }
            }
            var y = 0;
            if (before) {
                y = top(before.element);
                if (after) y += (top(after.element) - y) * (line - before.line) / (after.line - before.line);
            }
            window.scrollTo(0, line === 0 ? 0 : y);
        },
        // The source line (0-based) at the top of the viewport, the inverse of scrollToLine: that of the last block
        // that starts at or above it, or 0 above the first.
        topLine: function () {
            var blocks = document.querySelectorAll('[data-line]');
            var best = null;
            var limit = window.scrollY + 1;
            for (var i = 0; i < blocks.length; i++) {
                if (blocks[i].getClientRects().length === 0) continue;
                var blockLine = Number(blocks[i].getAttribute('data-line'));
                var y = top(blocks[i]);
                if (y > limit) continue;
                if (!best || y > best.y || (y === best.y && blockLine > best.line)) best = { y: y, line: blockLine };
            }
            return best ? best.line : 0;
        },
        // A page whose body has the class always-light keeps its light colours in a dark scheme too (its preview builds
        // it light as well).
        setDark: function (dark) {
            if (document.body.classList.contains('always-light')) dark = false;
            var changed = document.body.classList.contains('dark') !== dark;
            document.body.classList.toggle('dark', dark);
            if (changed) themeListeners.forEach(function (listener) { listener(); });
        },
        // For owners' scripts: listener is called after each change of the colour scheme.
        onThemeChange: function (listener) {
            themeListeners.push(listener);
        },
        // For owners' scripts: applies the zoom again, after the zoomed content changed (a diagram was drawn).
        applyZoom: applyZoom,
        // Turns the body's content into body (a string: the new content) where it differs, keeping what is equal
        // (selection, folds, drawn diagrams and formulas of the same source); the view calls it for a MORPH preview.
        morph: function (body) {
            // A loaded page's body starts with the frame's line break (HtmlPage), which the content lacks: without it
            // the children pair up. It lays out as nothing.
            var next = parse(body);
            var first = document.body.firstChild;
            if (isBlank(first) && !isBlank(next.firstChild)) document.body.removeChild(first);
            morph(document.body, next);
            updated();
        },
        // Replaces the body's content with body (a string); the view calls it for a SWAP preview.
        swap: function (body) {
            updateScroll = { x: window.scrollX, y: window.scrollY };
            document.body.replaceChildren(parse(body));
            updated();
        },
        // For owners' scripts: scrolls to where the page was when the last swap began; a swapped body shows undrawn
        // source until the owner has drawn it, which can clamp the scroll position (call it once the drawing is done).
        restoreScroll: function () {
            if (updateScroll) window.scrollTo(updateScroll.x, updateScroll.y);
        },
        // For owners' scripts: callback (no arguments) is called after each morph or swap, once the new nodes are in.
        onUpdate: function (callback) {
            updateListeners.push(callback);
        },
        // Shows a PlantUML file's diagrams in the 'light' or 'dark' variant whatever the scheme, or ('default') in the
        // scheme's: a body class that PlantUML's stylesheet lets win over body.dark. No redraw, no change of zoom or
        // scroll.
        setDiagramTheme: function (theme) {
            document.body.classList.toggle('diagram-theme-light', theme === 'light');
            document.body.classList.toggle('diagram-theme-dark', theme === 'dark');
        },
        // Opens (true) or closes (false) every <details> of the page.
        setAllOpen: function (open) {
            var all = document.querySelectorAll('details');
            for (var i = 0; i < all.length; i++) all[i].open = !!open;
            if (!open) relayout(all);
        },
        // Zooms a zoomable page's image or diagram to scale (null: fit to the view); keeps the point at the viewport
        // coordinates (x, y) in place, if given.
        setZoom: setZoom,
        // Multiplies the scale in effect by factor, keeping the point at the viewport coordinates (x, y) in place;
        // within MIN_SCALE and MAX_SCALE, but a scale below MIN_SCALE (a fit of huge content) is never raised to it.
        zoomBy: function (factor, x, y) {
            var lowest = Math.min(MIN_SCALE, scale);
            setZoom(Math.min(MAX_SCALE, Math.max(lowest, scale * factor)), x, y);
        }
    };

    document.addEventListener('click', function (event) {
        // A linked node of a diagram (markLinkedNodes) opens what it stands for, without zooming.
        var node = event.target.closest ? event.target.closest('[data-node-link]') : null;
        if (node) {
            if (window.sluideBridge && window.sluideBridge.openNode) {
                window.sluideBridge.openNode(node.getAttribute('data-node-link'));
            }
            return;
        }
        var link = event.target.closest ? event.target.closest('a[href]') : null;
        if (!link) {
            // A click where the page zooms (anywhere on an image's page; on a Mermaid file's diagram; on a PlantUML
            // file's diagram, not its error boxes, whose text can be selected): from fitting the view to 100% at the
            // pointer, and back.
            var click = zoomData('click');
            var onTarget = !click || (event.target.closest && event.target.closest(click));
            if (onTarget && zoomTarget()) {
                if (zoom === null) setZoom(1, event.clientX, event.clientY); else setZoom(null);
            }
            return;
        }
        var href = link.getAttribute('href');
        // No link navigates the preview: anchors scroll within the page, every other link is opened by Thoreau.
        event.preventDefault();
        if (href.charAt(0) === '#') {
            var target = document.getElementById(decodeURIComponent(href.substring(1)));
            if (target) target.scrollIntoView();
        } else if (window.sluideBridge) {
            window.sluideBridge.open(href);
        }
    });

    // A fitted image or diagram follows the size of the view; an image fits as soon as it is there.
    window.addEventListener('resize', function () {
        if (zoom === null) applyZoom();
    });
    window.addEventListener('load', applyZoom);
})();
