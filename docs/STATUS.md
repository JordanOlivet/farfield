# Status

Where Farfield stands and what comes next. The reasons are in `docs/journal/` (and in the daily logs of `docs/progress/` up to 2026-12-02); the decisions in `docs/adr/`.

## Current state

- Release 1.3.0 (2026-12-01): Minecraft 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3, on NeoForge, Fabric, and Forge 47 for 1.20.1.
- Active plan: `docs/plans/milestone-2.md`. Its open items: B.3 (the noise preview built by the dedicated server), C.1 and C.2 (shader packs), D.6 (block light in the preview), E.2 (a cheap preview beyond 4,096 blocks), H.8 (26.x: what remains per version), G.1 to G.3 (preview ahead of time, a pregenerator, native code), G.4 (the preview in other dimensions, deferred by the user).
- The project follows the common process rules since 2026-12-02 (ADR-185): one file per ADR, a journal per subject, this file. Its check is `projectCheck` (ADR-186): the `core` tests, the file size ratchet (19 files over 600 lines in `ratchet-baseline.txt`), the ADR numbers, white space hygiene (ADR-187: no layout formatter) and static analysis (ADR-188: Error Prone for Java, ruff for Python).
- Waiting on others: the authors of the three cloud mods of issue #9 (Cirrus, Barometry, Create: Sky) were written to on 2026-12-02.

## Next

1. The three cloud mod authors' answers. Cirrus: a pull request per branch only on its author's yes. Barometry: answer a review, and its 26.1 port when its branch exists.
2. The listing's "Tested with other mods" line for Create: Sky and Cirrus still says their clouds stop before the horizon, which 0.1.2 of Create: Sky no longer shows, and Barometry is not in the table. A text change for the user to validate first.
3. Living Horizons 1.14.x on 26.3 once its author fixes its shader.
4. The files of `ratchet-baseline.txt`, split when a change touches them, `LodRenderer.java` (5,614 lines) first.
5. If the user wants it: the dead code Error Prone's `UnusedVariable` reports with its warnings on (71 places in the trial, ADR-188).
