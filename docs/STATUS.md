# Status

Where Farfield stands. What comes next, in order, is in `docs/ROADMAP.md`; the reasons are in `docs/journal/` (and in the daily logs of `docs/progress/` up to 2026-12-02); the decisions in `docs/adr/`.

## Current state

- Release 1.4.0 (2026-12-23): Minecraft 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3, on NeoForge, Fabric, and Forge 47 for 1.20.1. The compatibility update; the stream protocol is the one of 1.3.2. Every mod below was run again before the tag (R-29, `docs/journal/2026-12-19-release-1.4.0.md`).
- In it: Exotic Worlds' worlds that wrap around, drawn past their edge, the preview off there (R-23, ADR-191); Fog by IMB11, its fog spread over the LODs at the same shares of the view (R-30, ADR-192); Nether Overworld's Nether fog (R-31, ADR-193); another mod's fog that follows the render distance, moved out with the LODs, a constant one keeping its old rule (R-26 and R-34, ADR-196 and ADR-197, Antarchy's Elythia); Antarchy's surface rules in the preview (R-27); the seasons of Ecliptic Seasons, its colors, leaves and snow (R-24, R-32, R-33, ADR-195: the snow from the mod through `FarfieldClientApi.provideSnow`, else guessed from the game's precipitation; its author has not been told of the API yet); the LODs hidden by Darkness and Blindness on 1.20.1 and 1.21.1 too (R-36, ADR-198).
- Known limit: with Iris 1.12 and later (26.3) a shader pack draws without the LODs (R-25).
- The project follows the common process rules since 2026-12-02 (ADR-185): one file per ADR, a journal per subject, this file, and the roadmap since 2026-12-03. Its check is `projectCheck` (ADR-186): the `core` tests, the unit tests of the tools of `dev/rehearsal`, the file size ratchet (19 files over 600 lines in `ratchet-baseline.txt`), the ADR numbers, white space hygiene (ADR-187: no layout formatter), the roadmap (`ratchet roadmap`) and static analysis (ADR-188: Error Prone for Java, ruff for Python).
- The runs beside another mod go through one tool since 2026-12-24, `dev/rehearsal/mod-check.py` (R-38, `docs/journal/2026-12-23-mod-check-tool.md`): one scene on each loader and version, the run dir put back, a report and a sheet of the captures.
- Waiting on others: the authors of the three cloud mods of issue #9 (Cirrus, Barometry, Create: Sky) were written to on 2026-12-02 (R-1).
