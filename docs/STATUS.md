# Status

Where Farfield stands. What comes next, in order, is in `docs/ROADMAP.md`; the reasons are in `docs/journal/` (and in the daily logs of `docs/progress/` up to 2026-12-02); the decisions in `docs/adr/`.

## Current state

- Release 1.3.2 (2026-12-06): Minecraft 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3, on NeoForge, Fabric, and Forge 47 for 1.20.1. A patch of 1.3.1, from a player's report on a modded void dimension (Zoni's Void Dimension): `dimension_exclude`, the dimensions where Farfield builds and draws nothing, which a server sets for its clients too (R-20, ADR-190; clients of 1.3.2 and later); no preview where a dimension's noise fills with air (R-21); the 1.20.1 Fabric jar without the Sodium config entrypoint it never used (R-11). The stream protocol is the one of 1.3.1.
- Next version: 1.4.0. On `main` after this branch: Exotic Worlds' worlds that wrap around (R-23, ADR-191), drawn past their edge, the preview off there and its leftover tiles deleted; checked on the eight version and loader pairs it shares with Farfield.
- Also for 1.4.0: Fog by IMB11, whose fog now spreads over the LODs at the same shares of the view on every version the two mods share (ADR-192).
- Also for 1.4.0, on 1.20.1 and 1.21.1: another mod's fog that follows the render distance spreads over the LODs, told by asking the game's fog setup once more at the LOD fog distance; a constant one keeps its old rule (R-26, ADR-196, Antarchy's Elythia). On 1.21.11 and later the game's fog setup is given the LOD fog's end in the place of the render distance, so such a fog follows the LODs without a second call (R-34, ADR-197).
- Also for 1.4.0: the LODs' biome tints (R-24) and their birch and spruce leaves (R-32) follow a seasons mod's colors as the season changes, and their tops take its snow (R-33, ADR-195: from the mod through `FarfieldClientApi.provideSnow`, else guessed from the game's precipitation); Ecliptic Seasons' author has not been told of the API yet.
- The project follows the common process rules since 2026-12-02 (ADR-185): one file per ADR, a journal per subject, this file, and the roadmap since 2026-12-03. Its check is `projectCheck` (ADR-186): the `core` tests, the file size ratchet (19 files over 600 lines in `ratchet-baseline.txt`), the ADR numbers, white space hygiene (ADR-187: no layout formatter), the roadmap (`ratchet roadmap`) and static analysis (ADR-188: Error Prone for Java, ruff for Python).
- Waiting on others: the authors of the three cloud mods of issue #9 (Cirrus, Barometry, Create: Sky) were written to on 2026-12-02 (R-1).
