<!-- source: src/test/resources/fixtures/README.md@b9d4b9f -->
# Test fixtures

[Français](README.md) | **English**

## `pdf-transparency-cover.pdf`

Cover page (1 A5 page) that contains a **transparency group**: a vector illustration
made of overlapping semi-transparent colored circles, on a white background.

**Use:** `GhostscriptServiceTest#recompress_preservesTransparentArtwork`. It is a
non-regression test: with a bare Ghostscript preset (`/ebook`, `/screen`, `/printer`), the
default color conversion flattens and **erases** the illustration (output ~14 KB instead of ~37 KB).
`GhostscriptService` forces `-dColorConversionStrategy=/LeaveColorUnchanged` to avoid this; the test
renders the page before and after recompression and checks that the colored pixels of the illustration
survive. See the memory note `ghostscript-ebook-drops-transparency`.

**Provenance:** page 1 (extracted without re-distilling, with PDFBox) of a public guide
"COMM Collection N°12" from the FPS Chancellery (Belgium) — a public government document, used
only as rendering input for this test.
