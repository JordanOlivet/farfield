# Status

Where Farfield stands. What comes next, in order, is in `docs/ROADMAP.md`; the reasons are in `docs/journal/` (and in the daily logs of `docs/progress/` up to 2026-12-02); the decisions in `docs/adr/`.

## Current state

- Release 1.3.1 (2026-12-06): Minecraft 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3, on NeoForge, Fabric, and Forge 47 for 1.20.1. A patch of 1.3.0 (2026-12-01): no black chunks at the vanilla edge with Sodium 0.6 (ADR-189), and a failing LOD report no longer ends the store's maintenance.
- Next version: 1.3.2, from a player's report on a modded void dimension (Zoni's Void Dimension): `dimension_exclude` (R-20, done: the dimensions where Farfield builds and draws nothing, set by the server for its clients too, ADR-190), no preview where a dimension's noise fills with air (R-21, done), and the 1.20.1 Fabric jar without the Sodium config entrypoint it never used (R-11, done): every subject of 1.3.2 is done. Then 1.4.0, the compatibility with other mods under way (R-1 to R-3 of the roadmap).
- The project follows the common process rules since 2026-12-02 (ADR-185): one file per ADR, a journal per subject, this file, and the roadmap since 2026-12-03. Its check is `projectCheck` (ADR-186): the `core` tests, the file size ratchet (19 files over 600 lines in `ratchet-baseline.txt`), the ADR numbers, white space hygiene (ADR-187: no layout formatter), the roadmap (`ratchet roadmap`) and static analysis (ADR-188: Error Prone for Java, ruff for Python).
- Waiting on others: the authors of the three cloud mods of issue #9 (Cirrus, Barometry, Create: Sky) were written to on 2026-12-02 (R-1).
