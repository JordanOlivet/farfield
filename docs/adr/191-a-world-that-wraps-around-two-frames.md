# ADR-191 — A world that wraps around: the game's frame and the world's

Status: accepted, 2026-12-08. Roadmap R-23, plan `docs/plans/exotic-worlds.md`.

- **Context**: Exotic Worlds wraps a dimension around on X, on Z or both (a torus or a cylinder): walking off one edge comes back from the other. The server keeps every position inside the world; the mod sends each client every position as the copy nearest its player, so a client's coordinates run on past the edge, whole widths away from the server's. Farfield stored, streamed and drew in one frame, so past the edge it drew nothing of the other side, and around a client whose frame had moved a width its LODs landed one width away from the game's chunks.
- **Decision**: two frames, and the turn from one to the other in one place on the client.
  - The store, the mirror, the stream protocol and the server stay in the world's frame: each section once, at its place inside the world. No message changes, so the protocol version does not move.
  - The renderer stays in the game's frame, so its geometry, culling and what it shares with the game do not change. The client turns a renderer key into the store's where it reads a section, asks the stream about one, or asks whether one exists (`SectionSource`, `SectionFrame`). A section the store writes reaches the renderer as its copies around the camera: the nearest and those one lap from it.
  - A section that lies across an edge is not one section of the store: the selector never draws it and always splits it (`LodSelector.Sections.crossing`), down to the level whose sections fit the world. A copy a width or a lap shift would put off the section grid is not drawn, and the selection does not descend through it (D.3).
  - The view stops at half the narrowest loop, so each place is drawn once (D.2); no fog marks that end, the user's choice.
  - The stream's radius checks, client and server, measure to the nearest copy of a section or region around the world.
  - Client mode folds each chunk's position before the store takes it.
  - The shape is read from the mod's public API by reflection (`compat/ExoticWorlds`); the arithmetic is pure, in `core` (`WorldWrap`). The mod's code is read for its concepts only (its licence is PolyForm Shield).
- **Rejected**:
  - A mirror kept in the client's frame: the client's frame moves with each crossing, so the mirror would be rewritten, and the server's pushes would need each client's frame.
  - The server moving each push to the copy nearest its player (the mod's per-player travel): the client knows its own player's position, the server need not.
  - Copying each section to its copies across the edge in the store (what the mod's own compatibility with another LOD mod does): it multiplies storage and writes, and a section across the edge still mixes two places.
- **Limit**: the noise preview is not built on a wrapped world (D.1). The mod folds its noise, and squeezes the climate of small worlds, only inside a context it opens around the game's own generation; the preview's reads run outside it and would draw terrain the world never has. An entry in the mod's API could lift it.
- **Limit**: a shape that mirrors the world at an edge (none of the mod's own; its API leaves room for other mods' shapes) is drawn as an endless world, with a warning.
- **Limit**: a width or a lap shift that a level's span does not divide leaves that level undrawn past the edge: its copies there are off the section grid, and are skipped, not split. The finer levels that fit draw nearer; a width of an odd number of chunks draws nothing past the edge. The presets' Overworld and Nether fit every level they use; the End's 3,840 blocks fit levels 0 to 3.
- **Limit**: an edge that is not on a level's grid splits that level's sections across it into finer ones, down to level 0; an edge on an odd chunk leaves a strip 32 blocks wide across it undrawn.
