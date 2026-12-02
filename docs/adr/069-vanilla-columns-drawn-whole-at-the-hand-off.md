# ADR-069 — Vanilla columns drawn whole at the hand-off

**Date**: 2026-10-25 · **Status**: rejected (both versions reverted the same day)

The user, Fabric dev client without Sodium, walking along the vanilla
edge over a shallow sea: "de petites portions de terrain/eau disparaître
puis réapparaître très vite". Not seen with Sodium. The frames of their
video show, for one frame, vanilla kelp, seagrass and sea floor with no
water over them.

- **Cause**: vanilla builds and lists a new chunk's sections one at a time
  and draws each once listed. A sea floor section (kelp, sand) can be drawn
  a frame before the section above it that holds the water's surface. The
  LODs give way per section (ADR-052), so the LOD water of that upper
  section is drawn, but the LODs draw before the game's terrain and clear
  the depth after: the vanilla floor covers that water. A second video with
  level colors showed it plainly: a chunk switching from LOD to vanilla
  showed its dry floor for one frame (frames 111, 372, 494 and 517 of
  `flicker2.mp4`).
- **Decision**: before vanilla draws, the hand-off goes down each column it
  draws from the camera's height. Once a section with blocks, in view, is
  not drawn by vanilla (not built, or not in its list yet), the sections
  below it leave vanilla's list for that frame and the LODs draw them. The
  first version held back only sections below one listed but not built,
  and missed the water section not listed yet. Vanilla rebuilds the list
  only at a frustum update (a turn of the camera, a graph update), so the
  sections held back go back into it at the next frame and wait again only
  while their column is not whole. The stat line counts them.
- Sodium keeps its own lists; the user did not see the effect there.
- **Rejected**: neither version removed the effect in the user's walk ("ça
  le fait toujours", twice), while the second held back thousands of
  sections every 10 s even with the camera still, so the LODs drew columns
  in place of built vanilla terrain. Both were reverted. The effect is not
  a regression: the flicker-free runs earlier that day were in the user's
  Sodium pack. Known limit of the vanilla renderer (no Sodium) since
  ADR-052. The likely real fix is to draw the LOD translucent pass after
  vanilla's opaque terrain (vanilla's floor then cannot cover the LOD
  water), which needs a depth range shared with vanilla: not started.
- To check: the user's walk along the edge with the stat line's count
  above 0, and no column of LODs left in place of built vanilla terrain.
