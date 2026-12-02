# ADR-183 — The fog hand-off after the game's fog setup call

Status: accepted, 2026-12-01. Amends ADR-181 (the fog, after the other
mods) and ADR-034, for Minecraft 1.20.1 and 1.21.1.

- **Context**: in a Fabric 1.21.1 pack of the user's, the game's terrain
  was in a haze that grew to the edge of the game's terrain and stopped
  there, the LODs crisp behind it. The pack has BCLib 21.0.13
  (https://github.com/quiqueck/bclib, MIT), which draws a fog of its own:
  at the start of the game's fog setup it sets its distances (from a
  quarter of the far plane to the far plane, divided by the biome's fog
  density) and cancels the rest of the setup. Farfield's hand-off was a
  hook at the end of that setup: a setup cancelled at its start never
  reaches it, nor any other mod's hook there (turning another mod's fog
  off in the pack changed nothing). So the fog was not moved out, and the
  LODs kept their own far fog, which the player had hidden. The same hook
  was in 1.2.1: not a change of ADR-181. 21 mods of that pack hook the
  game's fog setup.
- **Decision**: on 1.20.1 and 1.21.1 the hand-off runs once the game's
  call to its terrain fog setup has returned: a wrap of that call in the
  level renderer (`LevelRendererMixin`, MixinExtras' wrap, which is
  applied after the other mods' injectors and redirects), the rules in
  `TerrainFog`, a plain class both versions share. The fog mixin of these
  two versions is gone. The rules are ADR-181's, unchanged: a fog that
  ends in the last tenth before the far plane moves out to the LOD fog
  distance, one that ends closer is kept and taken by the LODs, the
  dimension's thick fog follows its own setting, fluids, blindness and
  darkness are left alone. Each outcome is logged once a session with the
  fog it met: `Terrain fog moved out to the LOD fog distance: the game's
  fog was 32.0 to 128.0 blocks, its far plane 128.0 blocks`.
- **Not chosen**: a second hook at the start of the setup, after the
  cancelling mod's (it depends on the order two mods' hooks are applied
  in); a mixin into the other mod (ADR-173: never); telling players to
  turn the other mod's fog off (it works, and stays the way around on
  1.2.1).
- **Checked** (2026-12-01, dev clients, minimized, 854x480, the test
  world, render distance 8, no mixin failure in any log):
  - Fabric 1.21.1 with BCLib 21.0.13 and its two libraries from the pack:
    the line above (32 blocks is a quarter of the far plane: its fog, not
    the game's 115.2), the forest by -925, 150, 1390 clear to the LODs
    with the LOD fog shown and hidden; with `render off` its haze is back,
    white from 32 to 128 blocks.
  - The Nether in the same run, and on Fabric 1.21.1 with Sodium 0.8.13
    and on Forge 1.20.1: `Terrain fog kept, the dimension's thick fog,
    and taken by the LODs: the game's fog was 6.4 to 64.0 blocks`, 2
    sections drawn at the thick fog distance vanilla, 128 to 136 once it
    is off, as before.
  - Without another mod (Sodium on Fabric 1.21.1, Forge 1.20.1): the
    game's fog met is 115.2 to 128.0 blocks, moved out; no fog ring at
    the edge of the game's terrain.
  - Living Horizons 1.14.2 on NeoForge 1.21.1 and Fabric 1.20.1: its fog
    met is 27.9 to 128.0 and 2.4 to 120.3 blocks, moved out; its haze
    runs over the LODs as in ADR-181, and `moddepth off` brings the edge
    back.
  - `gradlew build` green, the 12 jars.
- **Not checked**: the user's pack itself (542 mods) with the new jar;
  Fabric 1.20.1 and NeoForge 1.21.1 without another mod (each ran with
  Living Horizons); BCLib on 1.20.1; a mod whose fog ends beyond the far
  plane (left alone, as before); a shader pack. **Not done**: 1.21.11 and
  later, where the fog's data is changed inside the game's setup and a
  mod that replaces the setup or changes the data at its end still wins.
- **Checked after the first commit** (2026-12-01, the same kind of runs):
  - Fabric 1.20.1 and NeoForge 1.21.1 without another mod: the game's fog
    met is 115.2 to 128.0 blocks, moved out; the Nether as before.
  - The End with BCLib, on Fabric 1.21.1 (21.0.13) and Fabric 1.20.1
    (3.0.18): 145 sections drawn there, the far islands in view. On
    1.20.1 its fog did not show in the overworld of the test world (the
    game's own 115.2 to 128.0 was met).
  - The NeoForge pack run (384 mods, Sodium, Iris, render distance 4): the
    fog met is 57.6 to 64.0 blocks, moved out, no fog ring; 7,646 sections
    drawn. With a shader pack (Complementary Reimagined) the LOD programs
    build and 806 sections draw; its captures were not taken, the run was
    stopped as the PC ran short of memory.
- **Found on 26.x, not fixed here**: BCLib exists for Fabric 26.1.2, 26.2
  and 26.3 and for NeoForge 26.3. There it shortens the game's ambience
  fog to the render distance, in the End, the Nether and the biomes that
  carry its data. In the End, Farfield reads that fog as a dimension's
  thick fog and draws no LOD at all: 0 sections against 145 without it,
  on the four of them (the overworld and the Nether are as without it).
  The game reads its ambience fog distances from the dimension's
  attributes on 1.21.11 and later, so a fog a mod shortened can be told
  from the dimension's own: the rule of ADR-181 can be applied there.
