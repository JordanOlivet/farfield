# ADR-195 — A seasons mod's snow on the LODs, from its data or the precipitation

Status: accepted, 2026-12-14.

- **Context**: Ecliptic Seasons draws its seasonal snow on the game's terrain only, by swapping the top of the blocks when the game draws them, from data it keeps per chunk: the LODs stay green in winter (R-33, found in the user's test of R-24). Far terrain has no such chunk data. For far terrain the mod's own rule (its Distant Horizons integration) needs two values per biome only: a top block is snowy at or above the biome's snow line, or when the biome's snow depth now (0 to 100, rising while it snows, melting after) is above a draw fixed by the block's position. The mod also turns each biome's precipitation in the game to snow while its season may snow there. The values sit in the mod's own classes, outside its public API.
- **Decision**:
  - The LODs' shader draws the top face of an opaque block under the open sky (full sky light in front of it, as the mod snows a column's top only) as snow by that rule, from a table of two values per biome slot (a cover from 0 to 100 and a snow line), the biome being the column's surface biome (so quads without a biome of their own take it too). An entry never written reads as no snow. Not under a shader pack, whose programs draw the LODs.
  - The table comes from the mod, through an addition to the client API (ADR-173): `FarfieldClientApi.provideSnow(modId, SnowProvider)`, asked on the render thread once a second per biome by its id. The API's version stays 1, as for ADR-181: nothing existing changes.
  - While no mod provides it, the table is guessed from the game's precipitation: snow at sea level covers the biome; else the lowest height where it snows, found by halving, is its snow line. A provider that throws is logged once and the guess takes over.
  - Both run only once a provider was given or a mod's tints are followed (R-24); without them the snow table is neither bound nor read, the shader's snow uniform stays off, and the frame adds the reads of a provider field and a flag (ADR-194). Any mod's own grass or foliage resolver turns the guess on, a seasons mod or not: the guess then whitens the biomes where the game's precipitation is snow and the heights above their snow line, which is where the game's own world generation lays snow too; accepted, as a provider replaces the guess.
  - The user chose the API with the fallback on 2026-12-14, so a player gets snow at once and the exact snow once the mod adopts the call.
- **Rejected**:
  - Reading the mod's values from Farfield by reflection on its internal classes: they are not its API, and an update of the mod would break it silently. A test bridge does it in a scratchpad, never shipped.
  - The fallback alone: a whole biome turns white for the whole snowy term, where the mod's snow builds up over days; near the game's terrain the two differ.
  - Snow carried in the LOD data: the mod's snow is not in the chunks, and it changes with the season, which would mean meshing the world again.
  - A snow material per block in the looks: the same block is snowy in one biome and not in another.
