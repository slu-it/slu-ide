// Typesets a Markdown page's math with KaTeX, which the page loads before this script (MathAssets). Extends the
// window.sluide of preview.js: renderMath, called once the page has loaded.
(function () {
    // Typesets the math (MarkdownMath) with KaTeX.
    window.sluide.renderMath = function () {
        var elements = document.querySelectorAll('.math');
        for (var i = 0; i < elements.length; i++) {
            var element = elements[i];
            katex.render(element.textContent, element, {
                displayMode: element.classList.contains('display'),
                throwOnError: false,
                trust: false
            });
        }
    };
})();
