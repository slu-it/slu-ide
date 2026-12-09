// Typesets a Markdown page's math with KaTeX, which the page loads before this script (MathAssets). Extends the
// window.sluide of preview.js: renderMath, called once the page has loaded and after each in-place update.
(function () {
    // Typesets the math (MarkdownMath) with KaTeX that is not typeset yet, and marks each formula with data-drawn, its
    // TeX source: an in-place update (preview.js) keeps a typeset formula while its source stays, else replaces it with
    // the new, untypeset one.
    window.sluide.renderMath = function () {
        var elements = document.querySelectorAll('.math:not([data-drawn])');
        for (var i = 0; i < elements.length; i++) {
            var element = elements[i];
            var source = element.textContent;
            katex.render(source, element, {
                displayMode: element.classList.contains('display'),
                throwOnError: false,
                trust: false
            });
            element.setAttribute('data-drawn', source);
        }
    };

    window.sluide.onUpdate(function () {
        window.sluide.renderMath();
    });
})();
