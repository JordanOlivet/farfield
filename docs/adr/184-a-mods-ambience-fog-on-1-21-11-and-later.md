# ADR-184 — A mod's ambience fog on 1.21.11 and later

Status: accepted, 2026-12-01. Amends ADR-034 and ADR-181 for Minecraft
1.21.11, 26.1.2, 26.2 and 26.3; follows ADR-183's last entry.

- **Context**: on these versions the fog is two fogs (ADR-165), and the
  fog mixin told a dimension's thick fog by the values it found: an
  ambience fog ending closer than 512 blocks. BCLib (Fabric 26.1.2, 26.2,
  26.3, NeoForge 26.3) shortens the ambience fog to the render distance
  as the game fills it, in the End, the Nether and the biomes that carry
  its data. In the End, Farfield read that as thick fog, left it alone at
  the default thick fog distance (vanilla) and drew no LOD: 0 sections
  against 145 without it, on the four of them. The user: "corrige 26.x".
- **Decision**: a dimension has thick fog when the fog distance the game
  reads from the dimension's attributes ends closer than 512 blocks (the
  Nether's 96), whatever the frame's fog data holds. An ambience fog found
  shorter than that in a dimension without thick fog was shortened by a
  mod, and takes ADR-181's rule: ending in the last tenth before the far
  plane, it moves out as the game's fog does; ending closer, it is kept
  and the LODs take it. The rule is `TerrainFog.afterEnvironment`, one
  method for the four versions, called by each version's fog mixin at the
  place it had; the mixins hold nothing else. The outcomes are logged as
  on 1.20.1 and 1.21.1 (ADR-183).
- **Not done**: the hand-off after the game's fog setup call on these
  versions (ADR-183's wrap): a mod that changes the fog's data at the end
  of the setup still comes after Farfield there. Living Horizons does, and
  derives its fog from the distances Farfield moved (ADR-181).
- **Checked** (2026-12-01, dev clients, minimized, 854x480, the test
  world, render distance 8, the forest by -925, 150, 1390, the End at 420,
  110, 0 and the Nether; no mixin failure in any log):
  - With BCLib, Fabric 26.3 (26.302.2), 26.2 (26.201.6), 26.1.2
    (26.101.6) and NeoForge 26.3 (26.303.0): the End draws 145 or 146
    sections, the far islands in view, where it drew none; the overworld
    480 or 481 and the Nether 2, as without it.
  - Without it, Fabric 26.3 and both loaders of 1.21.11: 480, 145 or 146
    and 2 sections, as before the change; the log says `Terrain fog moved
    out to the LOD fog distance: the game's fog was 0.0 to 1024.0 blocks,
    its far plane 128.0 blocks`, then `kept, the dimension's thick fog,
    and taken by the LODs: the game's fog was 10.0 to 96.0 blocks`.
  - Living Horizons 1.12.0 on NeoForge 26.3: its haze runs over the LODs
    as in ADR-181.
  - `gradlew build` green, the 12 jars.
- **Not checked**: the fog BCLib's line would show in the End (each
  outcome is logged once a session, and the overworld's came first: the
  sections drawn tell it); BCLib with a biome fog denser than 1 (BetterEnd
  or BetterNether installed); NeoForge 26.1.2 and 26.2 (BCLib has no file
  there); the thick fog distance off in the Nether on these versions.
