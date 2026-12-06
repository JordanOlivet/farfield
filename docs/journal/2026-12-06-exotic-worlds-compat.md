# Exotic Worlds compatibility (R-23)

A player asked in issue #20 for compatibility with Exotic Worlds, a mod that wraps the world around (a torus or a cylinder). The plan is `docs/plans/exotic-worlds.md`; its decisions wait on the user before any code.

## Found

- Farfield had nothing for it: no mention in the code, the roadmap or the docs.
- The mod carries the support of other mods in its own code. For Distant Horizons it copies each chunk to its positions across the edge, so the far side shows out to half the world's width; it also supports Eminus, and lists Voxy as "no edge support". Farfield is not in its list.
- It has a public API (`ExoticWorldsApi`, `ExoticWorldsClientApi`): the shape of a level, folding, nearest copy, shortest delta.
- It folds the terrain's noise only inside a generation context it opens around the game's own generation (its mixin on the vanilla noise density function reads that context and falls back to the plain noise without it).

## Test run (2026-12-06)

Fabric 1.21.1, Exotic Worlds 1.5.5 (Modrinth, its SHA-512 checked), Fabric Loader 0.20.1 for the run (the mod asks for it; `-Pfabric_loader_version=0.20.1`). Dev server with a new world, `level-type=exotic_worlds:torus_small`; its log reads `World shape: minecraft:overworld ... TORUS x=[-32..32) z=[-32..32) chunks, width 64 chunks`. Dev client joined to it, driven through the Rehearsal inbox, window minimized, 1920x1080 captures.

- Both mods loaded, no crash and no mixin failure. Server: `LOD store of minecraft:overworld (server) closed: 2458 chunks ingested`.
- From x 0 at y 220 and y 400: the real chunks (lukewarm ocean, badlands, a strip of snowy taiga) sit inside a preview of frozen ocean, snowy plains and plains, with straight seams along the chunk edges. The preview reads the plain noise, not the mod's folded and climate-compressed one.
- From x 420 looking east, with the LODs off, the game draws its chunks only; with them on, a landscape runs on past x 512: the preview's endless terrain, not the west side of the world.
- `/tp 520 ...` is refused by the mod (`520 is outside this world. It must be between -512 and 511`), so the crossing was not flown.
- `/tp -400 ...` from x 420: the server logged `Dev moved too quickly! 204.0,0.0,0.0`, so the client was placed near x 624, the copy of -400 nearest the player. Looking west from there, the LODs of the real chunks around x 420 stand as a raised block with an exposed wall over the preview. Farfield's server answers in its own coordinates, so the LODs around the player's server position land one width away from where the client is (read from the logs and the capture, no Farfield log line names it).
- After the run: the run dir configs restored from their copies, the mod's jar and the test world removed, no game JVM left.

## Not verified

- Crossing the edge in flight.
- NeoForge and the 26.x versions.

## Decisions (2026-12-07)

- D.1: the preview is turned off on a shaped world first; an entry in the mod's API may come later.
- D.2: the client draws half the world's width on a looping axis.
- D.4: no message to the mod's author for now; the user will ask them if the public API alone gets hard.
- D.3, once explained: the presets first; on a width a level's span does not divide, that level's sections across the edge are not drawn.
- R-23 goes to v1.4.0, on the user's word. The same day, the user moved R-1, R-2 and R-3 out of v1.4.0 into "Not scheduled", since they wait on other mods' authors and do not move.
