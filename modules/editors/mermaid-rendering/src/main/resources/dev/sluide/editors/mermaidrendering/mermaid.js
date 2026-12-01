// Draws the Mermaid diagrams of a page (```mermaid fences: MermaidFences; Mermaid files, Bicep and workflow graphs:
// MermaidPreview) with Mermaid, which the page loads before this script (MermaidAssets). Extends the window.sluide of
// preview.js: renderDiagrams, called once the page has loaded and again after each change of the colour scheme.
(function () {
    var diagramsDrawn = Promise.resolve();

    // Marks the nodes and subgraphs of the drawn diagrams whose ids (as the Mermaid source names them) a diagram lists
    // in its data-node-links, space-separated: class "linked" and data-node-link with the id, so that a click on one
    // goes to sluideBridge.openNode. Mermaid 11 prefixes the element ids with the drawing's (the svg's id and '-'): a
    // flowchart node is <svg id>-flowchart-<id>-<n>, a subgraph <svg id>-<id>; a data-id, where Mermaid sets one, is
    // taken as it is. Of a subgraph only the title is linked, its area stays the diagram's (a click there zooms).
    function markLinkedNodes() {
        var diagrams = document.querySelectorAll('pre.mermaid[data-node-links]');
        for (var i = 0; i < diagrams.length; i++) {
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

    // Draws the diagrams (```mermaid fences, Mermaid files) with Mermaid in the page's colour scheme; again after a
    // change of scheme, from the source in data-source. A diagram marked data-errors that does not parse shows
    // Mermaid's message, as text, instead.
    window.sluide.renderDiagrams = function () {
        // One drawing at a time: a theme change while drawing waits for the drawing to end.
        diagramsDrawn = diagramsDrawn.then(function () {
            var dark = document.body.classList.contains('dark');
            mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: dark ? 'dark' : 'default' });
            var diagrams = Array.prototype.slice.call(document.querySelectorAll('pre.mermaid'));
            var checks = diagrams.map(function (diagram) {
                var source = diagram.getAttribute('data-source');
                diagram.removeAttribute('data-processed');
                diagram.classList.remove('error');
                diagram.textContent = source;
                if (!diagram.hasAttribute('data-errors')) return Promise.resolve(true);
                // An empty file is no error yet.
                if (!source.trim()) return Promise.resolve(false);
                return mermaid.parse(source).then(function () {
                    return true;
                }, function (error) {
                    diagram.classList.add('error');
                    diagram.textContent = String((error && error.message) || error);
                    return false;
                });
            });
            return Promise.all(checks).then(function (parsed) {
                var nodes = diagrams.filter(function (diagram, i) { return parsed[i]; });
                return nodes.length ? mermaid.run({ nodes: nodes, suppressErrors: true }) : undefined;
            }).then(function () {
                markLinkedNodes();
                window.sluide.applyZoom();
            });
        });
        return diagramsDrawn;
    };

    window.sluide.onThemeChange(function () {
        window.sluide.renderDiagrams();
    });
})();
