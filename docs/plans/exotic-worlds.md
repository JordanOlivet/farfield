# Exotic Worlds: LODs on a world that wraps around (R-23)

Goal: on a world shaped by Exotic Worlds (a torus or a cylinder: walk off the east edge, come back from the west), Farfield draws the real terrain on both sides of the edge, out to half the world's width, and its preview draws the terrain the world will generate. Asked in issue #20. The mod's code is read for its concepts only (its licence is PolyForm Shield); Farfield calls its public API, never copies its code.

Legend: `[ ]` todo · `[~]` in progress (the text says what remains) · `[x]` done and verified · `[-]` dropped (with the reason).

## What the first run found (2026-12-06)

Fabric 1.21.1, Exotic Worlds 1.5.5, a dev server with a `torus_small` world (X and Z from -512 to 511) and a dev client joined to it. Detail and captures in `docs/journal/2026-12-06-exotic-worlds-compat.md`.

- Both mods load together: no crash, no mixin failure, the server store closed on 2,458 chunks ingested.
- The preview does not follow the mod's terrain, inside the world too: real chunks of warm ocean and badlands sit in a preview of frozen ocean and snow, with hard seams and exposed walls. The mod folds its noise (and compresses the climate of small worlds) only inside a generation context it opens around the game's own generation; the preview's density reads run outside it, so they read the plain, endless noise.
- Past the edge, Farfield draws the preview's endless terrain, not the other side of the world.
- The client and the server do not share one frame. The mod rewrites every position it sends to the client to the copy nearest the player, so a client's coordinates run whole widths from the server's: a teleport from x 420 to -400 put the client near x 624. Farfield's streaming answers in server coordinates, so the LODs around the player land one width away from the chunks the game draws.
- Not tried: crossing the edge by flying (the mod refuses a teleport outside the world).

## The mod's contract (its public API, read 2026-12-06)

- Server: `ExoticWorldsApi.shapeOf(Level)` gives the level's shape, or empty when no axis loops.
- Client: `ExoticWorldsClientApi.shapeOf(ClientLevel)` gives the shape the server declared, synced at login and dimension change before the first chunk. Its own documentation says to fold a coordinate before keying storage by it, and to take the nearest copy against the player before measuring a distance.
- The shape: which axes loop, the bounds in chunks and blocks, the width, folding a position into the world, the nearest copy of a position from a reference, and the shortest delta between two positions. A toroidal world may also shift X when crossing the Z edge.
- Versions it ships: 1.21.1, 26.1.2, 26.2 and 26.3, on NeoForge and Fabric: eight pairs shared with Farfield. Its Fabric jar asks for Fabric Loader 0.20.1 or later.

## Decisions to take before coding

- [x] D.1 Decided 2026-12-07: the preview is turned off on a shaped world, so no false terrain is drawn; the real chunks' LODs stay. An entry in the mod's API comes later, only if wanted. The question was: how the preview reads the folded noise. Either through an entry the mod offers (its API has none today: ask its author), or by opening the mod's generation context around the preview's reads (an internal class, which breaks when the mod changes), or by turning the preview off on a shaped world, which removes the false terrain but leaves only the real chunks drawn. To check first: whether the mod's own `preview` module opens that context for a world-creation preview, which would show the way.
- [x] D.2 Decided 2026-12-07: half the width on a looping axis. The question was: how far the client draws on a shaped world. Half the width on a looping axis gives each column of the world exactly once in view (what the mod says Distant Horizons does). Drawing further means drawing copies of the same columns.
- [x] D.3 Decided 2026-12-07: the presets first; on a width a level's span does not divide, that level's sections across the edge are not drawn (a gap along the edge, from afar). Building them from folded columns may come later, if a player uses such a width. The question was: widths that are not a multiple of a section's span at some level. The presets are 512 to 8,192 blocks, powers of two, so a folded section is a whole section up to a span equal to the width. A custom width (any number of chunks) splits coarse sections at the edge. Either such levels are not drawn past the edge, or the server builds them from folded columns.
- [x] D.4 Decided 2026-12-07: not now; Farfield's side starts on the public API alone, and the author is asked only if that gets hard. The question was: whether to write to the mod's author first. They carry the support of other LOD mods in their own code (Distant Horizons, Eminus); support from Farfield's side through their public API needs no change of theirs, except for D.1.

## Steps

- [x] A.1 Detection (`compat/ExoticWorlds`; the `LOD store of ...: the world wraps around` line seen for the three dimensions of a small torus world on a Fabric 1.21.1 dev server, 2026-12-08): a `compat` class reads the mod's shape by reflection through its public API, server and client, with nothing loaded when the mod is absent; one `info` line names the shape of each dimension it applies to.
- [x] A.2 The folding arithmetic in `core` (`core/world/WorldWrap`, 11 tests, each seen failing once, 2026-12-08): fold a block, a chunk and a section key into the world, nearest copy from a reference, shortest delta, the X shift of a toroidal world, and which sections cross the edge.
- [x] B.1 Client requests (seen in a client run, 2026-12-08): the renderer keeps the game's frame, and what it asks the store, the mirror and the stream is folded into the world's own frame. The mirror, the protocol and the server stay in the world's frame, so no message changes.
- [x] B.2 Server pushes (ADR-075) (seen in a client run, 2026-12-08: the terrain generated during the flight across the edge was pushed and drawn): a pushed section is stored in the mirror at its place in the world; the renderer hears of its copies around the camera, the nearest one and those one lap from it.
- [x] B.3 Server checks (unit tested; seen in a client run, 2026-12-19: on the small torus with the stream radius lowered to 256 blocks, the terrain across the edge was streamed and drawn from x 470, and it vanished with the raw distance planted back in the three checks): the radius check on requests and the "where the client draws its level" test measure the shortest distance around the world, not the raw one.
- [x] B.4 Crossing the edge (flown both ways in a client run, 2026-12-08): the game's frame runs on past the edge, so the renderer's sections stay as they are; were the game to move the player by a whole width, the sections would be meshed again from the mirror, with no fetch.
- [x] B.5 The draw distance on a shaped world, as D.2 decides (the selection stops at half the narrowest loop, seen in a client run; the fog distance capped at the same reach, so the fog is opaque where the view stops, none when the player turns it off; ADR-191 and the journal hold the user's first choice of no fog and why it changed).
- [x] C.1 Preview, as D.1 decides: not built on a world that wraps around, so no spawn pregen and no tiles either (seen in single player, 2026-12-08).
- [x] C.2 Client mode (a server without Farfield): chunks received in the client's frame are folded before they are stored (seen in a client mode run, 2026-12-08).
- [x] E.1 Tests: unit tests of A.2 in `core`; a dev run on Fabric 1.21.1 with a flight across the edge (both sides drawn, no reload at the crossing), then one run on each of the eight pairs. Done 2026-12-10: Fabric with a streamed client on 1.21.1, 26.1.2, 26.2 and 26.3, NeoForge single player on the same four; the NeoForge 1.21.1 run found leftover preview tiles drawn, fixed and run again (journal, "E.1").
- [x] E.2 Docs (ADR-191, the listing's line, the status, the reply on #20, posted by the user on 2026-12-11; the listing on both stores since the release of 1.4.0, 2026-12-23): an ADR for the frame and folding rule, the compat line of the listing, the reply on #20.

## Risks

- The mod's internals change often (four Minecraft lines, frequent releases); only its public API is used, and D.1 is the one place that may need more.
- The streaming protocol may need a version bump if a message must carry the frame; B.1 and B.2 aim to keep the messages as they are.
- A world wider than the stream radius (4,096 blocks by default) makes the shortest distance matter on the server only for players near the edge.
