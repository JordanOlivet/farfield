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

## A.1 and A.2 (2026-12-07, branch `feat/exotic-worlds`)

- The mod's public API (v1, read from its 1.5.5 jar's signatures): a shape answers which axes loop, their bounds and widths in blocks, folds a position, and folds it with an orientation, which tells whether the world is mirrored at an edge. Its own shapes are the torus and the cylinder, with an option that moves X at each lap along Z; none mirrors, but its API leaves room for shapes of other mods that do.
- `WorldWrap` in `core`: the looping axes, their bounds, and the X move per lap along Z. It folds a block into the world, gives the copy of a block nearest a reference (trying one lap more and less along Z, since the move along X can bring another lap nearer), the squared distance to that copy, and folds a section key or moves it to its copy nearest a reference. A section that crosses an edge, or that a move would put off the section grid (a width or a lap move not a multiple of its span), answers "not whole": not drawn past the edge (D.3).
- `ExoticWorlds` in `common/compat`: finds the mod by a class of its API as a resource, then reads the shape by reflection through the API, the server's for a server level and the one the server declared for a client level. The X move per lap is measured by folding a block one lap past the Z edge, so its sign follows the mod's own rule. A shape that mirrors at an edge, or an API that answers otherwise than expected, logs a warning and leaves the world drawn as an endless one.
- `LodLevel` holds the wrap; `LodPipeline` logs `LOD store of <dimension> (<side>): the world wraps around (Exotic Worlds), <shape>` when it opens the store.
- Verified 2026-12-08: `:core:test --tests ...WorldWrapTest`, 11 tests, 0 failures. Each test seen failing once: five bugs planted together in `WorldWrap` (no fold along X, a nearest copy that never moves along X, a section fold without its edge checks or its move along X, no validation), `11 tests completed, 11 failed`, then the file restored and the tests green again. `projectCheck` clean, with `common` compiled under Error Prone.
- A.1 seen in a run, 2026-12-08: the worktree's Fabric 1.21.1 dev server with the mod's 1.5.5, a new `torus_small` world, stopped 30 s after `Done`. Its log: `LOD store of minecraft:overworld (server): the world wraps around (Exotic Worlds), torus, X from -512 over 1024 blocks, Z from -512 over 1024 blocks`, the same for the Nether (`X from -128 over 256 blocks`) and the End (`X from -1920 over 3840 blocks`), matching the mod's own `World shape` lines; no error line. Server side only: the client's answer (the shape the server declared) is not run yet.
- Found on the way: the preset's End is 3,840 blocks wide, from -1,920, which is not a power of two. Sections of 256 blocks and more do not fit its edge (1,920 is 7.5 sections of 256), so under D.3 the levels from 3 up are not drawn across the End's edge, on a preset too.

## B: the two frames (2026-12-08)

The plan's first idea was a mirror kept in the client's frame. Reading the renderer and the stream gave a narrower cut:

- The game's client runs in a frame that goes on past the world's edge (the mod sends it every position as the copy nearest the player). The renderer stays in that frame, so nothing of its geometry, its culling or what it shares with the game changes.
- The store, the mirror, the protocol and the server stay in the world's own frame: each section once, at its place inside the world. No message changes, so no protocol bump.
- The renderer's keys are folded where it reads a section, asks the stream about one, or asks whether one exists (`SectionSource`, `SectionFrame`). The other way, a section the store wrote reaches the renderer as its copies around the camera: the nearest and those one lap from it, since a resident section can linger past half the world.
- A section that lies across an edge is not one section of the store. The selector never draws it and always splits it (`LodSelector.Sections.crossing`), down to the level whose sections fit the world, within the draw distance and the dimension's height. On a world of 1,024 blocks from -512, levels 0 to 4 fit; levels 5 to 15 are split. So D.3's gap is narrower than decided: only a width that is an odd number of chunks leaves level-0 sections across the edge, a strip 32 blocks wide. The End of the presets (3,840 blocks) draws levels 0 to 2 near its edge.
- The draw distance stops at half the narrowest loop (D.2). The fog was left alone: to see in a run whether the terrain's end needs it.
- The stream's radius checks (the client's for a region, the server's for a section, a region and a push) measure to the nearest copy of the square, around the world.

Two extractions came first, with no behavior change, since `LodRenderer` is over the size threshold and may not grow: the `debug here` probe (`LookProbe`), then what the renderer reads of the store and learns of its writes (`SectionSource`). `LodRenderer` went from 5,614 to 5,436 lines; the change itself adds none to it, nor to `StreamClient`; `StreamServer` lost four.

Verified: `:core:test`, with 3 new tests of `WorldWrap` and 1 of `LodSelector` (a player 12 blocks from the edge of a wrapped world: every column within 440 blocks drawn by one section and one only, none across the edge), each seen failing once with its bug planted (`25 tests completed, 4 failed`); `projectCheck` clean.

Not measured: the selector's visit asks one more question per section (`crossing`, false at once in an endless world); it is a hot path, and no benchmark covers the selector.

Not verified: everything in game. Next: a dev server and a dev client on Fabric 1.21.1 with the mod, a flight across the edge.

## B in a client run (2026-12-08)

The worktree's Fabric 1.21.1 dev server and dev client with the mod's 1.5.5 (Fabric Loader 0.20.1), the small torus world, the client's preview off, window minimized, driven by Rehearsal; 4 min of commands. Two generated flights: east from x 400 to 700 at y 180 (across the edge at 512), then back west.

- Client: `LOD renderer: minecraft:overworld wraps around (torus, X from -512 over 1024 blocks, Z from -512 over 1024 blocks): its LODs are drawn past its edge, up to 512 blocks away`, after `LOD streaming from the server`. No error, no mixin failure, no `Client mode` line.
- From x 420 looking east, with the LODs: the sea runs on past the edge with no seam, and the land generated around the world's origin stands in the distance, seen across the edge. Without the LODs: the game's own chunks only.
- The flight: the client's x went from 400 to 700 with no refusal and no `moved too quickly` on the server. Past the edge the view ahead is one continuous land, drawn at levels 0 and 1 (the level colors), joined to the game's chunks. The stream's line during the flight: `67 sections, 67 of them pushed`, then 180, as the new terrain came.
- The way back west: the same, the other way round.
- The land stops at the last generated chunk with a bare wall: the world was new, and the preview is off (D.1). A world generated whole shows none; the view then ends at 512 blocks, with no fog over that end.
- `debug here` from x 700 named a level-3 section meshed 580 blocks away: a child asked for by its parent's split, never drawn, as in an endless world.
- After the run: the mod's jar removed from both run dirs, the server's `tail` stopped, no game JVM left.

Not verified: B.3 on a world wider than the stream radius; NeoForge; the 26.x versions; single player; client mode (C.2).

## C (2026-12-08)

- The user chose no fog at the end of the view (B.5): the terrain stops at half the world's loop.
- C.1: `PreviewDimension.open` builds no preview where the world wraps around, as D.1 decided; one line says why. With no preview of that dimension there is no spawn pregen and no tile to stream either.
- C.2: a client building its own LODs (a server without Farfield's streaming) gets the chunks in the game's frame, past the edge too; `ChunkSnapshot.fill` folds the chunk's position before the store takes it. The world's bounds and the mod's lap shift are whole chunks, so the fold is one of blocks divided by 16.

Two runs on the worktree's Fabric 1.21.1 with the mod's 1.5.5, back to back, each with a flight east from x 400 to 1,699, more than a lap of the 1,024-block world:

- Single player on a copy of the small torus world, the client's preview on. The log: `Noise preview of minecraft:overworld: not built (the world wraps around, torus, ...: its terrain does not follow the plain noise the preview reads)`, then the renderer's `wraps around` line. At x 1,699 the view is real terrain only, continuous across the edge, no preview. 911 sections drawn.
- Client mode: the dev server with `streaming=false`. The client: `the server does not stream; building the LODs from its chunks`, its store's `the world wraps around` line, `Client mode: building the LODs of minecraft:overworld`; 1,834 chunks ingested. Its store holds level-0 regions -1 and 0 only on both axes, the world's own (a region is 1,024 blocks at level 0): the chunks from x 1,024 to 1,830 of the game's frame went in folded. At x 1,699 the view shows the same land as in single player at that place.
- No error, no mixin failure in either run. After the runs: the client and server settings put back (`noise_preview=false`, `streaming=true`), the mod's jar removed from both run dirs, the copied world removed, the server's `tail` stopped. The one game JVM left was the user's own CurseForge instance.

## Review (2026-12-09)

A reviewer without the session's context read the branch's diff and the rules. Fixed, each with a test seen failing first:

- Copies off the section grid were split like sections across an edge. Past the edge of a world whose width a level's span does not divide, every copy is off the grid, so the selection descended through all of them to level 0 and drew nothing: about 450,000 visits a selection on a world 10,000 blocks wide. Now `WorldWrap.crossesEdge` answers for a section that straddles an edge only; one off the grid is skipped. Test: `LodSelectorTest.sectionsPastTheEdgeOffTheGridAreSkippedNotSplit` (more than 20,000 visits before, fewer after) and `WorldWrapTest.aSectionCrossesTheEdgeOnlyWhereItStraddlesIt`. The B section above was wrong on this: an odd-chunk width hides everything past the edge, not a strip; the strip comes from an edge on an odd chunk. ADR-191's limits say it right.
- The nearest copy tried one lap more and less along Z only. With a lap shift, and X much wider than Z, or on a Z-only cylinder with a shift, the nearest copy can be several laps away. Both `nearestCopy` and `boxDistanceSquared` now try laps outward until Z alone is farther than the best. Test: `WorldWrapTest.theNearestCopyIsExactWithAShiftAndUnequalWidths` (brute force over 81 laps).
- `distanceSquared` and `nearestSectionCopy` had no caller outside the tests: removed.

Fixed without a test (no test level reaches the client's render code):

- The selection's existence cache was keyed by the renderer's keys. In single player a section absent at one lap, written while the player was more than a lap and a half away, stayed absent at that lap: a hole until the world changed. The cache is keyed by the store's key now, and a write marks that key. Verified by reading only.
- On the first frame of a world, the written sections' copies were placed around the origin (the last camera position is not set yet then): the frame's own camera is passed now.

Left as they are:

- A resident copy more than a lap and a half from the camera when its section is rewritten keeps its old mesh until it is evicted (10 s), or until it is rewritten again; seen only if the player comes back that far within those seconds.
- `SectionSource.storeHas` and `exists` turn a read error into "absent" without a log: moved unchanged from `LodRenderer`, older than this branch.

## Control run after the review (2026-12-10)

The B run again on commit `7bffcb3`: Fabric 1.21.1, Exotic Worlds 1.5.5, a dev server on `torus_small` and a streamed dev client, a flight across the east edge to x 700 and back west.

- The server logged the wrap for the three dimensions and the preview's `not built` line; the client logged `minecraft:overworld wraps around ... drawn past its edge, up to 512 blocks away`.
- 386 to 443 sections drawn on every stat line from the first selection on, 0 meshing at rest, no error or exception in either log. The server streamed 363 sections in the 10 s of the eastward flight.
- The captures at the edge, mid-flight, past the edge and back west show continuous terrain, with no hole or seam along the edge. `debug here` past the edge, at camera x 700, read stored level 0 terrain at x 1333.

## E.1: the other seven pairs (2026-12-10)

Exotic Worlds 1.5.5 for 26.1.2, 26.2 and 26.3 from Modrinth (SHA-512 checked; one jar holds both loaders and nests its own `ascendia_core`). Fabric pairs: a dev server on a new `torus_small` world and a streamed dev client. NeoForge pairs: single player on a copy of that version's torus world. Each run takes the same flight across the east edge and back, with `debug here` past the edge at camera x 700. NeoForge 1.21.1 needs NeoForge 21.1.265 or later for the mod; the node pins 21.1.248, so `versions/1.21.1.properties` was set to 21.1.265 for that run only and put back.

- On all seven pairs, the mod loaded, the store and the renderer logged the wrap, and the preview logged `not built`. `debug here` read stored level 0 terrain 544 to 648 blocks away, past the edge. Between 396 and 496 sections were drawn, with no Farfield error and no crash.
- The 26.x worlds were new, so their stores held only the chunks generated during the flight. Their captures show real chunks and a few lone LOD sections, not a full view. The continuous view across the edge was seen on 1.21.1, where the world had been flown over in earlier runs.

Found on NeoForge 1.21.1: its world was the Fabric 1.21.1 one, opened in the A.1 run before C.1 turned the preview off, and its store still held 141 preview files. Past the edge, `debug here` read `the preview's surface, no stored terrain`, and the preview sections of levels 1 to 14 were meshed and drawn: terrain the world does not have (a cherry grove that the same view on Fabric does not show). A player who opened their world with Farfield 1.3 would see the same thing, and a server would stream these tiles to clients that ask for them. The runs on 26.x could not show it, because their worlds were new.

Fixed: the store of a wrapped dimension deletes its `preview` folder at open (`PreviewFolder`, logged), and in a wrapped world the renderer never shows the preview and the stream client never asks for tiles, whatever a mirror holds. `PreviewFolderTest` was seen failing with a deletion that kept the folders. The rerun on NeoForge 1.21.1 on the same world logged `141 noise preview files deleted`, and `debug here` past the edge read stored terrain with no preview section meshed in the whole log. Its capture matches the Fabric 1.21.1 one.

Not verified: the renderer's side of the fix on its own, without the store's deletion. It is seen only with a mirror that holds tiles from an older server; checked by reading.

Review of the fix (agent, light):

- Fixed: a failed deletion (a file held by an antivirus scan on Windows) threw out of the store's open, and the dimension got no LODs for the session. The deletion's failure is now a warning, and the store opens; the renderer's side still hides the tiles. Not reached by a test: the store's open needs the game. Checked by reading.
- Left as is: a client's mirror of a wrapped server keeps any old tiles on disk, never drawn nor asked for; every open of a wrapped store walks an empty `preview` folder; `StreamClient.wipe` walks and deletes a folder the same way (`StreamClient` may not grow, and the benches' copies are test code).

## The user's test, and the fog at the edge of the view (2026-12-11)

The user walked a copy of the `torus_small` world in single player (Fabric 1.21.1, Exotic Worlds 1.5.5, the client's preview setting on), without teleports. The log at open: `141 noise preview files deleted, built before Farfield knew the world wraps around`, the wrap logged by the store and the renderer, and the preview `not built`.

Found: walking toward the edge of the view, terrain at about 500 blocks vanished, came back a few steps farther, and came back too when walking back. The user's 18 captures, half with the level colors, show level 1 sections at the edge of the view appearing and vanishing from one capture to the next.

Cause: the selection keeps a section while its nearest point is within reach (512 blocks here), and draws it whole. A level 1 section at the edge is drawn up to 64 blocks past the reach; once the player comes close enough for it to split, its children past the reach are left out, and that terrain vanishes until they come within reach. In an endless world the same happens at the draw distance, under an opaque fog; here there was none, the user's choice of 2026-12-08.

Options weighed with the user: clip planes at half the loop on each wrapped axis (a straight edge that does not move, no discard in the shader, so the depth pre-pass keeps its early tests), turned down because the view becomes a square; and the fog. The user chose the fog: the client's fog distance as set, capped at the world's reach, and none when the player turns the fog off.

Done, in two commits. First an extraction that changes no behavior: the pushed fog's end and start move from `LodRenderer` (over the size threshold) to core's `PushedFog`, with `PushedFogTest`, seen failing with three bugs planted (`3 tests completed, 3 failed`). Then the fix: `PushedFog.end` takes the world's reach (`SectionFrame.reach()`, half the narrowest loop, unbounded in an endless world) and turns the fog opaque there when it is nearer than the player's distance, never closer than the far plane; `aWrappedWorldsFogTurnsOpaqueWhereItsViewStops` was written first and failed against the code as it was (`4 tests completed, 1 failed`). The LODs' own fog, used when the fog mixin does not run, is capped too, its 256-block floor applied before the cap so a world narrower than 512 blocks still gets its fog at the edge. The `Terrain fog moved out` line now gives the fog's start and end.

Checked by the user in a second walk on the same world (Fabric 1.21.1 dev client, the fix as first written: the cap applied in `LodRenderer`, the same arithmetic): the log read `Terrain fog moved out to the LOD fog distance, 307.2 to 512.0 blocks`, and the user saw the vanishing terrain at the edge of the view no more and kept the fog as it is. Not verified: the fog off and a fog distance under the reach; the user changed the settings during the walk, but the `Terrain fog` line is logged once a session and gives no figure for those.

Review of the fog fix (agent, light): no defect. Fixed: the LODs' own fog applied its 256-block floor after the cap (above); the B.5 line of the plan now gives the current state; the arithmetic moved to `core` first, as the size rule asks for a file over the threshold, which also gave it unit tests. Left as is: after a change of dimension, one frame's fog uses the previous dimension's reach (the fog setup runs before the renderer attaches the new level), harmless for one frame.

## After the merge (2026-12-11)

PR #29 merged by rebase: the fog's extraction is `23e3c1b`, the cap at the reach `e514c52`. PR #30 (another mod's fog, `fix/fog-mod-compat`) moves the same arithmetic to its own core class: its session resolves the conflict, keeping the cap at the reach and the start and end figures of the `Terrain fog moved out` line.

The user answered on #20 the same day, and will tell its author when 1.4.0 is out. Before the tag, every mod made compatible in that version is tested again with the final jars, which is R-29 (`32c9ced`), Exotic Worlds being R-29.1. R-23 stays in progress for B.3, a world wider than the streaming radius.

## B.3 in a client run (2026-12-19)

The server's checks (the radius on index and section requests, and the push test of where the client draws its level) measure the distance to the nearest copy, but no run had shown it: the small torus is 1,024 blocks wide and the default radius is 4,096, so every section was in range by either distance. The user chose to lower the radius rather than build a world wider than 8,192 blocks.

Setup: the Fabric 1.21.1 dev server on a new `torus_small` world (Exotic Worlds 1.5.5, its SHA-512 checked, Fabric Loader 0.20.1), `streaming_radius=256` in its config for the run, the two strips by the east edge generated with `forceload` (x 400 to 511, and -512 to -289, z -96 to 95) before the client joined. A streamed dev client with a render distance of 2 and an empty mirror, driven by Rehearsal, window minimized: spectator, noon, `tp 470 200 0`, looking east 35 degrees down, so nearly all the ground in view lies past the edge, at -504 to -298 in the world's frame: about 1,000 blocks away by the raw distance, 40 to 250 by the shortest.

Three runs on the same world, each with an emptied mirror:

- Radius 256, the code of `main`: the terrain past the edge drawn up to the radius, 92 sections drawn; the level colors show levels 0 to 2. Server log: `LOD streaming ready: radius 256 blocks`, then sections sent each 10 s.
- Radius 4,096, the same view: the same ground, and beyond it the terrain generated around the spawn, up to the 512-block reach; 114 sections drawn.
- Radius 256 with the raw distance planted back in the three checks (`boxDistanceSquared(null, ...)`): the ground past the edge is gone, only a strip of near terrain stays at the foot of the frame; 52 sections drawn. The run can fail. The plant was removed and `git status` was clean after.

Captures and logs stayed in the session's scratchpad. After the runs: the run dirs' configs and options restored, the mod's jar and the test world removed, the client's mirror put back, no game JVM and no `tail` left.

Not verified: NeoForge and 26.x for B.3 (the checks are in `common`, shared by every node); a world wider than the radius at its default value.
