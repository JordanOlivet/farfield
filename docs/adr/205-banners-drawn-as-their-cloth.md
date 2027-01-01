# ADR-205 — Banners drawn as their cloth

Status: accepted, 2027-01-01. Amends ADR-036 for banners.

- **Context**: a player reported that flags do not show in the LODs (R-51). ADR-036 leaves out every block without a collision shape that is not a plant, and banners are such blocks. Two things kept them from its boxes: the game draws them with a renderer of their own, so their model has no faces and its only sprite is oak planks, and their outline shape is not their cloth (a post 8 wide for a standing one, the upper half only for a wall one).
- **Decision**:
  - A banner is a shaped block (ADR-036) whose boxes are its cloth, with the sizes of the game's banner model rounded to sixteenths (`BannerBoxes`): it rises into the block above when standing, and hangs into the block below on a wall. It is one box on the nearest side; half way between two sides, five boxes step along the diagonal (30 faces), since one box was seen edge-on from the front and nearly vanished (read on a capture).
  - A box may leave its voxel. Its five bits a coordinate already reach 31 sixteenths; bit 30 draws it one block lower. Ambient occlusion still reads the block's own voxel.
  - Its look is the wool of its base color (`BlockKeys.lookOf`). `BAKE_VERSION` goes to 3: the looks cached before hold the planks.
  - Coarser levels do not change: a banner weighs as a fence does, and already did (a cell of eight thin blocks that picks a banner, left out before, is now a cube of wool, as it is for a fence). No store is rebuilt, and the banners of the LODs already built show.
  - The game draws its banners as far as its own terrain while the LODs are drawn (`BannerRendererMixin`), in the place of 64 blocks: the LODs start where that terrain ends, so a banner seen from afar vanished on the way and came back at 64. The user's choice, against leaving that gap.
- **Not chosen**: the patterns, which live in the banner's block entity: the stores hold block states only, so a village's or an outpost's banner shows its base color. The pole and the bar: a block's boxes share one look, and they would be wool too. The other eight rotations as they are: boxes follow the axes, and the nearest side is a sixteenth of a turn away.
- **Limits**: the patterns appear where the game's terrain starts. Another mod's flags are drawn when their block extends the game's standing or wall banner, and stay out otherwise. A cloth that leaves its section is culled with that section.
