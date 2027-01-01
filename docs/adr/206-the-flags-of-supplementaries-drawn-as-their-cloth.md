# ADR-206 — The flags of Supplementaries drawn as their cloth

Status: accepted, 2027-01-01. Amends ADR-205.

- **Context**: ADR-205 draws the banners in the LODs, and leaves out a mod's flags whose block does not extend the game's banner. The flags of Supplementaries, a common mod, are such blocks (R-53): a pole in the block's middle and a cloth that flies sideways from it, one and a half blocks long, drawn by the mod's own renderer up to 128 blocks.
- **Decision**:
  - These flags are told by their names, one block a color, and drawn as the banners are: one box, the cloth at rest (`FlagBoxes`), as high as its block, from the pole toward the side the block faces, in the wool of its color. It ends two sixteenths short of the mod's, where a box's coordinates stop.
  - A box may leave its voxel on any side: the two top bits of its `int` draw it one block back along one axis, in the place of the one bit that lowered it.
  - No neighbor hides a face of a box that leaves its voxel, since the face goes on past that neighbor.
  - The hand-off to the game's terrain follows the block that holds the cloth, for banners too, not the block a part of the cloth lies in. Across that border a cloth would be cut, or drawn twice. The vertex shader gives the block's coordinates modulo 4 in the free bits of the hand-off flags, so no varying is added.
  - The mod draws its flags as far as the game's terrain while the LODs are drawn (`FlagRendererMixin`), as ADR-205 does for the banners. The mixin is skipped without the mod.
- **Not chosen**: a general rule for every mod's flags: nothing common tells where a cloth hangs. A dependency on the mod: the name and the facing are in the block state, which is all the stores hold.
- **Limits**: a flag in the LODs does not wave, shows its base color without its pattern, has no pole, and keeps its block's facing when another mod gives Supplementaries a wind. Another mod's flags still show only when their block extends the game's banner. A name changed by the mod would take its flags out of the LODs again, without an error.
