# ADR-208 — The animated textures move on the LODs, from frames kept in memory

Status: accepted, 2027-01-02. Completes ADR-025 and ADR-078.

- **Context**: lava, water, magma and the other animated blocks stood still on the LODs, by one frame of their animation, beside the game's moving ones. The user asked for them in 1.5.0 (R-55).
- **Decision**:
  - A look is baked and cached with its typical frame, as before: neither the looks cache nor its format changes.
  - Once a mesh on the GPU holds a material whose texture is animated, its look is baked again by each frame, 1 ms a frame of the game at most, and its faces take tiles of their own. The moving tiles have rows of the face atlas to themselves.
  - At each tick of the game the tiles whose frame changed are written, all mip levels, and their rows uploaded. Nothing is done in a frame where the tick has not changed.
  - The frame comes from the game's own animation (its steps, their times, their fade) and from the ticks the block atlas has played, counted since it was made: both sides of the edge show the same frame.
- **Not chosen**: copying the pixels from the game's atlas on the GPU: it needs no frames in memory, but Sodium stops updating the textures no visible section uses, and the lava seen far away only would stand still. All the frames in the atlas and the shader picking one: nothing to upload, but the atlas holds 65,534 tiles and a large pack has over 17,000 frames before their rotations and tints. A tile rewritten in place, shared with still looks: a block whose still texture is the same as one frame of another's would start to move.
- **Limits**: a look with several animations follows the first one. A look a mod colors anew at runtime (ADR-194) stays still. A texture with holes in some frames only keeps the holes' rule of its typical frame. The mean color far faces take past the texture distance does not move.
