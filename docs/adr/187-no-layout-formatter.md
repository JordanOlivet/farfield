# ADR-187 — No layout formatter: a white space hygiene check

Status: accepted, 2026-12-03. Amends ADR-185 and ADR-186 (the check gains a step; the formatter both left for later is dropped).

- **Context**: the common rules (ADR-185) asked for a formatter in the check. It was tried on Krios, the user's other project, with Farfield's sources measured beside it, and dropped by the user on reading the pull request; the common rule changed with it. Farfield's Java was regular already: four spaces, 266 lines over 120 columns out of 58,702.
- **Decision**:
  - No layout formatter, for Java or for Python.
  - The check holds a floor instead, with no opinion on layout: no trailing white space, no tab in an indentation, a final newline. It is `checkWhitespace`, a task of `projectCheck` that runs `ratchet whitespace` over the source files the file size ratchet counts; `gradlew fixWhitespace` repairs what it reports, over the same files.
  - A source file is text: the tool refuses a file that holds a NUL byte.
- **What the trial measured**, on a scratch copy of Farfield's 279 Java files:
  - palantir-java-format changes 226 files and adds 3,981 lines; google-java-format in its AOSP style changes 271 and adds 9,978. Both rewrite the Stonecutter comments (`//? if >=1.21.5 {`) in 22 of the 24 files that hold them, and refuse `GlCompat.java` and `Palettes.java`, whose imports are split by such comments.
  - Eclipse's formatter, set by 43 settings to the style the code had, leaves the Stonecutter comments alone and changes 122 files (167 lines more). On Krios, where it went as far as a pull request, the diff showed lines cut at 120 columns, often leaving a lone last argument on a line of its own, and lines joined though the settings were meant never to join. The user, in his words translated: "odd, and not especially useful".
- **Rejected**: a formatter held to indentation only (a very wide line limit, no joining): the whole configuration for what three rules give.
- **Found by the first run**: `ForgeNetwork.java` held a raw NUL character inside a string literal (`split` on it), which made git treat that source file as binary. It is written `"\0"` now; both spellings compile to the same class, byte for byte.
- **Not done**: static analysis, in a pull request of its own.
