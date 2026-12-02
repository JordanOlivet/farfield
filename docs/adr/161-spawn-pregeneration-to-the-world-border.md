# ADR-161 — Spawn pregeneration to the world border

Status: accepted, 2026-11-16. The user: "autoriser preview_spawn_radius a
aller à plus que 16384. Il devrait pouvoir aller jusqu'au max, soit la
bordure", answered "go 1 2 4 3".

- **Context**: a pregeneration task built every level of the pyramid over
  its whole radius (ADR-123, ADR-126), capped at 16,384 blocks. Every level
  to the border would be some 10^10 level-0 tiles; already at 16,384 it is
  about 3,200.
- **Decision**: the radius goes to `PreviewPyramid.MAX_RANGE`, past the
  border. Within `PregenTasks.FULL_RADIUS` (16,384) a task builds every
  level, as before, for players anywhere there. Past it, a level's tiles
  within the range a player at the center wants that level at
  (`PreviewPyramid.range`) and where its steps need it (`step` at a detail
  of 4, a client's usual one): what a player standing at the center sees to
  the radius, a few tiles a level.
- **Left**: past the full radius, the level-0 tiles around a player far from
  the center are still built when the player comes; a client with another
  detail wants other levels.
- **Checked**: unit test (the tiles past the full radius, under 400 to the
  border, each one a step needs; the full disc unchanged).
