// Draws the Mermaid diagrams of a page (```mermaid fences: MermaidFences; Mermaid files, Bicep and workflow graphs:
// MermaidPreview) with Mermaid, which the page loads before this script (MermaidAssets). Extends the window.sluide of
// preview.js: renderDiagrams, called once the page has loaded and again after each change of the colour scheme; after
// an in-place update (sluide.onUpdate) it draws only the diagrams the update brought.
(function () {
    var diagramsDrawn = Promise.resolve();

    // The drawings made so far, by colour scheme and source, the most recently made last: Mermaid's SVG and its id. An
    // in-place update can bring back a diagram drawn before (a block inserted above it replaces it, an edit undone).
    // Kept up to DRAWINGS_KEPT characters of SVG in all, the oldest dropped first (a big diagram's SVG has some 100k).
    var drawings = new Map();
    var drawingsSize = 0;
    var DRAWINGS_KEPT = 2000000;

    // Marks the nodes and subgraphs of the drawn diagrams whose ids (as the Mermaid source names them) a diagram lists
    // in its data-node-links, space-separated: class "linked" and data-node-link with the id, so that a click on one
    // goes to sluideBridge.openNode. Mermaid 11 prefixes the element ids with the drawing's (the svg's id and '-'): a
    // flowchart node is <svg id>-flowchart-<id>-<n>, a subgraph <svg id>-<id>; a data-id, where Mermaid sets one, is
    // taken as it is. Of a subgraph only the title is linked, its area stays the diagram's (a click there zooms).
    function markLinkedNodes(diagrams) {
        for (var i = 0; i < diagrams.length; i++) {
            if (!diagrams[i].hasAttribute('data-node-links')) continue;
            var svg = diagrams[i].querySelector('svg');
            if (!svg) continue;
            var ids = {};
            diagrams[i].getAttribute('data-node-links').split(' ').forEach(function (id) {
                if (id) ids[id] = true;
            });
            var prefix = svg.id ? svg.id + '-' : '';
            var nodes = svg.querySelectorAll('g.node');
            for (var j = 0; j < nodes.length; j++) {
                var name = ownId(nodes[j], prefix).replace(/^flowchart-/, '').replace(/-\d+$/, '');
                var id = nodes[j].getAttribute('data-id') || name;
                if (ids.hasOwnProperty(id)) markLinked(nodes[j], id);
            }
            var clusters = svg.querySelectorAll('g.cluster');
            for (var k = 0; k < clusters.length; k++) {
                var clusterId = clusters[k].getAttribute('data-id') || ownId(clusters[k], prefix);
                var title = clusters[k].querySelector('.cluster-label');
                if (title && ids.hasOwnProperty(clusterId)) markLinked(title, clusterId);
            }
        }
    }

    // The element's id without the drawing's prefix.
    function ownId(element, prefix) {
        var id = element.id || '';
        return prefix && id.indexOf(prefix) === 0 ? id.substring(prefix.length) : id;
    }

    function markLinked(element, id) {
        element.classList.add('linked');
        element.setAttribute('data-node-link', id);
    }

    function drawingKey(source) {
        return (document.body.classList.contains('dark') ? 'dark' : 'light') + '\n' + source;
    }

    // Keeps the drawing of diagram, made from source, for the next time that source comes.
    function remember(diagram, source) {
        var svg = diagram.querySelector('svg');
        if (!svg || !svg.id) return;
        var key = drawingKey(source);
        forget(key);
        drawings.set(key, { svg: diagram.innerHTML, id: svg.id });
        drawingsSize += diagram.innerHTML.length;
        while (drawingsSize > DRAWINGS_KEPT) forget(drawings.keys().next().value);
    }

    function forget(key) {
        var drawing = drawings.get(key);
        if (!drawing) return;
        drawingsSize -= drawing.svg.length;
        drawings.delete(key);
    }

    // The nodes of the page's body while it shows drawings of diagrams marked data-errors only, the last such page:
    // what an update with a text that does not parse brings back. Null while the page shows no drawing (an error).
    var lastGood = null;

    function rememberPage(shown) {
        if (!shown.some(function (diagram) { return diagram.hasAttribute('data-errors'); })) return;
        var good = shown.every(function (diagram) {
            return document.body.contains(diagram) && !!diagram.querySelector('svg') && !diagram.classList.contains('error');
        });
        lastGood = good ? Array.prototype.slice.call(document.body.childNodes) : null;
    }

    // Draws diagrams (pre.mermaid) with Mermaid in the page's colour scheme, from the source in data-source, and marks
    // each with data-drawn, the source it is drawn from, as soon as its drawing is asked for: an in-place update keeps
    // such an element while its source stays (preview.js), else replaces it whole, and a later update does not ask for
    // it again while it waits for an earlier drawing. A diagram marked data-errors that does not parse shows Mermaid's
    // message, as text, instead, unless afterUpdate (an in-place swap) finds a drawing of an earlier text to keep: then
    // the nodes of that drawing's page come back and the message goes to sluideBridge.problem, for the view's notice.
    // A source drawn before in this scheme takes its drawing from the cache, unless that
    // drawing is still in the page (ids must stay unique).
    function draw(diagrams, afterUpdate) {
        diagrams.forEach(function (diagram) {
            diagram.setAttribute('data-drawn', diagram.getAttribute('data-source'));
        });
        // One drawing at a time: a theme change or an update while drawing waits for the drawing to end.
        diagramsDrawn = diagramsDrawn.then(function () {
            var dark = document.body.classList.contains('dark');
            mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: dark ? 'dark' : 'default' });
            // A later update may have taken some out of the page.
            var shown = diagrams.filter(function (diagram) { return document.body.contains(diagram); });
            var kept = null;
            var checks = shown.map(function (diagram) {
                var source = diagram.getAttribute('data-source');
                diagram.removeAttribute('data-processed');
                diagram.classList.remove('error');
                var cached = drawings.get(drawingKey(source));
                if (cached && !document.getElementById(cached.id)) {
                    diagram.innerHTML = cached.svg;
                    diagram.setAttribute('data-processed', 'true');
                    return Promise.resolve(false);
                }
                diagram.textContent = source;
                if (!diagram.hasAttribute('data-errors')) return Promise.resolve(true);
                // An empty file is no error yet.
                if (!source.trim()) return Promise.resolve(false);
                return mermaid.parse(source).then(function () {
                    return true;
                }, function (error) {
                    var message = String((error && error.message) || error);
                    if (afterUpdate && lastGood) {
                        kept = message;
                    } else {
                        diagram.classList.add('error');
                        diagram.textContent = message;
                    }
                    return false;
                });
            });
            var drawn = [];
            return Promise.all(checks).then(function (parsed) {
                if (kept !== null) return;
                drawn = shown.filter(function (diagram, i) { return parsed[i]; });
                return drawn.length ? mermaid.run({ nodes: drawn, suppressErrors: true }) : undefined;
            }).then(function () {
                if (kept !== null) {
                    // Only while the failed diagrams are still the page's: a newer update replaced them (and its own
                    // draw follows), so there is nothing to take back or report.
                    if (!shown.every(function (diagram) { return document.body.contains(diagram); })) return;
                    document.body.replaceChildren.apply(document.body, lastGood);
                    window.sluide.applyZoom();
                    window.sluide.restoreScroll();
                    if (window.sluideBridge && window.sluideBridge.problem) window.sluideBridge.problem(kept);
                    return;
                }
                // Only what was drawn in the page: one an update took out meanwhile has no layout.
                drawn.forEach(function (diagram) {
                    if (document.body.contains(diagram)) remember(diagram, diagram.getAttribute('data-drawn'));
                });
                markLinkedNodes(shown);
                if (shown.length) window.sluide.applyZoom();
                rememberPage(shown);
                if (afterUpdate) window.sluide.restoreScroll();
            });
        }).catch(reportFailure).then(function () {
            // However the drawing ended: a page that can maximize its diagrams (figures.js) hears that they changed.
            if (diagrams.length && window.sluide.figuresChanged) window.sluide.figuresChanged();
        }).catch(reportFailure);
        return diagramsDrawn;
    }

    // A failed drawing must not keep the later ones from being drawn.
    function reportFailure(error) {
        console.error('Drawing the diagrams failed: ' + ((error && error.message) || error));
    }

    // Draws every diagram of the page; again after a change of the colour scheme.
    window.sluide.renderDiagrams = function () {
        return draw(Array.prototype.slice.call(document.querySelectorAll('pre.mermaid')));
    };

    // After an in-place update: draws the diagrams it brought, those without data-drawn.
    window.sluide.onUpdate(function () {
        draw(Array.prototype.slice.call(document.querySelectorAll('pre.mermaid:not([data-drawn])')), true);
    });

    window.sluide.onThemeChange(function () {
        window.sluide.renderDiagrams();
    });
})();
