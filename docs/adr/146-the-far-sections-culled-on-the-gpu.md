# ADR-146 — The far sections culled on the GPU

Status: accepted, 2026-11-13. The fourth test's 40 to 50 fps while moving
at 4K; item 4 of the next steps of the day ("fais le 2,3 et 4").

- **Context**: after ADR-145, the render thread in flight (Fabric pack,
  3840 x 2019, FOV 70, ZGC, 60 blocks a second) spent 3.4 to 3.7 ms a
  frame, of which 2.0 to 2.4 ms built the draw commands: the frustum test,
  the face directions that can face the camera, and the runs of adjacent
  direction groups, for about 22,000 sections each frame.
- **Decision**:
  - A compute shader (`shaders/lod_cull.comp`, one invocation per section)
    does that work: the frustum test against the six planes, the face mask
    as `FaceDirections` does, the runs of direction groups split at
    `INDEXED_QUADS`, appended with `atomicAdd` to three command lists
    (solid, cutout, plants). The passes draw them with
    `glMultiDrawElementsIndirectCount`.
  - Per slot, 16 ints of group bounds and flags (`CULL_INTS`) are written
    when a section's mesh is written; a freed slot is zeroed and reused only
    at the next selection, so a frame in flight never reads a slot that
    changed under it.
  - The selection splits its draw list once: to the GPU go the resident
    sections with quads, of level 2 or coarser, that look ready and lie
    outside a box of the render distance plus 4 chunks around the camera.
    The rest stays on the CPU loop (the near sections, whose order and
    blending with the game's chunks matter). Sections with a translucent
    group keep their sorted translucent pass on the CPU.
  - Sections without a mesh are dropped from both lists.
  - `-Dfarfield.cpuCulling=true` turns the GPU path off. The stat line
    gives the split: "N sections culled on the GPU, M on the CPU [why]".
- **Checked**: Fabric pack in production, same flight, same conditions:
  render thread 1.75 to 2.1 ms a frame (commands 0.54 to 0.66 ms) against
  3.4 to 3.7; about 21,800 sections on the GPU against 112 on the CPU.
  Captures at the spawn and far away against `cpuCulling`: 0.12 % and
  0.06 % of pixels differ. A NeoForge dev client joined to a Fabric dev
  server: 8,571 sections on the GPU against 455 on the CPU, no exception.
  Not checked: shader packs with GPU culling, the NeoForge pack.
