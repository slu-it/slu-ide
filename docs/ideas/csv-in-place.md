# CSV tables in place

A spike for the live preview (ADR 0209) replaced the table in place instead of loading the page whole: CSV gains
nothing from it. A full reload costs about 20 ms + 1.5 ms per 1000 characters (1000 rows 210 ms, 10000 rows 1.5 s); an
in-place swap was no cheaper and got worse above 5000 rows, since the whole table is laid out again. CSV is therefore a
RELOAD preview.

## A suspected leak
`csv-table.js` adds a `load` listener to the window on each run (`window.addEventListener('load', placeFilterRow)`,
line 234). Running the script again in a page that stays, as an in-place update would, adds one listener per run; the
spike measured about 3.7 MB of resident memory per update and suspects this, unconfirmed. A reload makes a new page,
so it does not arise today. Before any in-place update of the table: run the script once per page or remove the
listener, and measure.
