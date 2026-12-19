# E-book formats and cover previews

How PB Drop decides which cover tile to show for each shared book, and why.

## Why previews matter

The web library PB Drop serves to e-readers is meant to feel like a real
e-reader library: a grid of cover tiles, sorted by date. E-readers show
book art next to every title, so a wall of identical gray rectangles makes
the library look broken even when every book is there. The design goal is:

> Extract real cover art wherever the format allows it, and fall back to a
> bundled placeholder tile otherwise.

The placeholder is `assets/no_cover.png`. Files with no extractable cover
are served the same placeholder through `GET /c/<root>/<segments...>`, so
the library page renders uniformly.

## Format support matrix

The row set is the list of formats PocketBook firmware supports (see the
[Verse Pro user manual][pb-manual] and the
[file-transfer FAQ][pb-faq]; verified against current PocketBook
documentation, 2026). "Preview strategy" describes what the cover
extractor for that format does; everything not extracted gets the
placeholder tile.

| Format | Container / layout | Preview strategy in PB Drop | Status |
| --- | --- | --- | --- |
| EPUB / EPUB 3 | Zip (OCF) container with a package document | Cover located via package metadata: EPUB 3 manifest `item` with `properties="cover-image"`; EPUB 2 legacy `<meta name="cover">` pointing at an item id | Implemented (`preview/epub`) |
| CBZ, FB2.ZIP, DOCX, ODT | Zip containers | First embedded raster image entry in the archive | Implemented (`preview/zip`) |
| FB2 | Single XML document (FictionBook 2.1) | `<binary content-type="image/*">` entries with base64 payload; prefer the one referenced by `<image href="#id">` in `coverpage`/`title` | Implemented (`preview/fb2`) |
| MOBI, PRC, AZW, AZW3 | Palm Database; record 0 holds the MOBI header and EXTH metadata | Cover record via EXTH header types 201 (CoverOffset) / 202 (ThumbOffset), offsets relative to the MOBI header's first image index; fallback: first image record | Implemented (`preview/mobi`) |
| PDF | Page-description format; no image container | Best-effort signature scan for embedded JPEG/PNG streams | Best-effort (`preview/scan`); vector-only PDFs yield the placeholder |
| DJVU | Proprietary DjVu container | Best-effort signature scan only (proper parsing needs DjVuLibre) | Best-effort |
| CBR | RAR archive | PB Drop ships no RAR decoder (license/size); placeholder | Not extracted |
| CHM | Microsoft compressed HTML Help | Needs a CHM library; placeholder | Not extracted |
| DOC | Legacy binary OLE container | Placeholder | Not extracted |
| RTF | Tagged text; no standard cover convention | Placeholder | Not extracted |
| TXT, HTM, HTML | Plain text / HTML; no embedded art | Placeholder | Not extracted |
| ACSM, EPUB (DRM), PDF (DRM) | Adobe DRM wrappers (ACSM activation file; encrypted payloads) | The payload is encrypted or the wrapper is not a book container; placeholder | Not extracted |

Notes on the matrix:

- The MOBI/PRC/AZW/AZW3 row mirrors the EXTH cover handling used by
  [calibre][calibre] and [Apache Tika's MobiParser][tika-mobi]: EXTH 201
  names the cover record and 202 the thumbnail, both as offsets from the
  header's first image index (see the [MobileRead MOBI format page][mobi-wiki]).
  AZW/AZW3 are the same Palm Database container with Amazon DRM around the
  text; the image records and EXTH metadata stay readable.
- The "best-effort" rows share one catch-all extractor that scans the file
  for image magic bytes (JPEG/PNG/GIF/WEBP/BMP) using the shared
  `ImageSniffer` helper. It runs last in the registry, so format-specific
  extractors always win over it.
- DRM rows are not a parser limitation: an ACSM file is an activation
  wrapper, and DRM-protected EPUB/PDF payloads are encrypted, so there is
  no cover to extract without breaking DRM rules.

## Architecture: `org.pbdrop.android.preview`

The preview package is deliberately small and Android-free:

- **`CoverExtractor`** — one extraction strategy (e.g. "read the EPUB
  package metadata", "parse the MOBI EXTH header"). It declares the
  lowercase file `extensions` it claims, a `fallback` flag for catch-all
  extractors, and `extract(source: CoverSource): Cover?`.
- **`CoverSource`** — a re-openable byte source for one shared document:
  `open(): InputStream?` plus `sizeBytes`. Extractors often need several
  passes (metadata first, image later) or random access to embedded
  records, so the source is a factory, not a single stream.
- **`Cover`** — the result: raw image bytes plus the MIME type the page
  should render them with. The `NO_COVER` sentinel is cached for files
  whose extraction found nothing, so a coverless book is never re-parsed.
- **`CoverExtractorRegistry`** — tries extractors in registration order
  and keeps the first non-null result. Extension-claiming extractors run
  before catch-all fallbacks, and each call is wrapped so one broken file
  cannot affect the others.
- **`CoverArt`** — the single registry instance the HTTP router uses for
  `GET /c/<root>/<segments...>`; it maps a file name to the extractors
  that claim it.
- **Per-format subpackages** — `epub`, `mobi`, `zip`, `fb2` and `scan`
  hold one extractor each, next to the shared `CoverIo` (capped reads)
  and `ImageSniffer` (magic-byte detection) helpers.

### Extension point

> To support a new format, implement `CoverExtractor` and register it in
> `CoverArt.EXTRACTORS`; nothing else changes.

Order matters: specific formats are registered before the catch-all
signature scanner, so adding a format never changes the behaviour of the
existing ones.

### Limits and bundled assets

- **Per-cover cap: 15 MB.** A cover entry larger than this is rejected,
  so a malicious file cannot OOM the app while a tile is being built.
- **Scan cap: 16 MB.** The catch-all signature scanner only looks at the
  first 16 MB of a document; covers deeper than that are missed and the
  placeholder is shown.
- **Extraction concurrency: 2 slots.** A tile-heavy page can request dozens
  of covers at once; the server allows two concurrent extractions and
  degrades further requests to the placeholder instead of piling scans up
  in memory.
- **Cache: 8 MB in-memory LRU** (`android.util.LruCache`), keyed by
  document id plus last-modified time (single-file roots use name plus
  size), so editing a book invalidates its tile automatically. SAF folder
  walks and file metadata get a second, 30-second TTL cache (64 entries
  each) because the provider lives in another process and every page view
  would otherwise pay IPC round trips.
- **Bundled assets:** `assets/no_cover.png` (the placeholder tile) and
  the tile glyphs `tile_folder.png`, `tile_file.png`, `tile_up.png`,
  served from `GET /art/<name>`.

## Reader-side note: how downloads are served

Covers are only half of the library experience; the download link has to
work in the e-reader's own browser. PB Drop therefore always answers
`GET /d/...` with:

- `Content-Disposition: attachment` plus a transliterated ASCII
  `filename=` and an UTF-8 `filename*=UTF-8''...` (RFC 5987) variant, so
  non-ASCII titles survive round-trips through old browsers;
- proper e-book MIME types (`application/epub+zip`, `text/fb2`,
  `application/x-mobipocket-ebook`, ...) instead of a generic
  `application/octet-stream`, because the PocketBook browser relies on
  the `Content-Type` to decide whether a downloaded file is a book it can
  open or index.

This matters because the PocketBook browser's engine is old: Chromium 73
on older firmware ([release notes][pb-rn-73]) and Chrome 122 on current
firmware 6.10+ ([release notes][pb-rn-122]). Predictable headers keep
downloads openable across all of those generations.

## Sources

- PocketBook Verse Pro user manual (supported formats):
  <https://support.pocketbook-int.com/fw/634/u/6.8.3796/manual/User_Manual_Verse_Pro_EN.pdf>
- PocketBook FAQ, connecting the device and working with files:
  <https://pocketbook.ru/support/podklyuchenie-ustroystva-k-kompyuteru-dlya-peredachi-knig-i-rabota-s-faylami>
- MobileRead wiki, MOBI format (Palm Database, MOBI/EXTH headers, record
  types 201/202): <https://wiki.mobileread.com/wiki/MOBI>
- Apache Tika `MobiParser` (EXTH cover extraction reference):
  <https://github.com/apache/tika/blob/main/tika-parsers/tika-parsers-standard/tika-parsers-standard-modules/tika-parser-miscoffice-module/src/main/java/org/apache/tika/parser/mobi/MobiParser.java>
- calibre (e-book library, MOBI handling): <https://github.com/kovidgoyal/calibre>
- EPUB 3.3 specification (`cover-image` item property; legacy
  `<meta name="cover">`): <https://www.w3.org/TR/epub-33/>
- FictionBook 2.1 XML schema (`binary`, `coverpage`):
  <http://www.fictionbook.org/index.php/Eng:XML_Schema_Fictionbook_2.1>
- DjVu format: <https://en.wikipedia.org/wiki/DjVu>
- Compiled HTML Help (CHM): <https://en.wikipedia.org/wiki/Compiled_HTML_Help>
- Adobe Digital Editions / ACSM: <https://en.wikipedia.org/wiki/Adobe_Digital_Editions>
- PocketBook firmware 6.0 release notes (browser engine Chromium 73):
  <https://support.pocketbook-int.com/fw/632_HZO/ww/6.0.926/rn/ww/RN_PB_Touch_HD_3_EN_6.0.pdf>
- PocketBook Era firmware 6.10 release notes (browser engine Chrome 122):
  <https://support.pocketbook-int.com/fw/700/u/6.10.3209/rn/ww/RN_PB_Era_EN.pdf>

[pb-manual]: https://support.pocketbook-int.com/fw/634/u/6.8.3796/manual/User_Manual_Verse_Pro_EN.pdf
[pb-faq]: https://pocketbook.ru/support/podklyuchenie-ustroystva-k-kompyuteru-dlya-peredachi-knig-i-rabota-s-faylami
[calibre]: https://github.com/kovidgoyal/calibre
[tika-mobi]: https://github.com/apache/tika/blob/main/tika-parsers/tika-parsers-standard/tika-parsers-standard-modules/tika-parser-miscoffice-module/src/main/java/org/apache/tika/parser/mobi/MobiParser.java
[mobi-wiki]: https://wiki.mobileread.com/wiki/MOBI
[pb-rn-73]: https://support.pocketbook-int.com/fw/632_HZO/ww/6.0.926/rn/ww/RN_PB_Touch_HD_3_EN_6.0.pdf
[pb-rn-122]: https://support.pocketbook-int.com/fw/700/u/6.10.3209/rn/ww/RN_PB_Era_EN.pdf

The format list was verified against current PocketBook documentation
(2026).