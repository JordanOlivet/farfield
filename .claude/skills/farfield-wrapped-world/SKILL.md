---
name: farfield-wrapped-world
description: Use when a world wraps: torus, cylinder, Exotic Worlds.
category: minecraft-modding
---

# Farfield wrapped worlds (ADR-191)

A world that wraps is stored once, in its own frame, and drawn in the game's frame, where each section has copies one lap apart. The arithmetic lives in `core/world/WorldWrap` (pure, unit tested); the frame turn lives only at the client edge (`SectionSource`, `SectionFrame`).

1. **Edge sections are split, never drawn whole.** A section that straddles an edge is split into its children (`LodSelector.Sections.crossing`) down to the level whose sections fit the world.
2. **A copy off the section grid is skipped, and the descent stops there.** A width or lap shift that a level's span does not divide puts copies off the grid; splitting them visits about 450,000 sections per selection on a 10,000-block world. An edge on an odd chunk is the one case that splits down to level 0.
3. **Nearest copy searches laps outward.** With a lap shift, another lap along Z can bring the wider loop nearer, several laps away. Try laps outward from the nearest along Z until Z alone is farther than the best; one lap either side is wrong.
4. **The view stops at half the narrowest loop**, so each place is drawn once. The fog distance is capped at the same reach (opaque there; none when the player turns the fog off): the user first chose no fog, then asked for it on 2026-12-11 after the edge flicker below. The cut is a distance test on each section's nearest point: a coarse section inside the cut draws whole, and its finer children beyond the cut are dropped, so terrain appears and vanishes at the view's edge as the player walks. Before blaming a regeneration for an edge flicker, look at a horizon band of a series of captures (`screenshot-pixel-compare`).
5. **Distance checks measure to the nearest copy** of a section or region (`WorldWrap.boxDistanceSquared`), on the client and the server stream. A run shows that only when the stream radius is under half the world's width: a 1,024-block torus at the default radius of 4,096 puts every section in range by the raw distance too. For the server check, lower `streaming_radius` under half the world's width in the server config (256 worked on the small torus), force-load the strips across the edge, and look across it from the client. Then plant the raw distance (`boxDistanceSquared(null, ...)`) into the three server checks: the terrain past the edge must vanish, or the run proves nothing. Revert the plant with `git checkout --` on that file and confirm `git status` is clean.
6. **No noise preview on a wrapped world.** The mod folds noise only around the game's own generation; the preview would draw terrain the world never has (ADR-191 D.1). Tiles built before a Farfield knew the world wraps stay on disk: `LodLevel.open` deletes the store's `preview` folder of a wrapped level at open and logs `noise preview files deleted`; the renderer then never shows a preview there, and `StreamClient` asks for none, whatever a mirror holds.
7. **Check expected values by hand.** A failing wrap test was its own coordinates, not the code: recompute the edge position before changing `WorldWrap`.

Check: `.\gradlew.bat :core:test` (`WorldWrapTest`, `LodSelectorTest`). In game, a dev server on the `torus_small` world (1,024 blocks), a streamed client flies across the edge both ways and the view stays continuous. A new world cannot show a leftover preview: also open a copy of a world an older Farfield built (the Fabric 1.21.1 test world held 141 preview files), and check that `debug here` past the edge reads `preview section: not meshed` at every level. In client mode, a flight more than a lap east leaves the client's store holding only the world's own regions. Before reading any result on a wrapped world, grep the log for the `LOD renderer:` line with `wraps around`: its absence means the frame was never split, whatever the screen shows. On the series of 7 pairs (2026-12-11), `debug here` 544 blocks past the edge read stored terrain on each pair, and the view held 410 to 461 sections.

Stream key rules across the frame: `farfield-lod-streaming`, item 24.
