# Architecture Decision Records

Lightweight ADR log. One entry per structural decision; newest at the bottom.
Decisions here are **binding**: revisit one only with a new entry that names
the one it replaces (and set the old entry's status to `superseded by
ADR-NNN`), never by rewriting history.

Status values: `proposed` (written, awaiting the user's call) · `accepted` ·
`superseded by ADR-NNN`.

Background for most entries: `docs/analysis/lod-engine-state-of-the-art.md`
(the analysis and Q&A of 2026-10-14).

## ADR-001 — A fresh project, and what we may reuse

**Date**: 2026-10-14 · **Status**: accepted

Farfield is a new LOD mod in a new repository, replacing our Neo-Voxy fork of
Voxy. Voxy is "All rights reserved, do not redistribute", so a fork can never
be published.

- Neo-Voxy was never published, and much of it is our own design (server
  streaming with cache epochs, bloom filters and congestion control, debug
  tooling, the multi-loader layer). Those **concepts are reused freely**.
- No code is copied as is from Neo-Voxy. Parts that came from Voxy are
  rewritten from their observed behavior, never ported.
- Distant Horizons (LGPL-3.0), Iris (LGPL-3.0), Sodium (PolyForm Shield) and
  research papers are read for ideas; copying their code is out unless a
  later ADR accepts the license consequences.

## ADR-002 — Identity

**Date**: 2026-10-14 · **Status**: accepted

- Name **Farfield** (the far field of a renderer). Modrinth slug `farfield`
  and the CurseForge name were free on 2026-10-14.
- Mod id `farfield`, Java package root `io.lakio.farfield` (same domain as
  Krios).
- Repository: private `JordanOlivet/farfield` until the mod is presentable.

## ADR-003 — License deferred

**Date**: 2026-10-14 · **Status**: accepted

The license is chosen before the first public release (options compared in
the analysis, §2). Until then the code is private and "All rights reserved"
(`LICENSE`, `license=All-Rights-Reserved` in the mod metadata).

## ADR-004 — Minecraft versions

**Date**: 2026-10-14 · **Status**: accepted

- **1.21.1 first** (Java 21): the version the user plays, with the surrounding
  modpack ecosystem to test against.
- **26.x planned from the start**: Minecraft made Vulkan its default graphics
  API in 26.4 and requires Java 25 since 26.1. Everything Minecraft-specific
  stays in thin adapters (ADR-006) so a 26.x adapter and a Vulkan backend
  (ADR-007) can be added without touching the engine core.
- How several Minecraft versions are built (per-version modules, Stonecutter,
  branches) is decided when the 26.x work starts.

## ADR-005 — Loaders and server platforms

**Date**: 2026-10-14 · **Status**: accepted

- NeoForge and Fabric from day 1, MultiLoader Template pattern as in Krios
  (`common` compiled against vanilla, thin loader projects, Java
  `ServiceLoader` platform services). No Architectury.
- Server side: the NeoForge/Fabric server mod first; a Paper/Folia plugin once
  the network protocol is stable.
- Target operating systems: Windows and Linux first. macOS stays possible
  later (Mojang ships Vulkan on macOS through MoltenVK).

## ADR-006 — Project layout

**Date**: 2026-10-14 · **Status**: accepted

| Project | Content | Minecraft on the classpath |
|---|---|---|
| `api` | Public API surface (internal until the public release) | No |
| `core` | The engine: data model, mips, storage, compression, LOD selection, meshing, jobs, protocol codecs | No |
| `common` | Minecraft-facing code: chunk snapshots, registries, events, rendering hooks, mixins | Vanilla (NeoForm + Parchment) |
| `neoforge`, `fabric` | Entry points and platform services | Loader |

- `api` and `core` never import Minecraft or loader classes: they are unit
  tested and benchmarked on their own, and survive Minecraft updates.
- Each loader jar is compiled from the sources of `api`, `core`, `common` and
  the loader project: one jar per loader, no nested jar for our own code.

## ADR-007 — Rendering architecture

**Date**: 2026-10-14 · **Status**: accepted

- **Direction "A then D"** (analysis §15): 3D voxel bricks with a mip
  pyramid, rendered by a GPU-driven rasterizer (GPU culling and LOD
  selection, indirect draws). The design leaves room for a later far tier for
  the extreme horizon (2.5D summary or ray marching).
- A rendering hardware interface (RHI) with capability tiers. **OpenGL 4.6
  first** (1.21.1). Native Vulkan for 26.x, adopting the game's Vulkan device.
- No CPU-driven fallback renderer for GPUs without compute for now; the RHI
  keeps the door open if players need it.
- No announced minimum hardware: presets and options scale the cost up or
  down.

## ADR-008 — Data model

**Date**: 2026-10-14 · **Status**: accepted

- Canonical model: **3D paletted bricks** with a mip pyramid (analysis §5,
  option C), not Distant Horizons-style columns.
- A 2.5D summary level (height, top material, color) is added later for the
  farthest ring and the future world map.
- Deduplication of identical bricks/subtrees (DAG-style) is evaluated at the
  storage layer in spike S1.
- Persisted block and biome identities are string keys plus the data version;
  an unknown key decodes to a placeholder and never throws.

## ADR-009 — Storage

**Date**: 2026-10-14 · **Status**: accepted

- The on-disk format is chosen from measurements of spike S1 on real worlds:
  a custom paged format vs LMDB, both with domain transforms first (palette,
  bit packing, run lengths, parent-mip residuals) then zstd with trained
  dictionaries.
- Default preset balances size and speed.
- RocksDB is rejected (native weight, compaction behavior; our Neo-Voxy
  database was 1.7x the size of the world's region files).

## ADR-010 — Visual target

**Date**: 2026-10-14 · **Status**: accepted

Faithful near, colors far: real textures (8 to 16 px per face) on the first
LOD levels, averaged colors on the coarse levels. Exact level split tuned
later per preset.

## ADR-011 — Hand-off with vanilla terrain

**Date**: 2026-10-14 · **Status**: accepted

Sodium (or vanilla) renders near terrain, Farfield renders beyond. The
transition band is a first-class feature: exact occupancy instead of coarse
bounding boxes, the same lighting, AO, normals and fog as vanilla, and a
dithered fade. Replacing the near-terrain renderer is not planned.

## ADR-012 — Shader packs

**Date**: 2026-10-14 · **Status**: accepted

- Goal: any shader pack works without pack-specific configuration, as far as
  possible (spike S7 measures how far).
- Paths: feed the packs' existing Distant Horizons programs where Iris
  allows it; draw through the packs' own terrain programs otherwise; propose a
  generic LOD contract to Iris and its Vulkan successor (Aperture).
- Reference packs: Complementary Reimagined, BSL, Photon, plus one pack with no
  LOD support at all.

## ADR-013 — Multiplayer and network

**Date**: 2026-10-14 · **Status**: accepted

- **Surface only by default**: the server never sends enclosed or underground
  data unless the operator enables full data (anti-x-ray, privacy, bandwidth).
- LOD data travels over the game connection under a **strict bandwidth
  budget** in small interleaved frames, so gameplay packets are never delayed
  (lesson of Neo-Voxy's 16 MB/s flood). An optional side channel (dedicated
  port or HTTP tiles) comes later.
- Client-driven pull with per-section versions or hashes; protocol versioning
  and capability negotiation from the first release.
- Designed for large servers: load tests, bounded memory per player, metrics
  for operators.

## ADR-014 — Language and toolchain

**Date**: 2026-10-14 · **Status**: accepted

Java (no Kotlin runtime dependency). Gradle 8.10, Fabric Loom 1.8, ModDevGradle
2.0.49-beta, Parchment mappings, JUnit 5 for `api`/`core`. NeoForge 21.1.229
in dev (the Forgified Fabric API inside Sodium 0.6.x needs 21.1.115+), Fabric
Loader 0.16.9 and Fabric API 0.109.0+1.21.1 (newer Fabric API builds need a
newer Loom).

## ADR-015 — Conventions and process

**Date**: 2026-10-14 · **Status**: accepted

Based on Krios and Neo-Voxy:

- Everything in git and on GitHub is in English (code, comments, docs,
  `CLAUDE.md`, commits, PRs). Conversation with the user is in French.
- ADRs here; plans in `docs/plans/` as checklists with item IDs; one progress
  log per working day in `docs/progress/YYYY-MM-DD.md`, committed with the
  work it describes.
- Conventional Commits, with a `Co-Authored-By` trailer when Claude wrote the
  change.
- Bootstrap pushes go directly to `main`; once the user declares the base
  done, branches and PRs (the repository squash-merges).
- CI: thin caller in `.github/workflows/` delegating to
  `JordanOlivet/ci-workflows`.

## ADR-016 — Deferred scope

**Date**: 2026-10-14 · **Status**: accepted

Planned but not in the first milestones: importers for Distant Horizons, Voxy
and Neo-Voxy data; the public API (an internal `api` project exists from the
start); the Paper plugin; the LOD side channel; a CPU-driven fallback
renderer; the world map showing each chunk's LOD state and errors (v2).

## ADR-017 — Region-file import

**Date**: 2026-10-14 · **Status**: accepted

Outcome of spike S5 (numbers in `docs/progress/2026-10-14.md`).

- The Anvil reader lives in `core` and has **no dependency**: region header,
  external `.mcc` chunks, zlib/gzip through the JDK, and our own decoder of
  the "LZ4Block" stream that 1.20.5+ writes for compression type 4 (checked
  against lz4-java in tests only). NBT is walked in place by a cursor that
  reads the fields LODs need and skips the rest, without building tag trees.
- Supported chunk format: 1.18 and later (DataVersion 2844+), which covers
  1.20.1 and 1.21.x. Older chunks are counted and skipped.
- Decoded chunks keep the game's shape: per-section palette of registry ids
  over canonical string keys (`name[k=v,...]`, properties sorted), 4096
  palette indices, 64 biome indices, sky/block light nibbles. Holders are
  reused per worker, so a sink sees a chunk only for the duration of the
  call.
- Only `full` chunks are imported by default; partially generated chunks
  are counted per status.
- Import pipeline: one worker per region file, nearest region first; the
  sink runs on the worker (backpressure by blocking); a shared rate limit in
  chunks per second; pause, resume, cancel at chunk granularity; an
  append-only checkpoint of completed regions (keyed by name, size and
  modification time) to resume an interrupted import.

## ADR-018 — Meshing on the CPU with binary greedy meshing

**Date**: 2026-10-14 · **Status**: accepted

Outcome of spike S2 (numbers in `docs/progress/2026-10-14.md`).

- LOD geometry is meshed **on the CPU** in `core` by binary greedy meshing
  (bit-column occupancy, face culling 32 voxels at a time, greedy merge of
  32x32 bit planes). At 122 to 139 µs per 32³ section on one core with no
  allocation, GPU meshing in compute is not needed; it stays an option.
- Output: **8-byte quads** for vertex pulling (position, size, direction,
  20-bit material, 16 bits reserved for light and ambient occlusion),
  **grouped by face direction**.
- Mesher input: `LodSection`, 32³ voxels in 8³ paletted bricks, uniform
  bricks without data. Its storage encoding is decided by spike S1
  (ADR-009); this ADR only fixes the in-memory shape the mesher reads.
- Material classes (air, opaque, translucent) come from the Minecraft side;
  faces between two translucent voxels are culled whatever their materials.
- Not decided yet: how light and AO enter the merge key (it lowers the merge
  ratio), shapes of non-cube blocks, cracks between LOD levels.
- The user's concern: CPU-heavy modpacks may leave no CPU for meshing.
  Mitigations: meshing runs only when a section arrives or changes (not per
  frame), on low-priority workers under a configurable budget; the CPU
  share of LOD work is measured in the user's ~400-mod pack during the
  in-game check (E.5). GPU meshing stays possible later without touching
  the renderer, since a compute shader can emit the same 8-byte quads; it
  gets its own spike once the OpenGL 4.6 RHI exists (after E.3), or earlier
  if E.5 shows the CPU cannot keep up.

## ADR-019 — LOD storage format and container

**Date**: 2026-10-14 · **Status**: accepted

Outcome of spike S1 (numbers in `docs/progress/2026-10-14.md`). Refines
ADR-009.

- **Record format**: one record per 32³ section and level, encoded by
  `SectionCodec` (palette of material ids, uniform bricks as one value,
  bit-packed indices, light as nibble bricks, biome cells), then **zstd**,
  level 9 by default (13 % smaller than level 3; writes are background
  work, reads cost the same).
- **Two store-time transforms**, applied when a section is written:
  - *hidden voxels*: an opaque full cube whose six neighbors are opaque full
    cubes is replaced by the most common visible material of its brick. It
    never shows, and the LOD is rebuilt from the real chunk when anything
    around it changes. Mips are built before the transform, from full data.
  - *face light*: light is kept only on non-opaque voxels next to a
    non-air voxel (where a face can take its light); other voxels take the
    brick's most common kept value.
  Together they make the store 36 % smaller than the plain codec. They need
  the opacity of block states at store time (Minecraft side, like the
  mesher's `MaterialClassifier`); partial blocks must not count as full
  cubes once level 0 renders shapes (analysis §8.2).
- **Not adopted** (measured, no gain): trained zstd dictionaries (sections
  are 20 to 30 KB raw, dictionaries made them about 4 to 5 % *larger*),
  residuals against the parent mip (0 to 0.6 % larger), brick deduplication
  (1.6 to 4.9 % of bricks are duplicates), whole-byte indices with an "up"
  filter (16 % larger).
- **Container: `LogStore`**, our append-only log with CRC32C per record, an
  index snapshot for fast open, torn-tail recovery and offline compaction;
  one file per level and 32x32 section columns. Chosen over LMDB: 1 % disk
  overhead instead of 45 to 49 % (LMDB stores 2 to 5 KB values in whole
  overflow pages, and on Windows its file is preallocated to the map size),
  no native library, and it survived the same kill tests. LMDB reads
  faster (3.6 µs vs 6.6 to 7.0 µs per record on one thread, 2.3 M vs 0.8 M
  records/s on 14 threads), far above what rendering needs.
- **Open**: which zstd implementation ships (a pure-Java one such as
  aircompressor if it is fast enough, otherwise LWJGL's zstd bindings and
  their natives), decided when the store is wired in; compaction policy
  (garbage ratio, when to run); per-section versions for the network sync.

## ADR-020 — Downsampling rule for the mip levels

**Date**: 2026-10-14 · **Status**: accepted

Plan item E.1, analysis §5.3. `MipBuilder` builds level N+1 from 2x2x2
voxels of level N; it replaces the provisional majority vote of spike S1.

- **Block shapes** come from the Minecraft side (`MipBuilder.Shapes`):
  empty, sparse (plants, flowers, torches, rails, fences, panes, walls),
  cover (slabs, snow layers, carpets, paths), full (any full cube, opaque or
  not: stone, leaves, glass, water).
- **Occupancy**: weighted vote, full 4, cover 2, sparse 1; the parent voxel
  is solid from a weight of 8. Two full children are enough, so one-block
  walls, floors and trunks survive (a majority vote erases them and makes
  forests bald), an isolated block disappears, and plants alone never raise
  the ground. A feature survives to level k when it is at least 2^k blocks
  long along one axis.
- **Material**: what is seen from above. Per child column, the highest
  non-sparse voxel, else the highest sparse one; the most frequent of the
  four, ties to one seen in the upper layer. Water over sand stays water,
  snow layers over grass stay snow, plants over a grass block show the
  block.
- **Light**: maximum of the children. **Biome**: most frequent known biome
  of the eight child cells.
- Cost: mip building on `server-pregen` took 26 s of worker time instead of
  39 s with the S1 rule (brick-wise, uniform bricks without per-voxel work);
  levels 1 to 4 now add 25 % to the store instead of 21 %.
- **Not yet**: averaged colors per cell for the far levels (needs the
  material layer, analysis §5.4), a coverage value for leaves, and the
  selection hysteresis against flicker between levels (§9.2). The weights
  may be tuned after the in-game look check (E.5).

## ADR-021 — zstd implementation and the LOD world engine

**Date**: 2026-10-14 · **Status**: accepted

Closes the open points of ADR-019 that the ingest path (E.2) needed.

- **zstd: aircompressor 0.27** (pure Java, Apache 2.0, 255 KB, nested in
  both loader jars; no natives). Measured on 2,000 level-0 sections of
  `main-install` (codec bytes, one thread): same size as zstd-jni level 3,
  compression 62 µs vs 24 µs (level 3) and 152 µs (level 9), decompression
  13 to 17 µs vs 8 to 11 µs. Its compressor has no level setting, so the
  store is about 12 % larger than at level 9; any later compressor writes
  frames the same decoder reads, so switching costs no migration.
- **Store layout** (`SectionStore`): one `LogStore` per level and region of
  32x32 section columns, `sections/L<level>/r.<rx>.<rz>.ffl`, opened
  lazily; record payload = raw length (4 bytes) + zstd frame of the
  `SectionCodec` bytes. Block-state and biome keys in `block_states.txt` and
  `biomes.txt`, one per line in id order, forced to disk before any record
  that may use a new key.
- **`LodWorld`** (one per dimension, owns no thread): `ingest(ChunkData)`
  writes a chunk into its level-0 sections through a write-back cache
  (2,048 sections by default; idle sections flushed by the caller, the
  oldest written when it overflows), so the four chunks of a 32-block
  column cost one write; unchanged encodings are not rewritten; writes mark
  parents dirty and `buildMips` rebuilds them level by level, in parallel
  within a level. The importer feeds chunks in 2x2 groups for this.
- Measured on `server-pregen` (8 threads): 4,750 chunks/s from region files
  to level 0, mips 1.6 s for 10,596 parents, store 111 MB (42 % of the
  region files, store-time transforms not applied yet).
- **Not yet**: the store-time transforms of ADR-019 (they need the
  material classes at write time and neighbor-aware rebuilds), compaction
  of the region logs, per-section versions for the network.

## ADR-022 — Who builds the LODs: three modes, one engine

**Date**: 2026-10-14 · **Status**: accepted

Plan items E.2, E.2b and E.6. Rewritten before acceptance: the first
version covered the logical server only; the user asked that a client
with Farfield on a server without it still builds and renders LODs, and
that this be designed from the start.

- **One engine, several producers.** `LodWorld` (ADR-021) only sees
  `ChunkData` and owns no thread. A side-neutral pipeline (`LodPipeline`:
  snapshots on the owner thread, conversion and ingest on low-priority
  workers, a maintenance thread) feeds it from the server or from the
  client. The renderer never asks a producer directly: a provider hands it
  the `LodWorld` of the current dimension, whatever its source.

| Situation | Who builds the LODs | Where they are stored |
|---|---|---|
| Single player (and the host of a LAN game) | the integrated server, live chunks and `/farfield import` | `<dimension folder>/farfield/` |
| Server without Farfield | **the client**, from the chunks it receives | `<game dir>/farfield/servers/<server>/<seed hash>/<dimension>/` |
| Server with Farfield | the server, sent over the protocol (ADR-013) | a client cache in the same format |

- **Server mode** (built in E.2): a chunk is snapshotted on the server
  thread 2 s after it loads (once its light is correct) and 5 s after its
  last block change (mixin on `LevelChunk.setBlockState`), at most 16
  chunks and 2 ms per tick and 256 in flight; a changed chunk unloading
  before that is snapshotted at unload. The snapshot copies the section
  palettes and light layers (`PalettedContainer.copy`, `DataLayer.copy`).
  Workers: cores / 4, 1 to 4 threads. `/farfield import [threads]`
  (operators, or the owner of a single-player world) imports the region
  files with a resumable checkpoint, skipping loaded chunks;
  `/farfield import stop|status`. The maintenance thread writes sections
  idle for 3 s, rebuilds dirty mips every second and syncs every 30 s;
  everything is written at server stop.
- **Client mode** (E.6): the same pipeline on the client level, fed by the
  chunks the server sends and by block changes (the same mixin). Coverage
  grows as the player explores: no import is possible without the region
  files. On servers with an anti-x-ray that sends fake ores, data under the
  surface is wrong; the surface is not affected.
- **Identity of a remote world**: server address (as typed, normalized)
  plus the hashed seed the server sends at login and respawn (used for
  biome zoom), plus the dimension key. The seed hash tells apart the
  worlds behind one address (proxies such as Velocity or BungeeCord). A
  command will force or rename the identity when this guesses wrong. A
  LAN game whose port changes gets a new identity each time.
- **Choosing the mode**: in single player the client never ingests (the
  integrated server does, so chunks are not written twice). On a remote
  server, if the server announces Farfield on its network channel, its
  protocol is authoritative and the client does not ingest (filling gaps
  locally can come later as an option); otherwise the client ingests.
- Materials (mesher class, mip shape) come from block states on either
  side (`BlockKeys.resolve`); unknown keys are opaque cubes.
- Later: per-section versions (open in ADR-021) once the protocol mode
  merges server data with a client cache.

## ADR-023 — Screen-space level of detail

**Date**: 2026-10-15 · **Status**: accepted

- A section splits into its finer level when its voxels would exceed a
  target size on screen at its nearest point: `detail = focal length in
  pixels / (32 * voxel pixels)`, with the focal length from the window
  height and the projection. The criterion follows resolution and field of
  view; the fixed ratio before (split within 4 section sizes) gave voxels
  up to about 20 px on a 4K screen and read coarse at middle distance.
- Default 4 px, set in game with `/farfield detail <1..32>` (single
  player for now; a client option comes with the settings screen).
  Measured in the Fabric dev client with Sodium, 4K, middle-distance view
  over forest and lake: 12 px 30 MB of quads, 0.19 ms render thread,
  2.35 ms GPU; 6 px 102 MB, 0.41 ms, 3.06 ms; 4 px 203 MB, 0.70 ms,
  3.85 ms; 2 px 593 MB, 2.92 ms, 4.58 ms. 4 px shows single trees; 2 px
  adds little for three times the memory.
- Neo-Voxy (Voxy) splits at 64 px per 32-voxel node, about 2 px per voxel;
  Farfield takes the same kind of criterion (concept only, ADR-001) with a
  coarser default until GPU culling (ADR-007) lowers the per-section cost.
- The vanilla hand-off discards LOD fragments only where vanilla draws:
  within the render distance horizontally and vertically (Sodium culls
  sections farther than the render distance on either axis).

## ADR-024 — Default level of detail: 8 px per voxel

**Date**: 2026-10-15 · **Status**: accepted

Amends ADR-023. The default target is 8 px per voxel instead of 4. The
user compared both in the Fabric pack with the level colors: 4 px is very
good, 8 px is fine, and 8 px costs about a third of the memory and less
than half the render-thread time (Fabric dev client, 4K, over the lake:
62 MB of quads and 0.29 ms against 203 MB and 0.80 ms). Players choose the
detail in the in-game settings screen once it exists (plan item E.8); the
`/farfield detail <px>` command stays.

## ADR-025 — Textured LOD faces by distance

**Date**: 2026-10-15 · **Status**: accepted

Implements the near half of ADR-010.

- Each block state's faces are baked into 16x16 tiles from the model's
  quads (positions and UVs from the vertex data, layers in drawing order),
  as an untinted tile and a biome-tinted tile, in one sRGB atlas with five
  mip levels built per tile (nearest filtering, no bleeding between tiles)
  and identical tiles stored once. The textured color is `untinted +
  tinted * biome tint`; the far mean color is the mean of the same tiles,
  so the fade between them shows no step.
- Textures repeat once per block at every LOD level and fade into the mean
  color over the last quarter of a distance in blocks, by default 512, set
  with `/farfield textures <0..4096>` (0: off) and later in the settings
  screen (E.8). Distance rather than LOD level: what decides whether a
  texture shows is its size on screen, and beyond about 500 blocks a block
  covers two or three pixels on a 4K screen, so the mips already reduce the
  texture to its mean.
- Measured in the Fabric dev client with Sodium (4K, 1,219 sections):
  2.05 ms GPU without textures, 2.10 at 128 blocks, 2.13 at 512, 2.11 at
  2,048. The distance is a matter of look, not of cost, on this hardware.
- Opaque materials with holes (leaves) have their holes filled with their
  own color at 45 % brightness, as vanilla's fast leaves: textured cubes
  near, darker foliage far. Translucent materials keep their texture's
  alpha.

## ADR-026 — Textures on every LOD by default

**Date**: 2026-10-15 · **Status**: accepted

Amends ADR-025. The default texture distance is "all": every LOD face
shows its texture, whatever its distance (the mips reduce far textures to
their mean anyway). The measured GPU cost of textures was within noise
(2.05 ms without, 2.10 to 2.13 ms with). `/farfield textures all|<blocks>`
(0: off) stays for cases where it hurts, and moves into the settings
screen (E.8).

## ADR-027 — Default level of detail: 6 px per voxel

**Date**: 2026-10-15 · **Status**: accepted

Amends ADR-024. After playing with textures on every LOD, the user found
8 px "a bit short in some cases": the default is 6 px per voxel (about
100 MB of quads on the middle-distance test view, between the 62 MB of
8 px and the 203 MB of 4 px). `/farfield detail <px>` and the settings
screen (E.8) keep the choice open.

## ADR-028 — Fill height of coarse voxels

**Date**: 2026-10-15 · **Status**: accepted

Amends ADR-020 (downsampling rules).

- Coarse voxels (levels 1 and up) store a **fill**: how high their content
  stands in the voxel, in sixteenths (4 bits per voxel, in bricks like the
  light). Per child column, the upper child's height above a full lower
  half, or the lower child's; the highest of the four columns, rounded up.
  Level-0 children take their block's height (snow layer 2/16, slab 8/16,
  cube 16/16); coarser children their fill. The highest column keeps
  trunks, walls and cliff edges.
- Quads carry the fill in eighths (3 bits). Opaque voxels that are not full
  mesh as partial (they hide only the top of the voxel below), and their
  top edges come down to the fill. The sea now lies at its own height on
  every level: the one-block lowering of coarse translucent tops is gone.
- Quad layout: material 16 bits (6,460 block states in a 398-mod pack),
  biome 9 bits (127 biomes in the same pack), sky and block light 4 bits
  each, fill 3 bits. Quads stay 8 bytes.
- Section format version 2 adds the fill map and bricks; version 1 reads as
  full. A world built with older mip rules rebuilds its coarse levels once
  from level 0 when opened (`mips.version`); 27,432 level-1 sections in
  15 s on the test world. Store size unchanged at the MB level
  (L1 152 MB, L2 31 MB on the test world).
- Level 0 keeps no fill: there the block state gives the height
  (`MaterialClassifier.PARTIAL`, drawn at its height by `lod.vert`).

## ADR-029 — Client settings: file, screen and key

**Date**: 2026-10-16 · **Status**: accepted

Implements plan item E.8.

- The LOD drawing settings (LOD drawing on or off, detail in pixels per
  voxel, texture distance, level colors) are saved on the physical client
  in `config/farfield-client.properties`: a commented properties file,
  written through a temporary file, read by `RenderConfig` in `core`
  (missing or invalid keys take their default, out-of-range values are
  clamped). A dedicated server never writes it.
- One settings screen in `common`, built from vanilla options widgets
  (`OptionsSubScreen`), so it looks like the game's own pages on both
  loaders. Values apply at once; the detail slider applies on release, as
  each value re-selects the LOD sections. The file is written when the
  screen closes and after each `/farfield render|detail|textures|debug
  levels` command.
- Openers: the Mods screen's "Config" button on NeoForge
  (`IConfigScreenFactory`), Mod Menu's button on Fabric (optional
  dependency, `modmenu` entrypoint), and a key binding, unbound by default
  (Controls > Key Binds > Farfield), for Fabric installs without Mod Menu.

## ADR-030 — Biome blending of LOD tints

**Date**: 2026-10-16 · **Status**: accepted

Grass, foliage, water and the tints of mods changed color in hard steps at
biome borders, on the 4-voxel biome cells. LODs now follow vanilla's
Biome Blend option, as the user asked: at 0 nothing changes (one tint per
quad, the quad's biome); otherwise each fragment takes the mean tint, in
sRGB as vanilla, over a square of 2r + 1 blocks around it (r the option's
radius in blocks), read live every frame.

- Each section slot holds the surface biome of its 8x8 columns of 4x4
  voxels (`SurfaceBiomes`: the biome of the highest cell with a non-air
  voxel), 128 bytes per slot, uploaded with every mesh. Blending is
  horizontal like vanilla's, and LODs mostly show surfaces: one biome per
  column keeps a cave biome under the surface of the same section from
  bleeding into it.
- The fragment shader weighs the columns the window covers by their
  overlap, across same-level neighbor sections through the slot table of
  ambient occlusion. Unknown columns (neighbor not resident at that level,
  air columns) and the fragment's own column take the quad's biome.
- The window slides continuously instead of block by block, and biomes
  come from the LOD's 4-voxel cells, not from vanilla's per-block fuzzy
  biome lookup: the ramps sit where vanilla's do, without vanilla's
  per-block jitter.
- Measured in the Fabric dev client with Sodium (4K, top-down view over
  the ocean of the test world): 3.40 ms GPU at 0, 3.55 ms at 2 (vanilla's
  default), 4.22 ms at 7.

## ADR-031 — Release versions and channel

**Date**: 2026-10-16 · **Status**: accepted

- Releases are SemVer tags `v<major>.<minor>.<patch>[-<pre-release>]`,
  pre-releases as `alpha.N`, `beta.N` or `rc.N` (first: `v0.1.0-alpha.1`).
  The tag gives the version: Gradle builds with `-Pversion=<tag without v>`,
  so the jar names and the mod metadata carry it; `version=` in
  `gradle.properties` holds the core of the next release and must match the
  tag's core, or the release stops before publishing. Local and CI builds
  keep the plain core version. The `0.1.0-pre-alpha` tag made by hand
  before this ADR stays as it is.
- A pushed tag runs `.github/workflows/release.yml`, which calls the
  reusable `publish-mod.yml` of `JordanOlivet/ci-workflows` (shared with the
  user's other mods): one build, then one Modrinth and CurseForge version
  per loader jar (`Kir-Antipov/mc-publish` v3.3.1, maintained), version
  numbers suffixed `+neoforge` / `+fabric` to stay unique on Modrinth, and
  one GitHub Release with both jars. The version type follows the label:
  alpha, beta (beta, rc), release.
- The changelog is the list of commit subjects since the previous tag,
  without docs, chore, ci and test commits.
- No dry run on Modrinth's staging server: both projects are unlisted, and
  the user can delete test uploads.

## ADR-032 — Client mode, as built

**Date**: 2026-10-16 · **Status**: accepted

Implements the client mode of ADR-022 (plan item E.6).

- `LodClient` runs one `LodPipeline` per connection to a remote server
  (never in single player, nor for the host of a LAN game), fed by the
  loaders' client chunk load and unload events, the block-change mixin and
  the client tick. Stores live in
  `<game dir>/farfield/servers/<address>/<seed hash>/<dimension>/`.
- Light: vanilla applies the light the server sends through the client
  level's light update queue, a few ticks after the chunk, and never marks
  a client chunk's light correct. The pipeline takes a light predicate:
  the server keeps `isLightCorrect`, the client waits for an empty light
  update queue (then the usual 10 s fallback).
- A dimension change closes that level, leaving the server closes the
  pipeline, both in the background: waiting chunks are snapshotted on the
  client thread, the store is written and closed on the maintenance
  thread, and opening the same store again (going back, reconnecting)
  waits for that close. When the game quits, the stores are written before
  it exits (at most 30 s).
- Until the protocol of ADR-013 exists, the client builds LODs on every
  remote server, Farfield or not; a server with Farfield builds its own
  LODs in parallel without sending them.
- The command to force or rename a remote world's identity is not built
  yet.

## ADR-033 — LODs in thick dimension fog

**Date**: 2026-10-16 · **Status**: accepted

Amends ADR-011 (hand-off with vanilla fog).

- In the Nether, vanilla draws a thick fog (from 5 % of the far plane to
  `min(far, 192) / 2`, sphere-shaped). The fog mixin left it alone while
  the LODs kept their own far fog: near terrain sank into the fog color
  and distant LODs stood out sharp and dark behind it, and the columns of
  sections vanilla draws (fogged) cut light bands through the LOD ceiling
  (user's pack pass in the Nether).
- By default, as the user chose, the LODs now take the game's terrain
  fog (start, end and shape, read right after vanilla sets it up) when the
  dimension fog is thick: the Nether keeps its haze, and little of the
  distant terrain shows. The same applies when the camera is in water,
  lava or powder snow.
- A setting, Dimension Fog (Vanilla / Pushed Back, file key
  `extend_dimension_fog`, default Vanilla), pushes thick fog back to the
  LOD horizon instead, like the normal fog of ADR-011.
- Blindness and fog another mod changed are left alone, as before.

## ADR-034 — Fog distances chosen by the player

**Date**: 2026-10-16 · **Status**: accepted

Amends ADR-011 and ADR-033; asked by the user, so each player places the
fog where it looks best: none in the Overworld, a little in the Nether.

- Two settings, as sliders in the settings screen and in the file: Fog
  Distance for normal dimensions (`fog_distance`, 256 to 4,096 blocks by
  128, or off; default 4,096, the look before) and Thick Fog Distance for
  dimensions with thick fog (`thick_fog_distance`, vanilla, 256 to 4,096,
  or off; default vanilla). It replaces ADR-033's Vanilla / Pushed Back
  switch; a file with `extend_dimension_fog=true` reads as 4,096.
  `/farfield fog [thick] off|<blocks>` and `/farfield fog thick vanilla`
  set them in single player.
- The fog is opaque at the chosen distance (never closer than the game's
  far plane) and starts at 60 % of it; normal fog never starts before
  vanilla's own fog start, so near terrain stays as clear as without LODs.
  Off sets the fog beyond anything drawn: the edge of the LODs shows.
- Nothing is selected beyond the fog, which hides it anyway: a closer fog
  lightens the GPU and frees meshes (Fabric dev client, 4K, ocean view:
  512 blocks drew 1,298 sections and kept 58 MB of quads, against 1,981
  and 126 MB at 4,096). With vanilla thick fog nothing is drawn beyond the
  game's terrain. Water and lava fog do not limit the selection: they come
  and go, and would evict every mesh.

## ADR-035 — Naming a remote world

**Date**: 2026-10-17 · **Status**: accepted

Completes ADR-022's "command to force or rename the identity" (plan item
E.6).

- A client command with a root of its own, `/farfieldclient`, so it never
  clashes with a server's `/farfield` (each loader registers it with its
  client command source): `world` shows the server address, seed hash,
  name and store folder; `world name <name>` names the current remote
  world (the rest of the line, sanitized to lower-case letters, digits,
  `.`, `-` and `_`, at most 64); `world reset` goes back to the automatic
  identity.
- A named world's LODs live in `<servers>/named/<name>/` instead of
  `<servers>/<address>/<seed hash>/`; names are kept in
  `<servers>/identities.properties`, keyed `<address>/<seed hash>`
  (`RemoteWorldNames`, core).
- Changing the identity closes the stores first (stop and wait), then: a
  target folder that does not exist receives the current one (the LODs
  follow: rename), an existing one is used as is and the current folder
  stays (force); an emptied address or `named` folder is removed. The
  pipeline starts again on the next tick from the new folder.

## ADR-036 — Shaped blocks drawn as their boxes

**Date**: 2026-10-18 · **Status**: accepted

Amends ADR-020 and ADR-028 for the finest level; plan item E.10. Fences,
walls and panes were invisible in LODs and stairs were full cubes.

- A fifth mesher class, `MaterialClassifier.SHAPED`: a block that is not a
  full cube and either covers its whole footprint without standing on the
  bottom over a lower height (stairs, top slabs; `PARTIAL` keeps bottom
  slabs, snow layers, carpets), or has a collision shape (fences, walls,
  panes, doors, cactus, lily pads, lanterns). Blocks without a collision
  shape (plants, torches, rails, signs) stay out of the LODs as before.
- Its boxes are the block's outline shape (`VoxelShape.toAabbs`) in
  sixteenths, at most 8 (the largest by volume), resolved once per block
  state into the world's `MaterialTable` (`ShapeBoxes`, 30 bits per box).
- On level 0 each box gives one unit quad per face, not merged; the box
  index rides in the quad's fill bits, unused on level 0. A face that
  reaches the voxel's side is lit by the voxel in front and hidden by a
  full opaque neighbor; an inner face is lit by the shaped voxel itself.
  A shaped voxel hides no neighbor face. `lod.vert` reads the box from
  the material entry (stride 19 to 27 ints) and moves the corners.
- Coarser levels treat shaped blocks as opaque, and the mip rules do not
  change: stairs and top slabs weigh as covers, fences, walls and panes as
  sparse blocks (ADR-020). No store rebuild.
- The opaque pass now discards textured texels below half coverage, so
  glass panes and iron bars show their frames as vanilla's cutout;
  untextured (far) faces stay whole.
- Cost: a stair is up to 12 quads instead of a share of merged faces;
  bamboo forests and villages mesh larger level-0 sections.

## ADR-037 — Terrain not generated yet: spike S6 and proposal

**Date**: 2026-10-18 · **Status**: proposed

Plan item E.11, state-of-the-art open question 8 and spike S6. Numbers from
`/farfield spike generation` (`GenerationSpike`) on the NeoForge dev
server, vanilla 1.21.1 Overworld, the user's PC (16 logical threads), two
runs of 256 and 1,024 chunks per step, fresh areas 20,000 to 50,000
chunks from spawn.

- **Generation by the game**, with Farfield's own chunk tickets: full
  chunks at 50 to 75 chunks/s (13 to 20 ms of wall time per chunk, about
  5 cores busy). Stopping at noise or surface is not cheaper through the
  chunk system: 33 to 51 chunks/s on about 1.2 cores (it runs lower
  statuses on few threads). A 4,096-block radius (206,000 chunks) takes
  45 to 70 minutes. Vanilla saves the chunks: this is pregeneration.
- **Noise preview**: the generator's `getBaseHeight` builds a `NoiseChunk`
  per column, 2.3 ms per column and thread: a 1,000-chunk radius at one
  column per chunk takes about 15 minutes on 8 threads. Vanilla's
  preliminary surface level (`initialDensityWithoutJaggedness` scanned
  down by cell height, as `NoiseChunk` does for aquifers) costs 0.25 ms:
  32,000 columns/s on 8 threads, so the 4,096-block LOD range in about
  6.5 s and a 1,000-chunk radius in about 100 s (S6 target: 5 s, out of
  reach). It lies 12.5 blocks below the real ocean floor on average (max
  61): no jaggedness (peaks) and cell resolution. Biome lookup adds
  almost nothing.

Proposal, to be confirmed by the user:

1. Noise preview first: no world change, seconds for the current LOD
   range. One column per chunk, nearest first; surface color from the
   biome, water at sea level; stored apart from real LODs, replaced as
   soon as a real chunk is ingested, and never drawn over real data.
2. Then generation for the near ring: through the chunk system with
   Farfield's tickets at full status, nearest first, throttled (cores and
   TPS budget), chunks saved by vanilla like a pregenerator. LOD-only
   generation without saving (drop the chunks after ingest) is deferred:
   it needs to keep vanilla from saving them, which is risky with modded
   world generation.
3. Before building: the same spike in the user's pack (modded world
   generation costs differ), and a bias correction of the preliminary
   height measured there.

## ADR-038 — Noise preview of terrain not generated yet

**Date**: 2026-10-18 · **Status**: accepted

Decides ADR-037. The user: noise preview first, and the player must be
able to turn it off; a pregenerator comes later, as an option, since
pregenerating is not the mod's goal; the spike in the user's large pack
comes later too.

- **Height**: the noise router's final density (`finalDensity`) scanned
  down from the top by cell height, then bisected to the block. Measured
  on the dev server over 1,024 columns: 1.0 block from the generator's
  ocean floor on average, 98 % within 4 blocks, max 26, 0.73 ms per
  column and thread. The preliminary surface level of ADR-037 lay 13
  blocks low; the density without jaggedness at threshold 0, refined,
  still 7.
- **Data**: one column per chunk, so one level-4 voxel column (16 blocks).
  Solid up to the surface, the top voxel filled to it in sixteenths
  (ADR-028); a surface block guessed from the biome (sand, red sand,
  mycelium, snow, stone, end stone, else grass block; sand or gravel under
  water), stone below; water up to the sea level over lower ground; the
  biome per cell for the tints. Stored in the dimension's LOD store as
  sections of their own level (`LodWorld.PREVIEW_LEVEL`, level-4
  coordinates), so they share its block state and biome ids, and never
  enter the mip levels.
- **Builder**: the integrated server only (single player, LAN host): no
  protocol sends LODs to clients yet (ADR-013). Dimensions with a noise
  generator and no ceiling. Every 2 s, the section columns (512 x 512
  blocks) within the LOD range of a player, nearest first, on two
  low-priority threads; a column already stored is skipped.
- **Drawing**: the client draws stored preview sections within the
  selection distance at level 4, beside the octree selection, and masks
  every chunk column where the real level-4 data holds a voxel: a chunk
  once ingested replaces its preview at once (the preview section is
  meshed again when the real one is written). Preview never covers real
  data; the vanilla hand-off applies as to all LODs.
- **Setting**: `noise_preview` in `farfield-client.properties` (default
  on), a toggle in the settings screen and `/farfield preview on|off`. Off
  stops building and drawing; the stored preview stays.
- Not in the preview: trees, structures, caves, overhangs, surface rules
  (the surface block is a guess). A seam of a few blocks may show where it
  meets real terrain. Not on servers (protocol), nor in the Nether.

## ADR-039 — Noise preview as height tiles, drawn at every level

**Date**: 2026-10-18 · **Status**: accepted

Amends ADR-038 after the user's pass in the Fabric pack: the preview
loaded and came back after a reconnect, but read as stacked 16-block
boxes, with ugly transitions to the real LODs. The user asked for a finer
silhouette and smoother transitions first (step 1), approximate trees
later (step 2).

- **Data**: tiles of 512 x 512 blocks (`PreviewTile`) in
  `<dimension store>/preview/t.<x>.<z>.ffp`, zstd: the surface every 4
  blocks (129 x 129 samples, the edges shared with the next tiles), the
  top block and the filler under it per 4-block cell, the biome per
  chunk, the ground block and the sea. The level-4 sections of ADR-038 are
  gone (their `L8` folder is deleted at open).
- **Heights**: the final density as in ADR-038, each sample's search
  starting from its neighbor's height (up or down by cell height, then
  bisected); a result with ground right above it (cave, overhang) is
  searched again from the top. Vanilla interpolates its density over
  4-block cells, so heights are interpolated bilinearly in between.
- **Surface blocks**: from the biome as before, plus bare stone where two
  samples 4 blocks apart differ by 8 blocks or more, terracotta in
  badlands, sandstone under desert sand, dirt under grass, snow over snow
  in mountains.
- **Sections**: built by the client from the tiles at any level, on
  demand (`PreviewVoxels`): a voxel column stands at the highest
  interpolated block of its footprint (finer than 4 blocks) or the highest
  sample in it (from 4 blocks); only a skin is built, one voxel under the
  lowest neighbor. The renderer runs a second octree selection over the
  tiles (`PreviewLayer`), so the preview is as fine as real terrain near
  the camera and meets it at the same level.
- **Mask**: per tile, the chunks whose real level-4 column holds a voxel;
  a tile's sections enter the selection once its mask is read, and real
  level-4 writes in it rebuild the mask and remesh its preview sections.

## ADR-040 — Trees in the noise preview

**Date**: 2026-10-18 · **Status**: accepted

Step 2 of the preview (ADR-039). The user: approximate trees and other
features, not the real ones but "des trucs random aux endroits où il y en
aura".

- **What grows**: each biome's vegetal decoration features, followed
  through random selectors (weighted, simple, boolean) down to tree
  features: trunk and leaves blocks, average trunk height, crown radius and
  height from the trunk and foliage placers (8 samples), cone crowns for
  spruce and pine placers. Read once per biome (`PreviewTrees`), logged.
- **How many**: the average count per chunk from the placement modifiers,
  read through their codec form (count with its int provider, rarity,
  noise threshold and noise based counts), so modded biomes built from the
  vanilla modifiers work. At most 48 per chunk.
- **Where**: at random cells of the chunk, seeded by the world seed and
  the chunk, on grass or snow above the sea, at the interpolated surface.
  Stored in the tile (format 2: tree kinds, then per chunk the trees);
  tiles of format 1 fail to decode, are deleted at open and built again.
- **Drawing** (`PreviewVoxels`): trunk and crown block by block on level
  0; on coarser levels a voxel takes the tree's material when trees fill a
  quarter of it (two full children of eight in the real mip rule), so
  forests stay as canopy far away and lone trees fade. Tree tops raise the
  tile summary of their chunk and its neighbors. Trees of real chunks, and
  crown blocks over real chunks, are left out.
- Not yet: huge mushrooms, cactus, bamboo and other non-tree features,
  structures (villages); the exact tree shapes (mega trunks, acacia).

## ADR-041 — Plants, huge mushrooms and villages in the noise preview

**Date**: 2026-10-18 · **Status**: accepted

Extends ADR-040. The user: "Rajoute d'abord champignons géants, cactus,
bambou et structures comme les villages".

- **Plants**: `PreviewTrees` also follows huge mushroom features (stem and
  cap; red caps as domes over a 5-block stem, brown ones as one wide layer
  of radius + 1), bamboo (12-block columns), block columns (cactus, as the
  sum of their layers' mean heights), single blocks (pumpkins, melons) and
  random patches (tries x 0.15). Blocks without a collision shape (grass,
  flowers, sugar cane, berry bushes) are left out, as the LODs leave them
  out. Each kind needs its ground: grass or snow (trees, bamboo), grass or
  mycelium (huge mushrooms), sand (cactus).
- **Tree kinds** carry a shape (blob, cone, flat, column) instead of the
  cone flag; tile format 3, older tiles are built again.
- **Villages**: `PreviewVillages` takes the world's structure sets that
  hold structures of the `#minecraft:village` tag with a random spread
  placement (vanilla's, and modded sets made the same way), asks the
  placement for each region's candidate chunk with the game's own
  frequency and exclusion rules (`isStructureChunk`), and keeps it when a
  village of the set accepts the biome at its center. That is where the
  game will try a village; the jigsaw may still fail there.
- **Houses**: not the game's pieces. Ten to seventeen boxes around the
  center (within 56 blocks, eight tries per house so a village by a lake
  spreads along the shore), seeded by the world and the center so every
  tile lays out the same ones, apart from each other, on land (not in
  water, not on slopes over 6 blocks): walls 4 to 5 blocks over the
  center's ground, a floor one block under the lowest corner, one roof row.
  Materials by style from the structure's name: plains (oak walls, spruce
  roof), desert (smooth and cut sandstone), savanna (acacia), taiga
  (spruce, dark oak roof), snowy (spruce, snow roof). Stored in the tile
  whose area holds the house's corner; no trees grow within the village
  radius.
- Not yet: other structures (outposts, temples, ruins), paths and farms,
  the exact village layout.

## ADR-042 — Machine-independent dev setup

**Date**: 2026-10-19 · **Status**: accepted

The user works from a second PC and wants the setup to hold on any dev
machine: "il faut que ça soit assez générique pour que cela s'applique sur
n'importe quel pc de dev". Paths of one machine were written in tracked
files, the dev run dirs were hand-made, and each server had a random seed.

- **`local.properties`** at the repository root, gitignored, from the
  tracked `local.properties.example`: the machine's paths as keys
  (`farfield.corpus.dir`, `farfield.testJars.dir`, `farfield.gameLogs.dir`).
  `settings.gradle` makes every key a project property of every project;
  `-P` wins. Tracked files cite the key, never a path outside the
  repository. Progress logs and skill evidence keep the paths they recorded
  (history is not rewritten).
- **Run dirs from `dev/`**: `prepareRuns` (each loader, before `runClient`
  and `runServer`) copies the files of `dev/client` and `dev/server` missing
  from the run dirs and never overwrites one. The templates hold
  `options.txt`, `server.properties`, `eula.txt`, `ops.json` (offline `Dev`
  operator) and one test world as a bare `level.dat`: seed
  `-6818606149209278498`, spawn 48, 75, 32, noon without daylight cycle,
  weather or mob spawning, spectator for new players. Chunks generate on
  first visit, so every machine has the same terrain and coordinates are
  shared (`docs/test-worlds.md`).
- **`runVanillaServer`** (root project): downloads the vanilla server jar of
  `minecraft_version` from Mojang's piston-meta manifest (SHA-1 checked)
  into `runs/vanilla-server`, copies `dev/server`, runs it on JDK 21 with
  stdin, for client mode checks.
- **`copyTestJars`**: builds both loader jars and leaves them alone in
  `farfield.testJars.dir`, replacing the older Farfield jars there.
- **Project skills** in `.claude/skills/` are tracked; autoharness usage
  counters (`.ledger.jsonl`, `.sidecar.json`) and the rest of `.claude/`
  stay local. User-level Claude settings, memory and tools stay per machine.
- Not covered: other operating systems (the scripted checks rely on
  PowerShell and Win32), the reference corpus itself (private worlds, 3.5
  GB; `docs/corpus.md` says what kinds of worlds to use).

## ADR-043 — Depth pre-pass for opaque LOD faces

**Date**: 2026-10-20 · **Status**: accepted

Measured on the test world (Fabric dev client, RTX 3070 Laptop, 2582x1550,
793 sections): the LOD GPU time was mostly per pixel. Sending 43 % fewer
quads (E.12) saved 3 %, textures off 8 %, 2.4 times less geometry 30 %.
`lod.frag` discards fragments (vanilla hand-off, cutout holes) in a pass
that writes depth, which keeps the GPU from testing depth before the
shader: every face behind another one paid the whole shader (ambient
occlusion, biome blending, textures).

- **Opaque faces draw twice**: a depth-only pre-pass (`lod.frag` built with
  `DEPTH_ONLY`: only the hand-off and cutout discards, color writes off),
  then the shaded pass (`EARLY_Z`: `layout(early_fragment_tests)`), with
  `GL_EQUAL` and no depth writes, without the two discards: the pre-pass
  depth already holds those holes. `lod.vert` declares `invariant
  gl_Position` so the two programs compute the same depth.
- **Translucent faces** use the `EARLY_Z` program too, with their discards:
  they write no depth, so early tests change nothing but skip the water
  behind terrain.
- `GlProgram` builds variants from one source with `#define` lines; each
  variant has its own uniform locations (`LodRenderer.Shader`).
- The stat line splits the GPU time into pre-pass, opaque and translucent.
  `/farfield debug prepass on|off` switches the pre-pass for comparisons,
  on at every start, not saved, not in the settings screen.
- Measured, same view and run: 3,421 us per frame without, 2,554 us with
  (pre-pass 796, opaque 1,553, translucent 204), -25 %; captures with and
  without identical over the LOD part (4 pixels of 4 million off by more
  than 2 levels). Remaining costs to look at next: the pre-pass itself
  (vertex and raster work, about 800 us) and the shaded opaque pass.

## ADR-044 — Depth pre-pass without discard where nothing can be cut

**Date**: 2026-10-20 · **Status**: accepted (amends ADR-043)

The pre-pass of ADR-043 cost about 800 us. Measured in one dev client run
by switching variants: vertex work alone (rasterizer discard) 345 us, the
pre-pass without any discard 456 to 474 us, without the cutout test 560
us. A `discard` anywhere in the depth shader costs about 320 us even when
it rarely runs: the GPU then tests and writes depth after the shader. A
lighter vertex shader (no color, light or occlusion outputs) changed
nothing: the driver already dropped the unused outputs.

- **Two pre-pass lists**: sections that cannot discard (outside the grid of
  sections the game may draw, and no opaque face with holes) draw first
  with a depth shader without any discard (`DEPTH_ONLY` + `SOLID`, early
  tests); the others then draw with the discarding one, mostly behind
  depth already written. The shaded opaque pass draws both lists in one
  call, as before.
- **Faces with holes**: `MaterialColors.CUTOUT`, the top bit of a face's
  tinted color word, set when its baked texture has a texel under half
  coverage (the opaque pass cuts out below 0.5). Opaque materials have
  their holes filled first (leaves), so few faces carry it (panes, bars).
  The discarding shaders read the texture only for those faces. Per
  material, `MaterialColors.cutout` gives the flag to the mesher threads,
  true while the material's look is not built; a section meshed then is
  meshed again once the table is complete.
- **Hand-off test only near the game's terrain**: `lod.vert` flags a
  section that overlaps the compiled-sections grid (`v_handoff`); the
  fragment shader skips the grid lookup elsewhere.
- The stat line gives the drawn sections that may discard.
- Measured, same view and run (793 sections, 171 may discard): 3,630 us
  per frame without pre-pass, 2,497 us with (pre-pass 521, opaque 1,768,
  translucent 208), -31 % (ADR-043's version: -25 %); captures with and
  without identical over the LOD part. Absolute times move between runs
  on this laptop (frame rate capped near 118 fps, GPU clocks follow the
  load): compare within one run.

## ADR-045 — Frozen seas in the noise preview

**Date**: 2026-10-20 · **Status**: accepted (extends ADR-039)

The user saw, at the border between real LODs and the noise preview, open
preview water beside real ice: "le seedgen devrait mettre de la glace à la
place de la première couche d'eau dans les biomes gelés". The preview had
one water material up to the sea level and nothing froze.

- **Per cell of 4 blocks**, a frozen bit (tile format 4; older tiles are
  built again): the cell is under the sea and vanilla's freeze_top_layer
  rule holds there, `!biome.warmEnoughToRain(pos)` at the sea's top block,
  with the cell's own biome at that height. A first version took the
  chunk's biome (sampled at the sea floor) and left whole chunks of open
  water in a frozen sea. The frozen-ocean temperature noise leaves open
  water as vanilla does.
- **Voxels**: the voxel holding the sea's top block is the tile's ice
  (`Blocks.ICE`, water seas only), on every level, at the sea's fill.
- Cost: tiles took 2,462 ms each instead of 2,220 in the test world
  (one more biome sample per sea cell).
- Not covered: icebergs and other frozen-ocean features; snow on ice
  (vanilla puts none).

## ADR-046 — GPU gains of E.12 and E.13 measured without a frame cap

**Date**: 2026-10-20 · **Status**: accepted (completes ADR-043 and ADR-044)

The measurements of ADR-043 and ADR-044 ran at vanilla's default 120 fps
cap, where the laptop GPU lowered its clocks. Measured again uncapped
(`maxFps:260`, vsync off), Fabric dev client, RTX 3070 Laptop,
2582x1550, `farfield-test` at `/tp @s 48 180 32 45 25`, 1,417,837 quads
in the drawn sections. One run; a temporary switch turned the face
directions off (every direction drawn); each value is the second stat
line after a switch, two rounds:

| Pre-pass | Face directions | GPU per frame | Frames in 30 s |
|---|---|---|---|
| Off | Off (before E.12) | 4,930 to 4,977 us | 5,506 to 5,559 |
| Off | On | 4,666 to 4,732 us | 5,767 to 5,851 |
| On | Off | 3,374 to 3,384 us | 7,790 to 7,818 |
| On | On | 2,875 to 2,889 us | 8,955 to 8,989 |

Both together: GPU time -42 %, frame rate +62 % (about 184 to 299 fps,
vanilla terrain included). Face directions alone: -5 %, or -15 % with
the pre-pass, whose vertex work they halve (pre-pass 935 to 720 us).
Render thread: 413 to 462 us per frame in every case.

## ADR-047 — GPU occlusion culling tried, not kept; sections the game draws are skipped

**Date**: 2026-10-20 · **Status**: accepted (amends ADR-007's "GPU culling")

The user asked for GPU culling of hidden sections. Built and measured on
branch `experiment/occlusion-culling` (commit `7fa2d7b`): two phases (the
depth pre-pass of the sections visible last frame, a max-depth pyramid of
it by compute shader, every draw command tested against it and compacted,
the other visible sections drawn with `glMultiDrawArraysIndirectCount`),
tight per-section quad bounds (a level-3 section is 256 blocks tall and its
whole box always reached the sky over a ridge), and the LOD sections the
game draws entirely as near occluders (finest level, no see-through faces).
Images unchanged, no popping by construction.

Measured in the Fabric dev client, uncapped: 2 to 6 % of the draws culled
in the test world, 3 to 7 % in an amplified world, GPU time unchanged or
worse, render thread +60 to +100 us. The terrain that hides the horizon is
the game's own near terrain, drawn after the LODs and outside their depth;
the few LOD sections fully under it make poor occluders (most hold leaves).

- **Not kept**: occlusion culling, the depth pyramid, the tight bounds.
  Worth another look only if the LODs ever draw after the game's terrain
  (its depth available) or for a far tier where LOD terrain hides LOD.
- **Kept**: a LOD section whose every chunk section the game draws (the
  rule of `vanillaDraws` in `lod.frag`, run on the CPU over the same
  compiled-sections grid; levels 0 and 1; one block of margin on Sodium's
  float distance) is not drawn at all, since every fragment would be
  discarded. Measured in the amplified world, three views: GPU -4 to -6 %
  (2,833 to 2,722, 2,690 to 2,526, 3,602 to 3,428 us), 35 to 44 sections
  skipped, images unchanged over the LODs. The stat line gives the
  sections left to the game.

## ADR-048 — Indexed quads, a section cache, thread settings, coarser far preview

**Date**: 2026-10-20 · **Status**: accepted

After the occlusion culling trial (ADR-047) the user asked for other gains,
in the order proposed: rendering, LOD building, the noise preview, then a
measure of the shaded pass. All measured in the Fabric dev client,
frame rate uncapped, RTX 3070 Laptop, 2582x1550, `farfield-test`.

- **4 vertices per quad**: indexed indirect draws
  (`glMultiDrawElementsIndirect`, 5-int commands) over one shared index
  buffer of 131,072 quads (indices `4q, 4q+1, 4q+3, 4q, 4q+3, 4q+2`); the
  base vertex is the group's start times 4, `lod.vert` reads the quad at
  `gl_VertexID / 4` and the corner at `gl_VertexID % 4`. A longer run takes
  several commands. Same view, same sections: GPU 2,874-2,896 to
  2,310-2,336 us per frame (-19 %), about 300 to 360 fps, same image.
- **Decoded section cache** for the mesher threads (`SectionCache`, 1,024
  sections, least recently used out): a mesh reads its section and six
  neighbors. The store's write listener invalidates an entry and stamps
  the key; a read that started before a write is not kept. Reading fell
  from 62 to 14 us of a 1.4 ms job: a small gain, larger when reads are
  slow (934 us per job at a cold start). A "LOD meshing" stat line gives
  jobs, threads, time per job, read time and cache hits.
- **Thread settings**: `mesh_threads` and `preview_threads`, Auto by
  default (one per four logical processors, 1 to 4: 2 on 8, 4 on 16) or 1
  to 8; two sliders with Auto first; both pools resize live.
- **Far preview tiles computed coarser**: heights every 4 blocks up to
  1,024 blocks from a player, 8 up to 2,048, 16 beyond, the samples between
  filled bilinearly; a tile is built again finer when a player comes
  closer (tile format 5 stores the grid, in the summary too). Neighbor
  border layers of preview sections compute only their three rows of
  columns and leave trees out. The 233 tiles within 4,096 blocks: about
  2 minutes with 4 threads, against about 6 with 2 threads and the full
  grid; no seam seen.
- **Shaded pass, measured** (temporary switches, removed): of 2,330 us,
  ambient occlusion costs 228, biome blending 65, textures 73; with all
  three off the opaque pass still takes 1,322 us. The rest is geometry
  paid in both the pre-pass and the shaded pass, so the next GPU lever is
  fewer quads, not the shader.

Open: preview section meshing still costs 2.5 to 3.7 ms per job without
any store read (whole-section builds, tree stamping); a vanilla section
waiting for its neighbors (`hasAllNeighbors`) is compiled but not drawn
and the LODs give way there (one transient hole seen at the vanilla edge).

## ADR-049 — Snow on preview tree tops; vanilla spruce and pine crowns

**Date**: 2026-10-21 · **Status**: accepted (extends ADR-040, ADR-045)

The user saw no snow on the noise preview's trees in snowy biomes, the
same gap the ice was (ADR-045).

- **Which trees**: vanilla's freeze_top_layer lays a snow layer on the
  highest block of each column, leaves included. A tree kind carries a
  snow material (`Blocks.SNOW`, one layer; -1 for none) when the block
  above its crown is cold enough to snow (`coldEnoughToSnow`, the chunk's
  biome, as the snowy ground). Columns (cactus, bamboo) take none. Tile
  format 6; older tiles are built again.
- **Drawing** (`PreviewVoxels`): on the finest level a snow layer over
  each crown block that no row above covers, laid after every tree so it
  never takes the place of another tree's leaves; on coarser levels a tree
  voxel holding such a block shows the snow, as the real mip rule's view
  from above. Counted from areas on coarse levels like the leaves
  (ADR-048), checked against block by block in a unit test. Snow raises
  the tile summary by one block.
- **Crowns as vanilla's**, found by comparing preview and real snowy
  taiga side by side (snow made the gaps plain): spruces take tiers
  (`TIERED`: radius 0, 1, 0, 1, 2, 1, 2, 3, ... from the top, vanilla's
  spruce foliage); pines stay cones but no wider than their rows allow
  (vanilla's pine widens one block per row; the sampled radius gave 4,
  a 9-block wedding cake of snow); cone and tier rows leave out their
  corners from radius 1, as vanilla's spruce and pine do (a plus on top).
- **Placer types by class** (`instanceof` on the vanilla spruce, pine and
  mega pine placers), modded placers by class name: the name test alone
  saw intermediary names on Fabric outside the dev client, so its
  spruces and pines drew as blobs there.
- Cost, `PreviewBenchmark` whole section, 10 spruces per chunk: level 2
  232 to 266 us with snow, level 4 630 to 730 us (+15 %); level 0 the same.

Not covered: snow on the noise preview's village roofs (already snow
blocks for snowy villages), icebergs.

## ADR-050 — Partial blocks keep whole faces on coarse levels; preview snow by vote

**Date**: 2026-10-21 · **Status**: accepted (amends ADR-049)

The user, in the Fabric dev client right after ADR-049, through a
spyglass: "comme si les feuilles étaient transparentes". Far snowy preview
forests (level 1) showed holes down to the ice and sky.

- **Cause**: coarse levels draw a partial block (snow layer, slab) as a
  full cube, but its face textures were baked from its model: a snow
  layer's sides cover 2 of 16 rows, the rest flagged as cutout holes. The
  cube's sides were cut away, and as an opaque voxel it hid its
  neighbors' faces. Real coarse voxels that take a snow layer (snowy
  trees, snow on steps) had the same holes.
- **Fix** (`MaterialColors`): a partial block's faces get the rest of
  their tile filled with their own mean color, not darkened (opaque
  materials keep the 45 % fill of ADR-025's leaves). The finest level
  draws only the shape's part, whose texels did not change.
- **Preview snow on coarse levels by vote**: a tree voxel shows the snow
  when the snow layers lying in it (at their own height, one block above
  the open leaves) cover half its columns or more, as the real mip rule's
  most frequent top of four columns; ADR-049's "any open block" turned
  far forests into white cubes once the holes were gone. Far forests now
  show green and white like the real ones beside them.

## ADR-051 — Preview sections mesh by their draw level

**Date**: 2026-10-21 · **Status**: accepted (completes ADR-050)

After ADR-050 the user still saw, through a spyglass, preview spruces
and pines as hollow rings with floating snow plates. Reproduced up close
in the Fabric dev client at render distance 2 (`/tp 2960 84 -490 -142
11.6`, a preview pine at 3018, 64, -566): every leaf in a horizontal
layer that also held snow layers was missing.

- **Cause**: `LodRenderer.mesh` chose the classifier from
  `LodKey.level(key)`, which for a preview key carries
  `PreviewLayer.KEY_LEVEL_OFFSET`. Level-0 preview sections were meshed
  with the coarse classifier, where partial and shaped blocks count as
  opaque cubes: a snow layer hid the side faces of the leaves beside it,
  while the shader drew it 2/16 high. The preview had no partial block
  before ADR-049, so the bug stayed hidden.
- **Fix**: the draw level (`drawLevel(key)`) picks the classifier, as
  everywhere else that reads a level from a key that may be a preview one.
- Checked: the stored tiles and their level-0 meshes were complete (an
  offline scan of 81 sections: every face of an opaque voxel next to air
  emitted), which pointed at the renderer; after the fix the same pine
  is whole, and the view of the user's screenshots shows no ring.

## ADR-052 — Vanilla hand-off from its visible sections

**Date**: 2026-10-21 · **Status**: accepted (amends the vanilla side of ADR-011's hand-off)

The user, Fabric dev client without Sodium: the vanilla-edge flicker was
back, a chunk gone for one or two frames while moving ("j'ai l'impression
qu'on y retombe toujours dessus").

- **Cause**: LODs gave way to every section compiled for two passes. Vanilla
  draws only the compiled sections of `LevelRenderer.visibleSections`, its
  occlusion graph (rebuilt in the background after the camera moves 8
  blocks) cut by the frustum. A temporary counter in the dev client: 15 to
  31 non-empty compiled sections in view missing from that list in almost
  every frame of a flight, so neither side drew them for a frame or two.
- **Fix** (vanilla only): an accessor on `visibleSections`; the
  compiled-sections grid is rebuilt each frame from that list. Sodium keeps
  the compiled rule of 2026-10-16 (its own lists, not read here).
- Checked by the user: "Le flicker a disparu". Left: thin lines at the
  vanilla edge over sea ice that appear late (2026-10-21 progress log).

## ADR-053 — Sky light fades through preview seas

**Date**: 2026-10-21 · **Status**: accepted (extends ADR-039)

The user: LOD sea floors lit as if no water were above. The real LODs
carry vanilla's light (a scan of the stored sections: 14 under the
surface, one less per block, 0 from 15 blocks down); the noise preview set
none, so its floors kept full sky light.

- `PreviewVoxels` gives each water voxel the sky light of its highest
  block, `15 - (sea - y)`, full when the voxel also holds the air above the
  sea; the floor's top face takes the light of the water in front of it.
- Checked in the Fabric dev client at the user's view (2394, 126, -162):
  the preview patch that stood out pale among the real frozen ocean is as
  dark as the real floor around it. Unit test `skyLightFadesThroughTheSea`.

## ADR-054 — Frozen ocean icebergs in the noise preview

**Date**: 2026-10-21 · **Status**: accepted (extends ADR-039, ADR-045)

The user: the preview grows no icebergs, a sharp cut beside the real ones.

- **Source**: the tall jagged icebergs of frozen oceans are not a feature
  but vanilla's surface rule `SurfaceSystem.frozenOceanExtension`, column by
  column from three noises (`iceberg_pillar`, `iceberg_pillar_roof`,
  `iceberg_surface`); the preview reads the same noises from the world's
  `RandomState` and computes the same top (without the rule's random holes,
  less 2 where the biome melts them slightly).
- **Tiles**: each computed height sample under the sea of a frozen ocean
  (its biome at the sea's top) rises to its iceberg's top; cells touching a
  raised sample take packed ice, with snow on top from sea + 22 (vanilla:
  a few snow blocks from 18 to 27, random). The tile stores the iceberg
  material (format 7); `PreviewVoxels` draws such cells in it down to their
  foot instead of the tile's stone under the filler. Far tiles (8 or 16
  blocks between samples) raise only their computed samples.
- Not covered: the smaller round and prism icebergs of the `iceberg`
  features (one in 16 chunks), the underwater part of icebergs (the
  preview column is ice from its top down to the floor beside it).
- Checked in the Fabric dev client at the user's view (2394, 126, -162,
  facing south): the icebergs go on past the real terrain with their spires
  and snow caps; `/farfield preview off` leaves only the real ones. Tiles
  built in 264 ms each (4,096-block radius). Unit test
  `icebergsAreIceToTheirFoot`.

## ADR-055 — Translucent layers as vanilla, sorted far to near

**Date**: 2026-10-24 · **Status**: accepted (amends the translucent rule of ADR-008's mesher)

The user (Fabric without Sodium): a band one block wide, lighter than the
ice around it, stays along one side of a chunk that just turned vanilla,
and goes away further on. With `/farfield debug levels` the band is not
red: vanilla geometry, with the LOD terrain showing through it.

- **Cause**: vanilla draws two translucent layers over a frozen sea seen
  from above, the ice's top and the water's top under it (8/9 high), and
  more toward the ice's bottom from below. The LOD mesher culled every face
  between two translucent voxels, so LOD ice was one layer, lighter than
  vanilla's. At the vanilla edge, a ray entering the last vanilla column's
  ice crosses into the LOD chunk before it reaches the water: it misses
  vanilla's water top and finds no LOD one, hence the lighter band on the
  far side of the edge. It moves with the edge, which is why it "turns
  vanilla" further on (F3+A rebuilt the edge and moved it too).
- **Mesher**: a translucent voxel hides only translucent neighbors of its
  own kind, fluid or not (`MaterialClassifier.isFluid`, set for
  `LiquidBlock` and the preview's fluid mask): water against water and ice
  against ice stay culled, ice against water shows both faces. Neighbor
  sections' solid layers still hide both kinds. Two different non-fluid
  materials (ice against glass) still show no face. The extra planes are
  built only in sections holding both kinds.
- **Draw order**: with two layers, the translucent sections are drawn far
  to near by their center's distance, as vanilla's. In selection order, a
  ray through one section's ice could reach a neighbor's water drawn
  later, blended over the ice: dark one-block lines along section borders.
- Checked in the Fabric dev client at -193.6, 120, -13.5 facing south
  (pitch 37), before and after: the brightness step across the vanilla
  edge falls from about 15 levels (with a band 13 above vanilla) to about
  7 with no band, and no line along section borders; with Sodium, no band
  and no mixin error. Unit test `iceOverWaterShowsTheIceBottomAndTheWaterTop`,
  the brute-force check covers both kinds.
- Not done: the LOD ice stays slightly lighter than vanilla's (about 5
  levels on that view); quads inside one section are not sorted.

## ADR-056 — LOD meshes and preview tiles nearest and in front first

**Date**: 2026-10-24 · **Status**: accepted (amends the request order of the LOD renderer and of ADR-038's preview)

The user felt LOD building and the noise preview had become slower. The
logs said otherwise: in the user's pack, the preview built the 4,096-block
range in about 2 min on 2026-10-24 against about 5 min on 2026-10-18, and
the mesher sat mostly idle (`0 meshing`). The user's reading: the work is
spread evenly around the player, so what is in view and near arrives no
sooner than what is behind.

- **Client**: `LodSelector` walks the grid from one corner and the
  renderer took the first 64 sections it wanted, often far and behind
  the camera. The wanted sections (and the stale ones) are now ordered by
  `WantOrder.score`: distance to the nearest point of the section, counted
  up to 4 times farther behind the camera (out of the frustum on the
  client), then requested in that order. The selection also runs again
  when the view turns by about 25 degrees.
- **Server**: the preview tiles are ordered by the same score, with the
  cosine between the player's horizontal view and the tile's direction,
  and scheduled every 10 ticks instead of 40: with 8 tiles in flight and
  tiles of about 0.5 s on 4 threads, the threads sat idle between updates.
- **Fill lines**: `LOD view fill after <joining|a teleport>` (sections
  missing in view at 0 to 60 s) and `Noise preview fill after <joining|a
  jump>` (tiles within 1,024 blocks, in front within 60 degrees, all).
- Measured in the Fabric dev client, the test world restored from one copy
  before each run, the player teleported by the server to 12000, 160, 8000
  (never generated, 236 preview tiles, render distance 4, facing south):

  | Run | Tiles within 1,024 | In front | All |
  |---|---|---|---|
  | Before (nearest only, every 2 s) | 16.0 s | 68.0 s | 68.0 s |
  | After, 64 in flight | 20.0 s | 26.5 s | 34.0 s |

  The tiles in front are done 2.5 times sooner and all of them in half the
  time; the near tiles behind come 4 s later, as intended. The client's
  sections missing in view after the teleport stay at 0 to 2 in every run:
  the preview is what the view waits for, not the mesher.
- **Mesh jobs in flight**: 32, 64, 96 and 128 gave the same times (26.5,
  26.5, 25.5 and 26.5 s in front; 34 to 33 s for all). It stays at 64.
- Not measured: the order's effect when joining a world with stored LODs
  (the first 5 to 10 s are dominated by cold jobs of 10 to 24 ms); NeoForge;
  the user's pack.

## ADR-057 — Per-column caches in the preview's density

**Date**: 2026-10-24 · **Status**: accepted (amends the surface search of ADR-038)

After ADR-056 a teleport waits for the preview tiles. Per-stage timers in
the minute line (`heights`, `cells`, `biomes`, `villages`, `trees`,
`write`) and a JFR recording around a teleport (Fabric dev client, 12000,
160, 8000, 236 tiles over frozen sea) showed where a tile goes:

- heights 499 of 569 ms per tile; 82 % of the preview threads' samples in
  `PerlinNoise.getValue`, 77 % under the terrain splines, 45 % in the
  shift noises, 7.6 % in the 3D `BlendedNoise`.
- The surface search reads `finalDensity` with a `SinglePointContext` about
  eight times per column. That context ignores vanilla's cache markers, so
  every read recomputed continentalness, erosion, ridges, their shift
  noises and the splines over them, all `flat_cache` or `cache_2d`: 2D
  functions that `NoiseChunk` computes once per column.

**Decision**: `ColumnDensity` maps the router's density once per preview
thread, replacing `flat_cache` and `cache_2d` markers by a cache of the
last column and `cache_once` ones by a cache of the last point, as
`NoiseChunk` does (samples are 4-block aligned, the quart corners vanilla's
flat cache reads). The 3D noise is still read at every point.

- Same run, same world copy: heights 499 to 191 ms, a tile 569 to 259 ms;
  after the teleport, tiles within 1,024 blocks 21.5 to 9.7 s, in front
  28.0 to 14.7 s, all 35.5 to 20.7 s. The 558 tile files of both runs are
  byte-identical.
- Left: the biome lookups (31 % of the samples with the cache), mostly the
  per-cell frozen-sea check over cold seas, and the 3D noise (25 %).

## ADR-058 — Shared climate caches and one sea biome per quart in the preview

**Date**: 2026-10-24 · **Status**: accepted (extends ADR-057)

With ADR-057 the biome lookups were 31 % of the preview threads' samples,
most of them two lookups of the same quart: the iceberg check per sample
and the frozen-sea check per cell both ask the biome at the sea's top, and
a sample and the cell it starts share their quart.

- A tile keeps the sea-level biome of each quart it looked up; the iceberg
  and frozen checks share it.
- The climate sampler's six functions are mapped once per preview thread
  by `ColumnDensity`, with one cache per distinct marked function (equal
  records share it, as in `NoiseChunk.wrap`): the shift noises under
  temperature, humidity, continentalness, erosion and weirdness, and the
  splines under depth, are computed once per lookup instead of once per
  function. `finalDensity` gets the same sharing.
- Same run as ADR-057's: a tile 259 to 202 ms (heights 191 to 140, which
  hold the iceberg lookups; cells 53 to 45); after the teleport, tiles
  within 1,024 blocks 9.7 to 7.8 s, in front 14.7 to 12.8 s, all 20.7 to
  18.8 s.
- Not byte-identical this time: 2 of 558 tiles differ by one frozen-sea
  cell each, all else equal (heights, materials, biomes, trees, decoded
  and compared). Vanilla's `Climate.RTree.search` starts from the thread's
  last result and keeps it on an exact distance tie (`i > k`), so the
  order of lookups breaks ties; changing that order moved two ties. The
  same holds in vanilla's own generation.

## ADR-059 — Plants as crossed quads on the finest level

**Date**: 2026-10-25 · **Status**: accepted (amends ADR-041's "plants without a collision stay out")

The user: plains in the far view look "affreusement vides", next to
vanilla's grass. Every LOD left blocks without a collision out (grass,
flowers, ferns, saplings, crops), real terrain and preview alike. The
user chose crossed quads on the finest level and a ground tint farther
(this ADR is the first part; the tint and the preview's plants follow).

- **Class**: `MaterialClassifier.PLANT` for blocks without a collision
  that are a `BushBlock` (grass, flowers, ferns, saplings, crops, tall
  plants, mushrooms, berry bushes) or sugar cane. Mips keep them sparse
  (unchanged), coarse levels mesh them as air. Level-0 sections already
  store them: no import needed.
- **Mesh**: each plant voxel gives two unit quads, directions 6 and 7 of
  `Quad` (the voxel's two diagonals), in `MeshBuffer.PLANTS`; a plant
  hides nothing and nothing hides it. Lit like its own voxel, biome as
  any tinted material.
- **Shader**: `lod.vert` stands each diagonal inset as vanilla's cross
  (0.05 to 0.95) and winds it toward the camera, so back-face culling
  keeps one quad per diagonal; no shade, no ambient occlusion.
  `lod.frag` cuts the texture's holes and drops plants beyond the texture
  distance (they would be solid rectangles).
- **Look**: `MaterialColors` lays the sprite of the model's first quad
  whole on face 0 (height along the columns, width along the rows), its
  biome tint kept: grass takes the biome's color.
- **Draw**: plants have their own group and their own draw list, drawn
  once after the opaque pass (depth test and write, holes cut), outside
  the depth pre-pass. Measured in the Fabric dev client over plains
  (-1264, 107, 882 facing east, the plains 110 blocks ahead, render
  distance 4): GPU 2,255 us without plants; with plants in the sections'
  own passes 3,688 us (a section with one plant moved to the cutout
  pre-pass, and the thin quads were drawn twice); with their own pass
  2,468 us (+213 us, 48,000 plant quads in view).

## ADR-060 — Grounds covered by plants on coarse levels; plants in the preview

**Date**: 2026-10-25 · **Status**: accepted (extends ADR-059; amends ADR-020's material rule and ADR-040)

The second and third parts of the user's choice (ADR-059): beyond the
finest level the plants' crosses stop, so the ground there takes their
color; and the noise preview, whose plains the user found empty first,
gets its plants.

- **Covered materials**: `CoveredKey` (`farfield:covered|<quarters>|<plant>|<ground>`)
  names a ground seen from above with a plant over 1 to 4 quarters of it.
  It is its ground everywhere (`BlockKeys.state` returns the ground: class,
  shape, height, boxes); `MaterialColors` speckles its top face with texels
  of the plant's sprite, on 45 % of the pixels at four quarters, tinted
  plants in the face's tinted part (grass on grass: one biome color). The
  far, untextured levels see the mean of that face.
- **Mips** (`MIPS_VERSION` 3, coarse levels rebuilt once at world open):
  a column whose ground has a plant on it counts four quarters on level 1;
  coarser columns pass their covered child's quarters on. The parent of a
  ground takes the mean over the columns showing ground, rounded, and the
  most frequent plant (`MipBuilder.Shapes.covered`, interned by
  `MaterialTable` and persisted with the other keys).
- **Preview** (tile format 8): `PreviewTrees` keeps the single blocks
  without collision drawn as plants, with their mean count per chunk
  (patch tries of plants succeed 80 %, against 15 % for trees); a tile
  stores per chunk the kinds and counts, and the ground plants grow on
  (grass). On level 0 a plant stands on that ground where the block's hash
  falls under the chunk's cover `1 - exp(-count / 256)`, its kind drawn by
  count; coarser levels give the top voxel the ground covered by the most
  common plant over that cover in quarters. Plains: 216 plants per chunk
  of 5 kinds, 57 % covered.
- Fabric dev client, the plains of ADR-059 looked at nearly level: tufts
  and flowers over the real terrain and the preview beyond it to the
  distance; 8,858 coarse sections rebuilt at open; GPU 2,326 us.

## ADR-061 — Map colors until a look is built; the preview's plants by the renderer's rule

**Date**: 2026-10-25 · **Status**: accepted (amends ADR-010's budgeted build and ADR-060)

The user's pass of ADR-060 in the Fabric pack, with screenshots:

- **Black at the first load after the game starts**: leaves and part of the
  terrain drawn black until everything had loaded, not after leaving and
  joining again. `MaterialColors` builds looks under 3 ms per frame and a
  material not built yet had color 0: black, for seconds over the pack's
  thousands of states. Every new id now gets a placeholder at once, its map
  color on every face without texture, with its height and boxes; the
  budgeted build replaces it. The renderer uploads up to the placeholders
  when new ones came (`changedEnd`). Plants without tiles stay hidden
  (`lod.frag`), as before.
- **Blue-green cubes all over a savanna's preview**, absent from the real
  terrain: the preview kept `minecraft:seagrass` and
  `cobblemon:galarica_nut_bush` as plants (no collision, a bush), while the
  renderer draws the first as water (waterlogged) and the second as a cube
  (full outline). The preview now asks `BlockKeys.isPlant`, the renderer's
  own rule; tile format 9 builds the old tiles again.
- Checked: Fabric dev client captures 3, 6 and 12 s after the renderer is
  ready, colored, no crash (vanilla states only: the pack is the real
  check); the user's savanna tile decoded: acacia, oak, pumpkin kinds,
  plants dandelion, short grass, mushrooms, seagrass, medicinal leek,
  galarica nut bush, tall grass.

## ADR-062 — Sections wait for their looks; more time for looks while many wait

**Date**: 2026-10-25 · **Status**: accepted (replaces ADR-061's map-color placeholders)

The user on ADR-061's placeholders: correct, but "le premier affichage
avec seulement la couleur est vraiment très moche", and asked for no
provisional color, and for more time to build looks the more are
waiting, at join, after a teleport or anywhere, without the game falling
under 60 fps when it is above.

- No placeholder: a material without its look keeps color 0, and a
  section whose highest material has no look yet is not drawn
  (`Resident.maxMaterial`; looks are built in id order). Terrain appears
  section by section with its final look; the sky shows meanwhile. The
  faces' mean colors stay: they draw the far levels beyond the texture
  distance, the fade into it, and faces whose atlas tile is missing.
- Budget: 3 ms per frame, or, while more than 64 looks wait, what the
  previous frame left before 60 fps (its interval minus the looks' own
  time, up to a whole 60 fps frame): a game under 60 fps keeps the 3 ms
  and loses no more than before. `LOD looks: N built in T ms` closes each
  backlog.
- Fabric dev client, game start then the test world: `LOD looks: 1836
  built in 3001 ms`; captures 3, 6 and 12 s after the renderer was ready
  show the final looks only. Not measured: the old budget on the same
  start (no log line then), the user's pack (thousands of states).

## ADR-063 — Spyglass detail in view only; no section kept empty for want of room; waterlogged blocks are fluid

**Date**: 2026-10-25 · **Status**: accepted (amends the selector of ADR-022, the arena's out-of-room rule, ADR-055)

The user's pass of ADR-062 in the Fabric pack (looks: `8671 built in 3838
ms`, then about 1 s on later joins), with screenshots:

- **LOD sections missing for minutes** after going near and back. The
  user had looked through a spyglass: the narrow projection raised the
  detail from 4.6 to 62.6 section sizes, every section around split to
  level 0 (126,760 resident, 1,023 of 1,024 MB of quads), and a mesh that
  found no room was kept as an empty resident "until evictions free
  space": ready to the selection, never meshed again, while eviction
  frees only sections unused for 10 s. Two fixes:
  - `LodSelector.setOutsideView`: sections outside the frustum split at
    the detail of the options' field of view at most; the zoomed detail
    serves what the zoomed view shows.
  - Room before residence: the quads of a mesh are allocated first; on
    failure the arena drops the sections the last selection did not use
    and tries again; still nothing, and the result waits (an existing
    section keeps its old mesh and turns stale) instead of an empty one.
- **Dark squares in the water around kelp**: kelp, seagrass and other
  waterlogged blocks are drawn as water but were a translucent non-fluid,
  so since ADR-055 their faces against the water around showed (water
  over water). They are a fluid now (`MaterialTable.packFluid`).
- Checked: core tests with `sectionsOutsideTheViewKeepTheUsualDetail`;
  Fabric dev client boot, `LOD looks: 2083 built in 1644 ms`, 1,562
  sections drawn, no error. Not checked: the spyglass and the kelp in the
  user's pack.

## ADR-064 — The kelp's body is water

**Date**: 2026-10-25 · **Status**: accepted (amends ADR-063's waterlogged rule)

ADR-063 made waterlogged blocks a fluid, but the user's dark squares
around kelp stayed. `/farfield render off` at the spot (a spyglass view)
showed only sky: LOD geometry. A dev client bench over a cold ocean,
logging the class `BlockKeys` gave each kelp and seagrass state, found
`minecraft:kelp_plant` (the kelp's body) a translucent non-fluid: its
outline is a full block, so the full-block test took it before the
waterlogged one, and its look was the kelp texture on a cube. Each kelp
column was a translucent textured cube with faces against the water
around (ADR-055), dark through the sea.

- A block with water in it is a fluid unless it is an opaque full block,
  tested before the full-block rule; `lookOf` gives it the water's look.
- `MaterialTable.covered` refuses translucent grounds, and
  `MaterialColors` leaves covered translucent grounds plain: the same log
  showed mips covering seagrass with plants (`farfield:covered|1|
  minecraft:short_grass|minecraft:seagrass`).
- Checked: the bench before (dark kelp columns through the water) and
  after (clean water, `kelp_plant` a fluid). Kelp is now invisible in
  LODs, as seagrass: drawing it as crossed quads under water is left open.

## ADR-065 — Kelp and seagrass are water with crossed quads

**Date**: 2026-10-25 · **Status**: accepted (amends ADR-064)

ADR-064 made kelp water, so it vanished from LODs. The user asked for it
back as crossed quads, like the plants of ADR-059.

- A plant without collision standing in its fluid (`BushBlock` or
  `GrowingPlantBlock` with a fluid state: kelp, seagrass, a waterlogged
  propagule) packs as `MaterialTable.packSubmerged()`: a translucent fluid,
  as before, with a flag. `MaterialClassifier.hasPlant` reads the flag,
  `fluidOf` names its fluid (the resolver's `fluid(key)`, the state's
  legacy fluid block). Every rule that treats it as water stays as it was:
  culling, neighbor planes, mips, the preview's masks.
- The mesher gives its translucent faces the fluid's material (water over
  kelp merges with the water around) and, on the finest level, the two
  diagonals of `PLANT` with the plant's own material. Coarse levels keep
  only the water (the coarse classifier has no `hasPlant`, but passes
  `fluidOf`), so stored coarse voxels holding kelp draw as water: no
  `MIPS_VERSION` bump.
- `MaterialColors` builds such a material as a plant, and `lookOf` keeps
  the plant's state: its look is its sprite, never the water's.
- The plants' pass draws before the translucent one, so the water blends
  over the kelp.

## ADR-066 — The repository is public

**Date**: 2026-10-25 · **Status**: accepted (amends ADR-002; ADR-003 still open)

After release 0.1.0 and the logo, the user made `JordanOlivet/farfield`
public: "maintenant qu'on a une première version et qu'on travaille le
branding, c'est ok".

- Checked before: no token or key in the git history (Modrinth `mrp_`,
  GitHub `ghp_` and `github_pat_`, JWT, AWS keys, private keys, `token=`
  or `password=` lines: none); `local.properties` never committed. The
  history holds local paths (`C:\Users\Lakio\...`) and the skills'
  autoharness notes of earlier commits: nothing secret.
- The license is still "All rights reserved" (`LICENSE`, mod metadata):
  ADR-003 meant to choose one before the first public release, and that
  choice is still the user's to make (options in the analysis, §2). Until
  then the code is visible, not reusable.
- Listing images can now link to the repository; the banners are hosted
  in the Modrinth gallery anyway, whose URLs work on both platforms.

## ADR-067 — License: LGPL-3.0-only

**Date**: 2026-10-25 · **Status**: accepted (closes ADR-003)

The repository is public (ADR-066). The user chose LGPL-3.0 among the
options of the analysis (§2): "Partons sur LGPL-3.0".

- **Why**: the license of Distant Horizons, Iris and Nvidium, known to
  players and pack makers; improvements to Farfield that are distributed
  stay open; mods that only use Farfield and modpacks keep any license;
  LGPL code of Iris or Distant Horizons may be reused (shader packs,
  M2.C). The code is ours alone (clean room, ADR-001), so the choice was
  free. Not legal advice; the analysis suggested a short outside check.
- `LICENSE` holds the LGPL-3.0 text, `COPYING` the GPL-3.0 it supplements
  (both from gnu.org); every jar carries them as `LICENSE_farfield` and
  `COPYING_farfield`. `license=LGPL-3.0-only` in `gradle.properties`
  (SPDX) feeds both loaders' metadata; the copyright holder stays "Lakio",
  as in the former `LICENSE` and `mod_author`.
- Modrinth's license is set from `gradle.properties` by
  `docs/listing/modrinth.py push-license`; CurseForge's is set by the user
  in the project settings.
- Versions up to 0.1.0 were published "All rights reserved"; the next one
  is the first under LGPL-3.0. Relicensing later needs the agreement of
  every contributor whose code is in.

## ADR-068 — Server streaming of LODs and the noise preview

**Date**: 2026-10-25 · **Status**: accepted (M2 B.1; details ADR-013, ADR-022). Proposed,
then accepted with the user's "go B.2"; the client storage below was
rewritten before acceptance, from the first implementation.

With Farfield on the server, the server builds the LODs and the noise
preview and sends them to its players. Today a dedicated server builds
LODs that nobody receives, the client builds its own from what it has
seen (client mode, ADR-022), and the preview needs single player
(ADR-038). The user: "il faut que le server génère les LOD et la preview
et l'envoi aux clients (comme on l'avait fait sur neo-voxy)". Neo-Voxy's
concepts are reused, not its code (ADR-001).

### What Neo-Voxy taught

- It pushed rings of sections around each player every 40 ms and cleared
  its "sent" map on a teleport: about 16 MB/s on the game connection,
  ping at 1 to 3 bars, input delayed, a 1 s stall of its own scheduler
  (`neo-voxy/docs/diagnostics/lod-streaming-network-flood-analysis.md`).
  Fixed by a per-player and global byte budget, small packets, nearest
  first, no clear-and-burst on teleport.
- What worked and is kept: a shared cache of serialized sections (one
  serialization per section version for all players), serialization on a
  small worker pool, a per-player and a global bandwidth cap, client AIMD
  congestion control (start at 1 MB/s, +50 KB/s per second, back off on
  congestion), a mapping table from the server's block and biome ids to
  the client's, a capability handshake, and a per-client "already sent"
  state persisted under a cache epoch, so a rejoin streams only changes.
- Its defaults, the first values here: 1,024 KB/s per player, 10,240 KB/s
  for all players, serialization threads min(4, cpus / 2), 4,096 cached
  serialized sections, debug logs off.

### Design

- **Pull, not push.** The client asks; the server answers. The renderer
  already knows what it lacks and in what order (`WantOrder`: nearest and
  in view first, reselected when the view turns). The client sends those
  keys with the version it holds (none, or the one in its cache); the
  server answers each with the section, "unchanged", or "empty". At most
  N requests in flight per player (first value 64, as `MAX_IN_FLIGHT`),
  so a teleport costs a new request order, never a burst: Neo-Voxy's
  flood cannot happen by construction.
- **Version of a section**: the position of its record in the server's
  append-only store (`LogStore`): every rewrite moves it, a compaction too
  (a harmless resend). No extra state on the server.
- **Changes near the player**: when a section within a player's radius is
  rewritten, the server sends a small "changed: key, version" notice; the
  client requests it again when its renderer still wants it.
- **What travels**: a LOD section as its stored record (`SectionCodec`,
  zstd), its palette ids translated on the client through the server's
  key table (sent at join and as keys are added). Noise preview tiles as
  their files (`PreviewTile`, zstd, a few KB): the client builds the
  preview voxels itself, as in single player. Surface only by default
  (ADR-013): sections entirely below the surface of their columns are not
  sent unless the operator allows full data.
- **Client storage**: a mirror of the server's store per server and
  dimension (`farfield/servers/<server>/<seed hash>/stream/<dimension>/`),
  the same format and the same key ids as the server's (the client takes
  the server's key tables in id order and empties the mirror when they
  disagree, or when the server's store has another epoch). Received
  records go in as they are, never rebuilt into mips; the versions held
  are kept beside them (`versions.bin`), so a rejoin only checks them.
  The client builds nothing itself while the server streams: a client
  building level 0 next to coarse levels received from the server would
  rebuild those from its own few chunks and blank them. A server whose
  settings turn streaming off declines the hello (session -1), and the
  client falls back to client mode.
- **The noise preview on a dedicated server**: built around each player
  on low-priority threads, nearest and in front first (as in single
  player), and served like sections. An operator switch turns it off.
- **Transport**: Minecraft custom payloads on the game connection, at
  most 32 KB each, at most a byte budget per tick per player, inside the
  per-player and global caps; gameplay packets are never queued behind a
  burst. A side channel stays a later option (ADR-013).
- **Handshake**: protocol version and capabilities (sections, preview,
  surface only, compression) at join; a client or server without
  Farfield, or with another protocol version, falls back to client mode.
- **Server settings** (`config/farfield-server.properties`): streaming on
  or off, radius in blocks (first value 4,096, the renderer's range; the
  client's selection asks fine levels near and coarse ones far, so the
  far sections are few), the two bandwidth caps, serialization threads,
  the preview on or off and its threads, full data on or off.

### Steps (M2 B.2 to B.4)

1. Handshake, key table, request and answer of LOD sections, budgets;
   two dev clients on a dev server: fill time, bandwidth, ping.
2. Change notices and the persisted client cache (rejoin cost).
3. The preview built on a dedicated server and streamed.
4. The user's NeoForge pack on a server: fill time and bandwidth from the
   log lines.

## ADR-069 — Vanilla columns drawn whole at the hand-off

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

## ADR-070 — Streamed mirrors translate the server's ids; other versions declined

Status: accepted, 2026-10-27. Amends ADR-068 (client storage, change
notices, versions).

- **Context**: ADR-068's mirror kept the server's key tables id for id,
  so nothing on the client could add a key: the preview's covered
  materials (ADR-060) fell back to the bare ground, and the streamed
  preview lost its speckle on coarse levels. A client of another protocol
  version got no answer to its hello and waited, drawing no LODs at all.
- **Decision, ids**: the mirror's key tables are its own. The client keeps
  the server's keys in id order beside the mirror
  (`server-block-states.txt`, `server-biomes.txt`, `KeyTranslation`) with
  the mirror's id of each, and a writer thread translates every received
  section (`LodSection.remapIds`) and tile (`PreviewTile.remapIds`) before
  storing it; a section whose ids are all the same is stored as it came.
  A mirror of before keeps its tables as the server's keys (no refetch).
- **Decision, notices**: the server announces written regions, not
  sections (`CHANGED`): a region once its writes paused for 3 s, or at
  most every 20 s; the client asks its index again (2026-10-26).
- **Decision, versions**: a server answers a hello of another protocol
  version with a refusal (a welcome of session -1, its own version in the
  radius field); the welcome's shape stays the same in every version. The
  client then builds its own LODs, and does so too after 6 hellos without
  an answer (a server from before this change).
- **Cost**: one decode per received section on the writer thread, an
  encode and a compression more for a translated one.

## ADR-071 — Coarse water lights the faces in it by depth

Status: accepted, 2026-10-27.

- **Context**: a coarse voxel keeps the brightest light of its blocks
  (`MipBuilder`, so the lit air beside a surface survives). In water,
  where sky light falls by one per block, that is the light of the
  voxel's top block: a sea floor under a 16-block water voxel was lit
  as the water 15 blocks above it. Measured on the dev store: mean sky
  light above sea floors 3.2 on level 0, 3.6, 4.5, 6.6 and 11.9 on levels
  1 to 4, and 461 of 579 level-4 floors at 15. The user saw white squares
  along ridges under the sea, gone when zooming (finer levels).
- **Decision**: at meshing, a face whose front voxel is water on a coarse
  level of stored terrain takes less light by the depth of that voxel's
  water (its fill): a face looking up sees the bottom of the water (minus
  water blocks - 1), a side face its middle (half of that), a face
  looking down its top (`BinaryGreedyMesher.waterSky`; across a section
  border the same through `borderLight`). The stored mips do not change,
  so no `MIPS_VERSION` bump and nothing to rebuild on servers; the noise
  preview keeps its own light per voxel.
- **Result**: meshing the dev store's coarse sections, underwater floor
  tops at 15 went from 175 to 0 on level 4 and 141 to 0 on level 3.
- **Rejected**: the minimum of the water children in the mips (exact for
  floors, but too dark for underwater walls, and a rebuild of every
  store); growing opaque quads to close T-junctions (the specks stayed:
  they were lit faces, not cracks).

## ADR-072 — The noise preview's water lit by depth too

Status: accepted, 2026-10-27. Extends ADR-071.

- **Context**: ADR-071 left the preview out, taken as lit right per
  voxel. It is not: `PreviewVoxels` gives a water voxel the light of its
  highest block, as the mips do. The user's far view over the sea, where
  the white squares show, is mostly preview (the level lock, which then
  turned the preview off, left only the stored terrain near the player),
  and ADR-071's fix did not reach it: sand under a coarse preview voxel of
  water lit as the water's top, all of the same color.
- **Decision**: the preview's sections and their neighbor layers go
  through the same correction (`setVoxelBlocks(1 << draw level)`,
  `borderLight` with the classifier).


## ADR-073 — The surface filter hides the finest level only, seen from around

Status: accepted, 2026-10-27. Amends ADR-068 (surface only by default).

- **Context**: in the user's pack, new terrain showed empty chunks for a
  minute or two (the sky through mountains, under arches and jungle
  canopies). `/farfieldclient debug here` on 24 of them: the client
  wanted nothing (0 in flight, 0 wanted), the preview was hidden for real
  terrain every time, and one level was missing from the server's index
  where the others were sent: level 0 in 6 reports, level 1 in 8. The
  surface filter ran per level, on each level's own voxels, and counted
  leaves as solid; a coarse section and its children found different
  floors. The renderer reaches a section only through its parent and draws
  nothing where a child is missing, so a hidden level left a hole.
- **Decision**: `SurfaceIndex` hides level-0 sections only. A section is
  hidden when its top lies under the floor of its column and of the eight
  columns around (terrain seen from the side stays); a column on the
  region's edge, or next to a column without sections, stays. Leaves
  (`BlockTags.LEAVES`) let the view through like glass and plants: the
  LODs draw them with holes.
- **Result**: unit tests (`SurfaceIndexTest`): sections under the floor
  around hide, a section beside a lower column stays, the ground under a
  canopy stays, coarse levels hide nothing. Not yet checked in the pack.
- **Cost**: coarse sections under the surface are sent too (their voxels
  are 2 blocks or more), and so are the region-edge columns.
- **Rejected**: a renderer fallback drawing the parent where a child is
  missing: under the surface every parent holds stone where its children
  are hidden, so the sections around the player would have stayed coarse.


## ADR-074 — New terrain streams in coarse first, never as a hole

Status: accepted, 2026-10-28. Amends ADR-068 (the renderer's side of the
mirror).

- **Context**: after ADR-073, the user's pack still showed empty chunks in
  new terrain, less often. 11 `debug here` reports: the client wanted
  nothing and held nothing in flight; the hole showed where the preview
  was hidden for real terrain and a finer level drew nothing (a level-0
  section drawn with 0 quads above a level-4 ground, the view through the
  ground down to y 61). Two mechanisms leave the preview hidden over an
  area no drawn section covers. (1) The selector kept a split parent
  split when a child was not ready, on the grounds that a new child had
  nothing drawn before it; on a mirror the coarse levels arrive first
  (every level-4 section is fetched in the background for the preview's
  mask), so the parent did show that area, and the new child left a hole
  until fetched and meshed. (2) A drawn copy older than the server's
  waited behind the whole background queue (ADR-068, outdated copies),
  while the preview had already hidden itself for the newer level 4.
  Latency adds up on top: a region written without pause is announced at
  most every 20 s.
- **Decision**: a mesh records the octants its quads draw in. A split
  parent keeps splitting over a child that is not ready only if its own
  mesh draws nothing in that child's octant; otherwise it draws itself
  until the child is meshed (a coarse flash, never a hole). A section
  drawn from an outdated copy is fetched with the selection's wishes, ahead
  of the background queue. Measured: the server's stat line gives how long
  written regions waited for their notice, the client's how long outdated
  sections took to land after their index, and the renderer's line the
  outdated sections drawn per selection.
- **Result**: unit tests (`LodSelectorTest`, `QuadTest`,
  `RegionChangesTest`); `gradlew build` passes. Not checked in a dev run
  nor in the pack yet.
- **Rejected**: a completeness flag per section in the index (chunks
  generated or not), proposed first: the preview already hides itself
  chunk by chunk from level 4, so a section missing chunks is covered by
  the preview there; the holes come from the levels disagreeing on the
  client, not from incomplete sections. Announcing near regions without
  the quiet time (push) waits for the measures.


## ADR-075 — The server pushes what it writes

Status: accepted, 2026-10-28. Amends ADR-068 (the client pulls) and
ADR-074 (its delay figures).

- **Context**: ADR-074's figures from the user's pack: an outdated
  section landed 0.1 to 2.3 s after the client read its index, but a
  written region waited 3 to 21 s for its notice, most at the 20 s cap
  (regions at the generation front never stay quiet for 3 s). On top, the
  pipeline wrote a section only once untouched for 3 s, checked every
  second. The holes left were levels out of step: a coarse index read
  before the finer ones (each region announced on its own clock), the
  renderer splitting a new parent over children it did not know yet. The
  user: "le but est que le client ait rapidement le rendu, sinon c'est pas
  du streaming". Neo-Voxy (ours) pushed every dirty section at once to the
  players in range, with a fallback queue, a shared serialized copy per
  version, and the client's radius as a hint.
- **Decision**:
  - The server pushes: every section written where a player's client
    draws its level is queued for that player at once, in write order
    (level 0, then the mips, so a parent never arrives before its
    children), and read as a plain `SECTION` when the player's send queue
    runs low; a section written again while queued goes once, at its
    latest version. Records read for a push are shared by the players
    (a small cache per version).
  - The client tells its split detail (`HINT`, protocol 5); level L is
    pushed within `detail * (32 << (L + 1))` blocks of the player, with a
    25 % margin plus one section, level 4 in the whole radius (the
    preview's mask). Pushed level-0 sections keep ADR-013's surface rule
    (`SurfaceIndex.hidden(key, floors)`: the floors of the nine columns
    around, cached per column and dropped when the column is written).
  - The pipeline writes a section untouched for 250 ms and runs every
    250 ms (was 3 s and 1 s): the idle time only gathers the chunks of a
    section generated together.
  - Safety net: when a refreshed coarse index moves a section, the client
    asks the finer region's index again at once.
  - The pull stays for what the client has never seen (joining, flying
    into new areas); region notices stay for what is not pushed.
  - Measures: server line, sections pushed and their delay from write to
    queue; client line, sections pushed and finer indexes asked again.
- **Result**: unit tests (`StreamProtocolTest` hint, `SurfaceIndexTest`
  single section); `gradlew build` passes. Not run in a dev session nor in
  the pack yet.
- **Next if still slow**: push from memory (a content hash as the
  section's version instead of its place in the log, mips built from the
  sections waiting to be written), which removes the 250 ms and the
  maintenance tick. It replaces the trigger and the version, and keeps
  everything above.
- **Rejected**: Neo-Voxy's server-side ring scan and per-player record of
  versions sent: the client already knows its versions and asks for what
  its renderer draws, nearest and in view first, which is cheaper over a
  4,096-block radius than walking every level around the player.


## ADR-076 — Transitions keep something drawn

Status: accepted, 2026-10-28. Amends ADR-074 (coverage while meshes stream
in) and ADR-039 (the preview's mask).

- **Context**: with ADR-075 sections reach the client 20 to 140 ms after
  their write (1.4 s at most at the generation front). The user: "quand il
  y a un changement de niveau de LOD ou au passage de la preview au LOD,
  on a encore des portions qui disparaissent [...] très rapide mais
  visible". Two gaps in the drawing, not in the data. (1) The preview hid
  itself over a chunk as soon as the mirror's level 4 had it, before the
  real terrain drawn there was meshed. (2) Pushes come children first, so
  a section seen up close had its parent never meshed: moving away, the
  parent was wanted and nothing was drawn until it was.
- **Decision**: (1) a new mask that marks more chunks real is held until
  every new real chunk is drawn by real sections meshed from their current
  data (drawn, not stale, not being meshed), or for 2 s at most; the
  preview's old mesh stays meanwhile. (2) A section far enough to draw
  itself but not meshed yet draws its children while they all are
  (`finer fallbacks` in the renderer's stat line).
- **Result**: unit test (`LodSelectorTest.aParentNotMeshedYetDrawsItsChildrenMeanwhile`);
  `gradlew build` passes. Not checked in game yet.
- **Cost**: the preview and the real terrain can both draw a chunk for a
  frame or two.


## ADR-077 — Holes detected in the client; meshing follows what changed

Status: accepted, 2026-10-28. Amends ADR-076 (the preview's held masks)
and ADR-040's auto thread count.

- **Context**: after ADR-076 the user still saw portions vanish for a
  moment. 11 `debug here` reports came after the fact (the holes last a
  fraction of a second): every section held and current. The client's
  mesher ran at its limit: up to 31,444 meshes per 10 s at about 1 ms on 4
  threads (64 in flight, the cap) for 2,000 to 4,800 sections received,
  since a rewrite meshed its six neighbors and a mask change every
  preview section of its tile.
- **Decision**:
  - Each mesh records the chunk columns its quads draw in
    (`Quad.markColumns`). A hole detector scans the chunk columns within
    32 chunks of the camera, beyond the game's render distance, every
    250 ms: a column where no drawn section, real or preview, has a quad
    is a hole. The renderer logs how many, how long they lasted, and the
    first three new ones per 10 s with what every level knows there.
  - A held preview mask goes in once the real sections drawn over each
    new chunk have quads in that chunk column (not only cover it).
  - A section rewritten while resident meshes its neighbors again only
    when its new mesh shows that what a neighbor reads of it changed (a
    hash of each border layer: light, solid voxels, empty columns), or
    when it had no data before.
  - A changed preview mask meshes again only the preview sections over the
    chunks it changed and those beside them.
  - Auto thread count: one per three logical processors, 1 to 6 (16: 5).
- **Result**: unit tests (`QuadTest`, `RenderConfigTest`); `gradlew build`
  passes. Not checked in game.
- **Rejected for now**: masking the preview in the shader by a coverage
  buffer: holding the mask until the drawn geometry is there gives the
  same guarantee with the meshes as they are.


## ADR-078 — Block looks cached across sessions and built by need

Status: accepted, 2026-10-28. Amends ADR-062 (looks built under a frame
budget).

- **Context**: joining the user's server, nothing was drawn for about
  10 s and the view settled at 16.6 s, though the mirror held 181,649
  sections: `LOD looks: 32146 built in 22562 ms`. Every join baked the
  look (colors, face textures) of each of the 32,146 block states the
  server had seen, in id order, and a section was drawn only once the
  look of its highest material was built, so most of the table had to be
  baked first. Mesh jobs also took 23 ms each in those seconds (1 to
  3.5 ms later) while the pack joined its world.
- **Decision**:
  - Baked looks are kept in `<game dir>/farfield/looks.bin`
    (`LooksCache`, core): per block state key, its face words and the
    bytes of its face tiles, valid for one fingerprint (the bake's version
    `MaterialColors.BAKE_VERSION`, every loaded mod and its version, the
    resource packs in order). A look found there is put in the atlas
    instead of baked; the file is written again, on a thread of its own,
    once every look of the world is built and some were baked.
  - Looks are built by need: the mesher asks for the materials of what it
    meshes (nearest and in view first), built before the others; a
    section is drawn once every material of its quads has its look, not
    once every lower id has. A section meshed with guessed flags is
    meshed again once its own looks are built.
  - The meshing line gives each job's processor time and its wait before
    starting, to tell a starved mesher from a slow one.
- **Result**: unit test (`LooksCacheTest`); `gradlew build` passes. Not
  checked in game.
- **Cost**: the file holds every look met with these mods (about 20 MB
  for the user's pack); another mod list or resource pack bakes again.
  `BAKE_VERSION` must be raised with any change to how looks are baked.


## ADR-079 — The preview grows the world's own features

Status: accepted, 2026-10-28. Replaces ADR-040 and ADR-041's trees and
plants (their villages stay); amends ADR-060 (plant counts).

- **Context**: the user saw plains in the preview where giant mod trees
  grew once generated. `PreviewTrees` read vanilla tree configurations and
  a few plant kinds, then scattered them at an estimated density: in the
  user's pack 52 of 60 Biomes O' Plenty biomes and 33 of 75 Terralith
  biomes got under one tree per chunk (`redwood_forest`: none), since
  Biomes O' Plenty grows its trees with 15 feature classes of its own. The
  user: "si on gère chaque feature une par une on y arrivera jamais", and
  every type of feature should be handled, with a way to turn some off.
- **Decision**: each chunk of a tile is decorated with the generator's own
  placed features, in its order and with its seeds, in a stand-in world
  (`FeatureSandbox`, a `WorldGenLevel` over `ProtoChunk`s at the carvers
  status): the tile's ground (top block, filler, ground material, the sea),
  one biome per quart column at its ground from the biome source. Steps
  run: raw generation, lakes, local modifications, surface structures,
  vegetal decoration, top layer; not the underground ones. A feature that
  throws is skipped and logged once. What the features set above the
  ground goes into the tile (format 11): blocks LODs draw as plants as
  exact counts per chunk (ADR-060's representation), the rest as 2-block
  voxels (filled when 2 of their 8 blocks are) in runs per column, over
  the tile and a 16-block margin. `PreviewVoxels` draws the runs block by
  block on the finest level and by a quarter's fill on coarser ones;
  nothing over real chunks or within a village's radius. Protocol 6.
  Settings (`farfield-server.properties`): `preview_features` (default
  true) and `preview_feature_exclude`, placed feature ids with `*`.
- **Result**: spike against real generation with Biomes O' Plenty,
  Terralith, TerraBlender, Lithostitched in a dev server, ground copied
  from the real chunks before their features, 8 x 8 chunks: 0 features
  failed in 5 biomes; columns with logs found 94 % (redwood forest), 93 %
  (forested highlands), 88 % (dark forest), 34 % (amethyst rainforest,
  not explained yet), the sandbox's right 94 %, 97 %, 91 %, 37 %; 3 to
  14 ms a chunk. Whole tiles in the dev server: 3.0 to 5.8 s on one
  thread (6 ms a stand-in chunk until the biomes were sampled once per
  quart column at the ground, 0.5 ms after), 59 to 113 KB a tile file
  (about 14 KB before). Unit tests (`PreviewTest` feature runs,
  `ServerConfigTest` exclusions). Not seen in a client yet.
- **Cost**: a tile takes several times longer to build and its file is 4
  to 8 times larger; tiles are built once and kept, nearest first.
- **Not yet**: real surface rules on the stand-in ground (the top block is
  still guessed from the biome); a client toggle per kind of feature; mod
  structures other than villages.


## ADR-080 — Vegetation classed as plants; the preview's keys persisted

Status: accepted, 2026-10-28. Amends ADR-059 (which blocks are plants)
and ADR-079.

- **Context**: the user's screenshots of the preview showed bare ground
  beside the game's dense grass. A tile of the user's server held
  Biomes O' Plenty's `high_grass` (a `GrowingPlantHeadBlock`, like kelp)
  as 15,770 feature runs drawn as nothing: `BlockKeys` took only bushes
  and sugar cane as plants, so the LODs, real and preview, left that grass
  out. Probing a dev tile also showed vanilla double plants (tall grass,
  sunflowers, lilacs) classed as see-through cubes (their outline is a
  whole block), and a tile naming block ids the store had never written:
  `PreviewStore` did not persist the key tables before writing, so after
  a restart new keys took other ids and a tile could name the wrong
  blocks.
- **Decision**: blocks that grow as plants (bushes, sugar cane, and
  `GrowingPlantBlock`) without collision are plants, double plants
  included when at least half a block tall (before the full-block test);
  flat ones (pink petals, clover) stay low covers. The preview keeps out
  of its tiles what LODs never draw (class air: torches, rails) and what
  grows under the sea (the tile's water covers it). The preview store
  persists the key tables before each tile, as the section store does.
  Tile format 12, protocol 7.
- **Result**: dev tile over `biomesoplenty:overgrown_greens`: high grass
  30 plants per chunk on average, tall grass counted as plants, no grass
  left in the feature voxels; the redwood forest tile 60 to 27 KB; the
  dev world's key file holds every id its tiles name. Unit test
  `PreviewTest.theStorePersistsTheKeysATileNamesBeforeWritingIt`. Real
  LODs of double plants and vines change look (crossed quads); not seen
  in a client yet.


## ADR-081 — The looks cache is appended to, not rewritten

Status: accepted, 2026-10-28. Amends ADR-078.

- **Context**: the user's session after ADR-080 rewrote `looks.bin`
  (39 MB) 170 times in about 15 min, some 6.6 GB: exploring brings a few
  new block states at a time, and the file was written again whole each
  time every look was built and some were new.
- **Decision**: the file is a header (magic, format 2, fingerprint) then
  records appended in bake order: a face tile, or a look naming its tiles
  by their place among the tiles before it. New looks are appended once
  every look of the world is built, at most every 30 s, and when the game
  leaves for another world. A record cut short (a crash while appending)
  is dropped at open and appended over. A file of format 1, or of another
  fingerprint, starts over at the first append (one full bake).
- **Result**: unit tests (`LooksCacheTest`: appends, a shared tile written
  once, reopen and append, another fingerprint, a tail cut short);
  `gradlew build` passes. Not run in a client yet.


## ADR-082 — `/farfield rebuild` builds the coarse levels again

Status: accepted, 2026-10-28. Amends ADR-060 (mip rules version).

- **Context**: ADR-080 changed which blocks are plants, which the mip
  rule reads (a plant covers the ground under it), but the coarse levels
  already stored keep the old rule; `/farfield import` would not help (an
  unchanged level-0 section is not written again, so its parents are not
  rebuilt, and the import resumes from its checkpoint). The user wants to
  force the rebuild on a server by command; "mips ça parlera à personne".
- **Decision**: `/farfield rebuild` queues every coarse level of the
  stores of the player's dimension (every dimension from the console) for
  a rebuild from level 0, as a change of `MIPS_VERSION` does at open;
  `/farfield rebuild status` shows what is left per level; the end is
  logged (`coarse levels rebuilt`). The maintenance builds 2,048 sections
  per level and pass (every 250 ms) instead of every dirty parent at
  once, which held the new chunks' writes and pushes for minutes on a
  large store. `MIPS_VERSION` 4, so stores rebuild once at their next open.
  Clients get the rebuilt sections by the push and the indexes.
- **Result**: unit test (`LodWorldTest`: queued, built a batch at a time,
  the same data gives the same top section); `gradlew build` passes. Not
  run on the server yet.


## ADR-083 — New chunks before a rebuild; mirrors never rebuild

Status: accepted, 2026-10-28. Amends ADR-082.

- **Context**: deployed, ADR-082 rebuilt the server's coarse levels at
  open (`MIPS_VERSION` 4: 543,420 level-1 sections queued in the
  overworld). New chunks streamed, but pushes went from 25 to 90 ms to 0.5
  to 3 s (10 s at most): each maintenance pass built a batch of 2,048
  sections per level before writing the new chunks, whose parents also
  waited behind the rebuild in the same queue. The user: "Si on a des
  chunk neuf a traiter on le fait, sinon on fait la maintenance". Then a
  disconnect took 46 s: the client's mirror (266,254 sections) had queued
  the same rebuild at open, and `LodWorld.close` built it all, from the
  mirror's partial level 0, over the server's coarse levels, while the
  client kept the server's versions for them.
- **Decision**: a rebuild has its own queue, filled level by level (the
  parents of level 0, then theirs: a rule change can alter a level whose
  children did not change) and built the finest level first. New chunks'
  coarse sections keep the live queue, built whole at every pass; the
  rebuild runs only when no chunk is being ingested, none waits to be
  written and nothing live is dirty, for 50 ms a pass in batches of 256.
  A mirror (`LodWorld.openMirror`) never rebuilds its coarse levels. Once
  per mirror, the client forgets the versions it holds of coarse levels,
  so they are fetched from the server again (`coarse.v1` marker).
- **Result**: unit tests (`LodWorldTest`: the rebuild apart from live
  work, slices until done, the same data; a mirror does not rebuild);
  `gradlew build` passes. Not run on the server yet.


## ADR-084 — New chunks reach the store sooner; the preview gives way

Status: accepted, 2026-10-28. Amends ADR-005's server mode (snapshot
timing) and ADR-079 (the preview's cost).

- **Context**: after ADR-083 the user still saw LODs of chunks just
  generated show late ("des chunks de LOD en retard"); the preview at
  4,096 blocks may wait, not the terrain under the player. Pushes left the
  server 26 to 40 ms after a write, but the way from a chunk's load to the
  store was not measured: a fixed 2 s wait (from before the push, when 20
  s notices hid it), up to 10 s more for the light, and every block
  update of a chunk just generated put its first snapshot off by the 5 s
  change delay, again and again. Meanwhile the preview took about 4.3 of
  the server's 16 cores (255 s a minute on 5 threads, its tiles 6 to 7 s
  each with features); Linux ignores Java's thread priorities.
- **Decision**: a chunk is snapshotted 5 ticks after its load (once its
  light is correct, as before); a chunk still waiting for its first
  snapshot keeps that time through block changes. The pipeline's minute
  line gives the time from a chunk's load to its ingest (average and
  most). While chunks wait for their snapshot or are ingested, and 5 s
  after, the noise preview keeps one thread.
- **Result**: `gradlew build` passes. Not run on the server yet.

## ADR-085 — A section written during its first mesh is meshed again; `/farfield rebuild cancel`

Status: accepted, 2026-10-28. Amends ADR-075 (push streaming, client
side) and ADR-082 (the rebuild command).

- **Context**: after ADR-084 the user still saw the preview vanish over
  new terrain with no LOD in its place for a while, and trees missing
  from some LOD areas. The five "debug here" reports all named a level-0
  section "held, current; renderer: meshed, 0 quads, drawn" while it held
  terrain voxels (gravel, dirt, snow, spruce logs). `StreamClient` marks a
  pushed section's version as held when it arrives; the mirror's writer
  thread stores it a moment later. A renderer that asked for the
  section's first mesh in between read the mirror before the write and
  got an empty mesh. The write's notice then found the key not resident
  yet (its mesh in flight), so it only touched the neighbors, and the
  empty mesh stayed as current until the section changed again. The same
  race explains both symptoms: an empty top section is a hole under the
  vanished preview, an empty crown section a treeless patch. Deduced from
  the reports and the code, not reproduced.
- **Decision**: the renderer remembers the keys written while their first
  mesh is being built and marks them stale as soon as that mesh lands, so
  they are meshed again from the stored data. `/farfield rebuild cancel`
  drops what a rebuild still has to build (the player's dimension, every
  dimension from the console); what is built stays, and a rebuild started
  by a rule change comes back at the next open.
- **Result**: `gradlew build` passes, `LodWorldTest` 7. Not run in game
  yet.

## ADR-086 — Pushed sections are meshed once stored; snowy grass under the preview's features

Status: accepted, 2026-10-28. Amends ADR-085 and ADR-079.

- **Context**: after ADR-085 the user saw the preview and the LODs overlap
  for a while where new chunks came in ("ça le faisait pas avant"), and
  still snowy forests without trees. ADR-085 meshed a section again when
  its data was stored during its first mesh; at the generation front that
  is almost every pushed section, and a section waiting for its second
  mesh keeps the preview held over it (`realReady`), so both drew. The
  trees: a probe over the user's mirror and the server's region files
  around 117357, -2113 found the mirror's level 0 holding the world's
  tree blocks exactly (614,757 both), so the treeless land was the noise
  preview. Its tiles there have the right biomes, but snowy forests got
  almost no tree (Snowy Maple Woods: 669 chunks, 6 maple runs; Terralith's
  Wintry Forest 84 runs a chunk): the stand-in ground of a biome cold
  enough to snow is a snow block, where no sapling survives, so every
  `would_survive` sapling filter failed. The game generates snowy grass
  there and lays the snow with the top layer step.
- **Decision**: `StreamClient` counts the received sections its writer has
  not stored yet; the renderer leaves those for later and selects them
  again once stored, so a pushed section is meshed once, from its data.
  ADR-085's second mesh stays for a section written while its mesh is in
  flight. The preview's stand-in ground puts snowy grass where the tile's
  top is snow over dirt (snow over snow stays, as on peaks); tile format
  13, so the server builds every tile again.
- **Result**: `gradlew build` passes. Not run in game yet. Pale lines
  along chunk borders over frozen sea, seen during the same transitions,
  are not explained: faces toward a missing neighbor already count it as
  solid; to look at again once the overlap is gone.

## ADR-087 — The preview leaves new real chunks one by one

Status: accepted, 2026-10-28. Amends ADR-076.

- **Context**: after ADR-086 the user still saw the preview over new real
  terrain in a BOP Cold Desert, where the preview's brown ground differs
  from the real grey one (annotated captures), and pale lines on frozen
  sea during the same transitions. A mask that hides the preview over new
  real chunks is held until the real terrain drawn there is meshed from
  its current data (`realReady`), so no hole shows meanwhile; it was held
  for its whole tile (512 blocks) until every new chunk of the tile was
  ready, or 2 s. At a generation front new chunks keep coming into the
  same tile, so the preview stayed over chunks long drawn. The user asked
  whether the pale lines are a height difference: a probe of the client
  mirror and tiles over the frozen sea of the 20:41 captures found the
  real ice top at y 63 on levels 0 to 3, as the preview's (sea level 63):
  no difference in the data.
- **Decision**: a held mask goes in chunk by chunk: each new real chunk
  whose terrain is drawn and current leaves the preview at once, the
  others stay held (2 s at most, as before).
- **Result**: `gradlew build` passes. Not run in game yet. Whether the
  pale lines go with the overlap is to be seen.

## ADR-088 — A section drawing a chunk no longer holds the preview over it

Status: accepted, 2026-10-28. Amends ADR-087 and ADR-076.

- **Context**: after ADR-087 the user's A/B pair (same view, same second)
  still showed the brown preview drawn through grey real terrain in a Cold
  Desert, gone in the second capture. With `debug levels`, the "pale
  lines" over frozen sea turned out to be level-0 ice patches with
  straight chunk edges, slightly lighter than the ice around (contrast
  stretched), that move between captures: two translucent ice layers, the
  preview's over the real one. Both are the preview held over new real
  chunks. `realReady` refused a chunk while any drawn section covering it
  waited for a new mesh, and at a generation front every section beside
  new chunks is meshed again for each of them.
- **Decision**: a section waiting for a new mesh holds the preview over a
  chunk only where its drawn mesh has nothing in that chunk's column (it
  may be the one getting that chunk's terrain); one that already draws
  the column does not. The renderer's holes line gives the chunks the
  preview left after a hold, how long on average and at most, and how
  many at the 2 s limit.
- **Result**: `gradlew build` passes. Not run in game yet.

## ADR-089 — The preview learns new real chunks from level 0

Status: accepted, 2026-10-28. Amends ADR-039's masks and ADR-088.

- **Context**: ADR-088 changed nothing for the user ("exactement pareil",
  Cold Desert and frozen sea). Its new log line answered why: the preview
  left new real chunks 5 to 9 ms after a hold, so holds were not the
  overlap. The mask that hides the preview over real chunks is read from
  the real level 4 only, and the server builds and pushes level 4 after
  level 0, in its next maintenance pass; meanwhile the real level 0 was
  drawn and the preview too, over each chunk of a generation front.
- **Decision**: a real level-0 write marks its four chunks real in their
  tile's mask at once: their sections column is read in the background
  (real where any voxel is, ground at the lowest column top of solid
  voxels, fluid top the highest translucent top above), merged into the
  masks read from level 4 until level 4 has the chunk. The hold before a
  chunk goes in is unchanged. The holes line now gives the time from a
  chunk's first level-0 write to its mask hiding it (the preview's
  sections are then meshed again), beside the holds.
- **Result**: `gradlew build` passes. Not run in game yet.

## ADR-090 — Level 0 hides the preview only once it reaches the surface

Status: accepted, 2026-10-28. Amends ADR-089.

- **Context**: with ADR-089 the overlap and the lighter ice patches were
  gone (user: "le chevauchement a disparu et la grille sur la glace
  aussi"; holes line: new real chunks hidden 235 to 416 ms after their
  first level-0 write on average). But portions vanished again while
  flying over frozen sea: dark pits with straight walls where the ice
  should be (annotated captures), with the hole detector at 0, so each
  column drew something. A chunk's level-0 sections come one by one, and
  the first one stored (a sea floor) marked the chunk real: the preview
  left before the section holding the sea's top was there.
- **Decision**: a level-0 read marks a chunk real only when its real data
  reaches the surface the preview expects there (the lowest of its
  corners and center, the sea's top over a preview sea), 4 blocks of
  slack; short of it, level 4 shows the chunk real later, as before
  ADR-089. The holes line counts the reads left short.
- **Result**: `gradlew build` passes. Not run in game yet.

## ADR-091 — The preview leaves a chunk once its real column is whole

Status: accepted, 2026-10-28. Amends ADR-090 and ADR-076.

- **Context**: with ADR-090 the frozen sea was right ("ça a l'air bon
  maintenant pour la banquise"), but over open sea the user saw lighter
  bands with straight edges on the water, and once a black strip, both
  gone as the LODs came in (annotated captures). The black strip, zoomed,
  is a dark sea floor drawn with no water over it; the bands, water with
  no floor behind it. A chunk's level-0 sections come one by one, and the
  preview left it as soon as one drawn section had quads in its column:
  the floor alone, or the sea's top alone (ADR-090 covered only the first
  case, and only for the level-0 reads).
- **Decision**: the preview leaves a new real chunk once the real
  sections drawn there reach up to its surface less 4 blocks and, over a
  preview sea, down to the block of its floor (the highest of the chunk's
  corners and center); still 2 s at most. A level-0 read also leaves out
  a chunk where water has nothing under it in the store.
- **Result**: `gradlew build` passes. Not run in game yet.

## ADR-092 — A mask change swaps the preview's new meshes in one frame

Status: accepted, 2026-10-28. Replaces ADR-091's hold rule.

- **Context**: ADR-091 changed nothing ("ça fait pareil"); its holes line
  gave holds of 23 to 125 ms on average, none at the 2 s limit, so the
  preview did not leave too early. The user's A/B with the preview off:
  no bands; and the bands last "1 ou 2 frames". A mask change marks the
  preview sections around a new real chunk stale (its own, and those
  beside, whose columns go down to the real ground); their new meshes end
  on different mesher threads and go in under a per-frame upload budget,
  so for a frame or two a preview column had its new sea top without its
  new floor (lighter bands) or the other way round (a dark strip).
- **Decision**: the drawn preview sections one mask change marks stale
  form a swap; their new meshes wait until all of them are meshed and go
  in in the same frame (250 ms at most: a section of it may leave the
  view or not be meshed again). A mesh begun before its section went
  stale goes in as before. The holes line counts the swaps, those at the
  limit and the longest wait. ADR-091's hold rule (surface and sea floor
  reached) is taken out, being no cause; its level-0 check of water
  without a floor stays, as ADR-090's.
- **Result**: `gradlew build` passes. Not run in game yet.

## ADR-093 — An unmeshed section with ready children lets the descent through

Status: accepted, 2026-10-28. Amends ADR-074 and ADR-076 (LodSelector).

- **Context**: ADR-092 changed nothing either. The user recorded the
  flight with `debug levels` and annotated 18 of the first 350 frames.
  The bands are lighter water lasting one or two frames at a fixed
  distance; frames 286 and 294 show it plainly: a level-2 area (yellow)
  drawn for one frame amid level 0 (red), near the player, the frames
  around it all level 0. The renderer's line counted 14 and 36 coarse
  fallbacks per selection during the recording, 0 in the rest of the
  session. So it is not the preview leaving (ADR-089 to ADR-092 aimed
  there) but the selector drawing a coarse parent for a frame. A parent
  splits only when its existing children are ready (meshed); a child can
  be an intermediate section never meshed, the view having drawn its own
  children instead, or a new one.
- **Decision**: a child not meshed whose existing children all are no
  longer keeps its parent from splitting: the descent goes through it and
  its children draw (finer than wanted at worst). The selector keeps a
  few reasons per selection (the section drawn coarse, its first child not
  meshed, whether it split before) and the renderer logs up to six per 10
  s with the performance logs, as `LOD coarse fallbacks, a few`.
- **Result**: `gradlew build` passes, `LodSelectorTest` covers both cases.
  Not run in game yet.

## ADR-094 — The preview does not leave a chunk to a coarse stand-in

Status: accepted, 2026-10-28. Amends ADR-076 and ADR-093.

- **Context**: with ADR-093 the user saw the bands at every chunk going
  from preview to LOD ("le front de génération est maintenant
  caractérisé par ces bandes"). Its new log line named the fallbacks
  left: level-1 and level-2 sections drawn for level-0 children not
  meshed yet, "not split in the last selection", at the generation front
  (24 and 30 per selection while loading). The preview left a chunk once
  any drawn real section had quads in its column, such a coarse stand-in
  included, so the front showed the coarse sea for a frame or two, until
  the fine meshes came.
- **Decision**: the selector keeps the sections it drew as coarse
  stand-ins; a chunk covered by one is not ready for the preview to
  leave (2 s at most, as before).
- **Result**: `gradlew build` passes, `LodSelectorTest` checks the
  stand-in set. Not run in game yet.

## ADR-095 — An agent inbox drives the dev client without keystrokes

Status: accepted, 2026-10-29. First step of `docs/analysis/agent-playtesting.md`.

- **Context**: every in-game check went through OS keystrokes into the
  game window (`farfield-dev-client-check`): the chat key the user rebound,
  AZERTY dead keys (a `^` turned a relative `/tp` into an absolute one
  underground), `SetForegroundWindow` failing silently, Escape opening the
  menu. The agent could not run a check without the window focused, and
  each trap cost a run. The analysis of 2026-10-29 found no 1.21.1 mod
  that fits both loaders, and chose files over MCP: Claude Code reads and
  writes files and PNGs directly, with no server, port or token.
- **Decision**:
  - `AgentClient` (common) runs the commands of `AgentInbox` (core) at the
    end of client ticks, only with `-Dfarfield.agent=true`; the dev client
    runs of both loaders set it, a pack instance gets it as a JVM argument.
    Shipped jars carry the code, off.
  - Folder `<game dir>/farfield-agent/`: command files `inbox/*.cmd` (one
    command per line, read in name order, deleted once read; written
    under another name and renamed), one JSON line per command in
    `outbox.jsonl`, screenshots in `shots/`. Files and outbox of an
    earlier run are cleared when the inbox opens.
  - Commands: `command <text>` (through `ClientPacketListener.sendCommand`,
    which runs client commands first on both loaders), `tp` with absolute
    numbers only (sent as `/tp @s`), `look`, `screenshot <name> [hud]`
    (the main render target, as F2 reads it, HUD hidden for two ticks
    first), `state` (position, fps, renderer counters), `wait stable
    [timeout] [hold]` (nothing wanted in view, meshing or fetched from the
    stream for the whole hold), `wait ticks|seconds`, `quit`. Commands
    that need a player wait for the world, so a file can be dropped
    during loading.
  - The inbox turns `pauseOnLostFocus` off in memory: a covered window
    must not pause a single player world under the agent.
- **Result**: unit tests (`AgentCommandTest`, `AgentInboxTest`,
  `SettleWatchTest`); `gradlew build` passes. In game on both loaders
  (2026-10-29, fresh `farfield-test`): one command file with no keystroke
  ran a spawn settle (36 s NeoForge, 32 s Fabric), a teleport, a second
  settle, four screenshots (HUD hidden and shown), the level colors on
  and off, two refused lines (`tp ^ ^ ^3`, an unknown verb) and `quit`;
  78 to 81 s from launch to a clean close, `options.txt` intact.
- **Not covered**: the window must still render, so the Windows session
  stays unlocked; flight replay, the frame oracle and the pack instance
  are the next steps of the analysis.

## ADR-096 — An agent's dev client stays out of the user's way

Status: accepted, 2026-10-29. Amends ADR-095.

- **Context**: the dev clients of ADR-095 took the keyboard focus when
  their window opened, and vanilla then grabbed the mouse when the world
  opened, so the user's mouse turned the game's camera while they worked.
  Vanilla marks its window active right after creating it, focused or not
  (`Minecraft.<init>` calls `setWindowActive(true)`), and `grabMouse` only
  checks that flag. NeoForge shows FML's loading window, focused, before
  any mod code runs.
- **Decision**:
  - `-PagentWindow=minimized|background` on `runClient` (both loaders)
    sets `-Dfarfield.agent.window`; without it a dev client opens as
    before, so the user's own launches are unchanged.
  - The window is created without the focus (`GLFW_FOCUSED`,
    `GLFW_FOCUS_ON_SHOW` off); `MinecraftMixin` marks it inactive after
    vanilla, so no mouse grab until the user clicks in, then minimizes it
    (`minimized`) or puts it behind every other window (`background`),
    never activating it. A window that had the focus hands it on as the
    minimize button does.
  - NeoForge: an agent's run turns `earlyWindowControl` off in
    `run/config/fml.toml` and a finalizer task puts the file back after the
    game. NeoForge then creates the window through `ImmediateWindowHandler`
    with the hints set in `Window.<init>`, so `WindowMixin` probes and
    requests OpenGL 4.6 there too, when FML's public config says the early
    window is off. This also covers a pack that turns the early window off.
  - Inbox command `window minimize|background|restore`; `wait stable`
    fails at once when LOD rendering is disabled instead of at its timeout.
- **Result**: `gradlew build` passes. In game, minimized, while the user
  worked (a focus monitor sampled the foreground window every 250 ms):
  Fabric never had the focus (the window showed unfocused for 0.26 s,
  then minimized); NeoForge with FML's early window had it about 3 s,
  without it never; both drew while minimized (about 1,300 fps, fresh
  screenshots after `look`), settled and closed on `quit`; `fml.toml`
  came back byte for byte. `background` was checked through the inbox
  command only, not as a launch mode.

## ADR-097 — A pack run beside the dev client, fresh worlds on demand

Status: accepted, 2026-10-29. Step 2 of `docs/analysis/agent-playtesting.md`.

- **Context**: the open bands show only in the user's pack (Sodium 0.8.13,
  Iris and about 380 other mods on NeoForge 21.1.248), and only where the
  preview gives way to the LOD, once per chunk: an agent's check needs that
  pack and terrain that was never generated.
- **Decision**:
  - `runPackClient` (NeoForge): the dev build with the mods of the pack
    instance `farfield.pack.dir` (local.properties) in its own run dir
    `neoforge/runs/pack`. `syncPackMods` mirrors the pack's jars, leaving
    out Farfield's (the dev build replaces it) and Crash Assistant (a
    window of its own on every crash); `syncPackInstance` copies the
    pack's configs, kubejs, resource and shader packs and options once
    (missing files only), then the dev/client templates. 10 GB of heap.
  - The dev NeoForge moves to 21.1.248, the pack's: its Forgified Fabric
    API refuses older. The shipped jar still accepts any 21.1.
  - `-PfreshWorld` with `-PquickPlay=<save>` deletes that save before the
    run (LOD store included), on both loaders; only saves with a template
    in `dev/client/saves`.
  - `dev/agent/run-commands.sh` drops a command file once the inbox is on
    and waits for `quit`; on a crash report or a timeout it closes the
    game JVMs of the checkout (`dev/agent/close-game.ps1`), since FML's
    error screen keeps a failed client open.
- **Result**: `gradlew build` passes; the sync and `-PfreshWorld` work.
  The pack does not start in the dev environment: Sinytra Connector,
  which loads the pack's Fabric mods, fails with "Could not determine
  clean minecraft artifact path", the Fabric mods are refused and the
  client crashes after about a minute ("Registry is already frozen"). The
  runner caught that crash (exit 2, report named, no window left).
- **Open**: a production launch of the pack (the game as the launcher
  starts it), or a way for Connector to find its clean game jar in dev.

## ADR-098 — Connector reads a clean game jar in the pack run

Status: accepted, 2026-10-29. Closes ADR-097's open point.

- **Context**: in the pack run, Sinytra Connector failed with "Could not
  determine clean minecraft artifact path", the pack's Fabric mods were
  refused, NeoForge then refused every event to "a broken mod state"
  (registration included), and the first late item crashed the client
  ("Registry is already frozen", cobblenav). Connector does not need a
  production game: it reads the clean (unpatched, Mojang-named) game jar
  from the launcher's libraries in production
  (`net.minecraft:client:<mc>-<neoform>:srg`) and from
  `-Dconnector.clean.path` in dev.
- **Decision**: ModDevGradle writes NeoFormRuntime's `vanillaDeobfuscated`
  result to `neoforge/build/moddev/artifacts/vanilla-deobfuscated.jar`
  (`additionalMinecraftArtifacts`), and `packClient` passes it as
  `connector.clean.path`.
- **Result**: the pack run (384 mods, Sodium 0.8.13, Iris, Connector,
  NeoForge 21.1.248, fresh `farfield-test`) started minimized without the
  focus, opened the agent inbox after 78 s and ran a flight of six
  256-block jumps east with captures: 26 commands, none failed, both
  `wait stable` settled (39.5 s, 32.5 s), LODs drawn on OpenGL 4.6, closed
  on `quit` after 291 s, `fml.toml` restored.

## ADR-099 — Flights are recorded and replayed; a frame probe writes glitches out

Status: accepted, 2026-10-29. Steps 3 and 4 of `docs/analysis/agent-playtesting.md`.

- **Context**: every fix of 2026-10-28 needed the user to fly again and
  judge one-frame bands by eye; a pixel pass over a recording missed them
  (memory `validate-glitch-detectors`). The agent needs the user's exact
  flight, and a judge that finds a frame-long glitch by itself.
- **Decision**:
  - Flights: `/farfieldclient record start [name]` and `record stop` (also
    agent inbox commands) write the camera of every client tick to
    `<game dir>/farfield/flights/<name>.flight` (`FlightPath`, text, yaw
    unwrapped). The inbox's `replay <name> [speed <f>] [every <n>]` flies
    it again: the camera set at the end of each tick, so frames
    interpolate; a teleport first when the start is more than 16 blocks
    away (a remote server refuses a long step); a screenshot every n ticks.
  - Frame probe (`FrameProbe`), off unless `/farfieldclient debug frames`,
    the inbox's `frames on` or `-Dfarfield.frames=true`: three captures of
    the game's image per frame (before the LOD pass, after it, end of the
    level), halved by 2x2 averages on the GPU to at most 512 pixels wide,
    read back through pixel buffers and fences a few frames later, and
    analysed on a thread of its own. Three judges:
    - `FlashDetector`: an area that differs for one or two frames from
      the frames on both sides while those agree, judged by its largest
      connected area;
    - `ErasedCheck`: LOD pixels that end the frame as they were before
      the LOD pass (the sky again), the renderer's own ground truth against
      a later pass (Sodium, Iris or another mod);
    - `ColumnFlicker`, from the renderer's state, not pixels: per chunk
      column the hole detector watches, the finest real level, else
      preview level, else nothing that draws it; a state lasting one or
      two frames that goes back, or is worse than both sides (a hole
      between the preview and the real terrain), is reported.
    Each event is one JSON line in `farfield/frames/<session>/events.jsonl`
    with the frames around it as PNGs (20 events a minute at most), and a
    log line; a stat line every 10 s.
  - `gradlew :core:flashScan` runs the flash detector over a folder of
    frames, with `--expect` to score it and `--ignore-color` to take out
    annotation strokes.
- **Result**: unit tests (`FlightPathTest`, `FlashDetectorTest`,
  `ErasedCheckTest`, `ColumnFlickerTest`, `FrameRingTest`, and the inbox's);
  `gradlew build` passes. Tuned on the 2026-10-28 recording with its
  annotation strokes taken out: 10 of the user's 13 glitches (18 annotated
  frames) found, 40 other frames flagged in 350, some at the game's render
  edge (a known separate glitch), the rest not judged; without taking the
  strokes out, the first try "found" all of them through the strokes alone.
  In game on both loaders (fresh `farfield-test`, minimized): a 400-tick
  flight replayed in 19.9 s and recorded back identical (0.0 apart, after
  a fix for the tick of `record stop`); the probe's first frame shows the
  sky, the LOD pass and the final image the right way up; 46 and 56
  events during the flight (almost all one-frame flashes, two column
  flickers), not judged. The probe costs frames: 1,169 to 1,548 fps without
  it, 331 to 349 with it at 854x480 (about 2 ms a frame); with the
  analysis on its own thread and the buffers recycled, its stat line gives
  0.4 ms a frame on the render thread, so the rest is the GPU and driver
  side of three blits and readbacks a frame. Compare fps only with it off.
- **Not covered**: whether the flashes in game are real glitches (they
  are not judged: this worktree builds tools, not fixes); validation of the
  in-game judges against a glitch the user sees.

## ADR-100 — The preview gives way in the shader the frame the real terrain takes a column

Status: accepted, 2026-10-30. The bands at the generation front (2026-10-28
to 2026-10-30).

- **Context**: lighter bands on the sea, one chunk row deep, for one or two
  frames, wherever new chunks arrive. First seen only in the user's pack
  (Sodium, Iris, 384 mods, on the home server). Measured with the agent
  tools (ADR-095 to ADR-099): the pack in single player reproduces them;
  49 of 52 far flashes are already in the capture after the LOD pass, so
  Farfield draws them, not Sodium or Iris; they lie on the chunk rows of
  the generation front. The NeoForge dev client without the pack shows
  as many (render distance 4, FOV 90, 20 blocks/s over a sea never
  generated): the user's dev check of 2026-10-29 ran at render distance 8
  and did not fly over new sea, so "pack only" was wrong. A per-frame log
  of what the renderer put in (mesh uploads, sections added to or removed
  from the drawn set) gave the mechanism: a drawn real section gets a mesh
  holding the new chunk row; the preview sections over that row leave one
  or two frames later (their mask waits for the real terrain to be drawn,
  ADR-076, then their meshes or the selection drop the row). Meanwhile
  both seas draw there, and the translucent pass (no depth writes) blends
  two sea tops into a lighter band.
- **Decision**: the preview gives way in the shader, in the frame the real
  terrain draws the column:
  - a real mesh upload notes the chunk columns its new mesh draws that its
    old one did not (`noteHandOver`);
  - each frame after the selection (`updateHandOver`), such a column is
    hidden from the preview once a drawn real section with quads there
    spans the height of the highest drawn preview section with quads there
    (the preview's sea or ground), and stays hidden until no drawn preview
    section has quads there (5 s at most);
  - the hidden columns go to a 256x256-chunk bit grid around the camera
    (SSBO binding 8, `u_hiddenMin`); section info's fourth word marks
    preview sections; `lod.frag` discards a preview fragment in a hidden
    column (with the hand-off test of ADR-047); preview sections over a
    hidden column take the discarding path of the depth pre-pass;
  - the hidden column-frames and the columns still under the preview at
    the limit are on the `LOD holes` line.
  Two rules that failed, measured: the preview's own rule
  (`realReady`, every section over the column meshed) waited as long as
  the overlap, no change (86 bands); any real quads in the column hid the
  preview over real terrain under the sea and left dark holes (28 and 16
  a run). A first attempt that put a real section's mesh in with its
  neighbors' (an ADR-092 swap for real sections) changed nothing and was
  taken out.
- **Frame probe additions** (ADR-099): a flash detector on the capture
  after the LOD pass (`lods-flash1|2` events) and its frames written as
  `-lods-N.png`; per event, what the renderer put in the frame it changed
  and the frame it came back (`putIn`, `putInAfter`: uploads, `+`/`-`
  drawn sections, sections skipped for their looks, swaps, selections);
  `-Dfarfield.frames.dumps` raises the 20 written events a minute; the
  column watch has a state for real terrain and preview drawn over each
  other. The test flight `dev/agent/flights/sea-1808.flight` (900 ticks,
  20 blocks/s, y 110, over the sea at x 1808, z 1700 to 2600 of
  `farfield-test`).
- **Result**: NeoForge dev client, fresh world, the sea flight, lighter
  far bands of one or two frames in the post-LOD capture per run: without
  the change 33, 30, 34, 46, 27; with it 0, 1, 0, and no darker ones. The
  land flight (`east.flight`): lighter and darker flashes 14/8 and 12/7
  with it, 14/10 and 13/9 without: no new holes on land. In the pack: the
  change runs (800 to 1,000 hidden column-frames per 10 s while flying),
  no error; the flash detector sees few one-or-two-frame bands there with
  or without it (the overlap there lasts longer than its two frames), so
  the pack's own check is the user's eye. A Fabric dev client joined to a
  Fabric dev server (streaming, a fresh server world per run): 0 bands
  with it (42,318 hidden column-frames), 6 without. The final code, two
  more runs: 0 and 1, no darker ones, no error in the log.
  `gradlew build` passes.
- **Not covered**: the user's pack on the home server; the dark one-frame
  areas at the game's render edge (ADR-052's hand-off, next steps of
  2026-10-29) are a separate glitch, left as they were.

## ADR-101 — The preview's ground comes from the generator's surface rules

Status: accepted, 2026-10-30. Plan item D.2; amends ADR-079 (the
stand-in ground) and ADR-039's guessed tops.

- **Context**: the preview's top and filler block per 4-block cell were
  guessed from the biome and the slope (`NoisePreview.Materials.surface`):
  grass, sand under the sea, red sand in badlands, snow where cold. Mods
  lay their own surfaces (Biomes O' Plenty's white sand and podzol,
  Terralith's basalt, calcite, coarse dirt), and the user's pack drew
  them as grass. ADR-079's stand-in world already makes a `ProtoChunk` per
  chunk of a tile for the features.
- **Decision**: each stand-in chunk inside the tile is first made for the
  generator's own surface rules (`NoiseBasedChunkGenerator.buildSurface`,
  the overload without a world region, so every mod's rules and mixins
  run as in the real world):
  - one column per cell (`PreviewFeatures.ruled`, the cell's center) has
    6 blocks of the dimension's default block under the preview's surface
    (`CRUST`) over bedrock; the other columns are bedrock up to their
    height, so the rules read the slope but run on 16 columns, not 256;
    the sea over lower ground; biomes from the biome source with the
    game's fuzzy zoom (`BiomeManager`), each quart sampled once a tile;
  - the noise chunk is made once a tile with an empty `Beardifier`: the
    generator's own asks the real world for the chunk's structure
    references, which would generate real chunks from a preview thread;
  - the tile's cell takes that column's top block and the one under it
    (`ChunkAccess.getHeight` is the top block itself); iceberg cells keep
    theirs; above the sea, a cell cold enough to snow shows a snow top
    over the rules' block (the game's snow comes with the
    `freeze_top_layer` feature, not the rules), as the guess did;
  - the features then grow on a ground made of those cells (ADR-079);
    with the features off the ground is still laid; margin chunks outside
    the tile take the edge cells, as before;
  - if the rules throw, the dimension falls back to the guess, logged
    once; tile format 14 (older tiles are built again).
- **Result**: `/farfield spike surface <biome> [side]` (`SurfaceSpike`)
  compares, on the real heights of 8 x 8 chunks generated for real to
  their surface, the ruled column's top and the guess with the real top.
  With Biomes O' Plenty, Terralith, TerraBlender, Lithostitched: ruled
  column right in 98.2 % (tropics) to 100 % of cells, the guess 0 %
  (deep ocean) to 77 % (volcanic peaks, badlands); against each cell's
  most common real top 88.9 to 99.7 % (one column stands for a patchy
  cell). Cost: 1.7 to 4.9 ms a stand-in chunk (all 256 columns: 4.6 to
  9.6 ms; a 20-block crust then 6: unchanged results), whole tiles
  6.0 and 6.3 s with 2.0 and 2.4 s of surface rules. In a dev client over
  the spike world: podzol under the redwoods, lavender meadows,
  terracotta, red and white sand in the badlands. `gradlew build` passes.
  A first run read the block under the top everywhere (`getHeight` taken
  for the first free block); found by the spike's own numbers (plains'
  real top "dirt"), fixed before these.
- **Cost**: about 2 s more a tile, once (tiles are kept); every existing
  tile is built again for format 14.
- **Not covered**: the user's pack on their server; Biomes O' Plenty's
  `stringy_cobweb` still fails in the stand-in (it casts the level to
  `WorldGenRegion`; underground, left out as before).

## ADR-102 — The preview's surface rules sample a biome per quart column, and no preliminary surface

Status: accepted, 2026-10-30. Amends ADR-101.

- **Context**: deployed to the home server, ADR-101 built a tile in 34 to
  39 s instead of 4.3 to 5.2 s (one preview thread, 232 tiles to rebuild:
  over two hours). The pack in single player (`runPackClient`,
  `/farfield spike tile`) gave the same: 28 to 54 s of surface rules a
  tile (30 to 50 ms a stand-in chunk; 2 to 5 ms in dev with the same
  worldgen mods). A JFR profile of the pack (attached with `jcmd` to the
  `net.neoforged.devlaunch.Main` JVM, dumped before `quit`): 2,030 of
  2,859 samples of the tile's thread in noise sampling under density
  functions, the climate's included (`Climate$RTree.search`,
  `ShiftedNoise`); C2ME compiles the pack's density functions.
- **Decision**:
  - the surface rules' biomes come from one sample per quart column a
    tile (the height first asked, the ground's), shared with the
    stand-in's own biomes; per quart in three dimensions, as the game's
    zoom asks for each block a rule reads, each climate sample costs
    about half a millisecond in the pack;
  - the surface rules' noise chunk (`SurfaceNoise`) computes no density:
    its preliminary surface level is the bottom of the world, so
    `abovePreliminarySurface` holds for every block (the preview reads
    the top block, above it). Measured alone it changed nothing in the
    pack (28.8 s), kept since it costs nothing and no density function
    of a mod runs from a preview thread for it.
  - `SurfaceSpike` asks its real chunks on the server thread: under
    C2ME, `getChunk` from another thread returns null.
- **Result**: in the pack, a tile 7.9 s instead of 35.5 s, its surface
  rules 1.8 s instead of 28.8 s. In dev with Biomes O' Plenty, Terralith,
  TerraBlender, Lithostitched (a fresh world, 6 biomes present): the
  ruled column's top right in 98.8 to 100 % of cells (99.0 to 100 %
  before this), 1.8 to 2.3 ms a stand-in chunk. `gradlew build` passes.
- **Not covered**: the tile time on the home server (its CPU is not this
  PC's); biomes that differ with height at the surface (none seen).

## ADR-103 — The preview keeps half its threads while new chunks come in

Status: accepted, 2026-10-30. Amends ADR-084.

- **Context**: after a far teleport on the home server (16 cores, the
  preview's `auto` is 5 threads), the preview built 9 tiles a minute on
  the one thread ADR-084 leaves it while the server takes in new chunks;
  the load average read 4.3 of 16. The user: keep the cut on a teleport,
  "mais il ne faut pas clamp à 1 thread, il faut que ce soit
  proportionnel au nombre de thread dispo".
- **Decision**: while chunks wait for their snapshot or are ingested, and
  5 s after, the preview keeps half its usual threads, rounded up, at
  least one (`RenderConfig.yieldingThreads`): 5 threads give 3, 1 or 2
  give 1. ADR-084's reason stands: the chunks a player generates keep the
  processor first.
- **Result**: `RenderConfigTest`, `gradlew build` pass. Not measured on
  the server yet (tiles a minute after a teleport, the pipeline's load to
  ingest time).

## ADR-104 — The preview's surface rules get a BiomeManager ModernFix leaves alone

Status: accepted, 2026-10-30. Amends ADR-101 and ADR-102; tile format 15.

- **Context**: the user, on their server after ADR-103: a grid in the
  preview, "quand je me rapproche, les LOD dévoilent le vrai terrain".
  The server's tile 259.7, decoded from its store: per chunk, the first
  row and column of cells grass over dirt, the nine others gravel; the
  real ground there is `terralith:gravel_beach`. The pack in single
  player on the user's seed (`/farfield spike surface at 132700 4040`,
  added for this) gave the same grid against the real ground (82 % of
  tops right); the dev server with only the worldgen mods gave 100 %, and
  with ModernFix added 82 % again. ModernFix's `optimize_surface_rules`
  replaces the surface rules' biome lookup by one in the chunk's own
  biomes when the `BiomeManager` is exactly that class; a stand-in holds
  one biome per quart column at its ground, so the rules saw another
  biome at the cells whose ruled column is at x or z 2 of the chunk.
- **Decision**: the surface rules get an anonymous subclass of
  `BiomeManager` over the preview's biome source (ADR-102's cache):
  ModernFix's check fails and the game's own lookup runs, for the preview
  only. Tile format 15, so the tiles built with the grid are built again.
  `/farfield spike surface at <x> <z>` and `/farfield spike tile at <x>
  <z>` stay as tools (maps of real and ruled tops, one tile at a place).
- **Result**: dev server with ModernFix, the user's seed: 100 % of the
  ruled columns right at the island, maps identical. The pack on the
  user's seed: 99.2 %; tile 259.7 built again has no grid (decoded); a
  tile 6.5 s, its surface rules 1.5 s. `gradlew build` passes.
- **Not covered**: other mods that swap the surface rules' lookups by
  class; the user's server after the deploy.

## ADR-105 — Kelp and seagrass in the preview's water

Status: accepted, 2026-10-30. Amends ADR-079 and ADR-060; tile format 16.

- **Context**: the user asked for the sea floor's plants in the preview.
  ADR-079's stand-in already grows the oceans' features, but the tile left
  out everything under the sea that holds water. Real LODs draw kelp and
  seagrass as crossed quads in their water (ADR-065); coral fans, coral
  plants and sea pickles are water there, coral blocks are blocks (which
  the preview's feature voxels already keep).
- **Decision**: the stand-in's submerged plants (`BlockKeys.isSubmergedPlant`:
  kelp, seagrass, tall seagrass) are counted per column of the tile, with
  their blocks and the material of their lowest block; per chunk the tile
  keeps each lowest material's columns and mean height
  (`PreviewTile.seaPlantEntry`, kind, height up to 63, columns in
  sixteenths). On the finest level the preview draws, on a sea floor, a
  column of that material at that height in the water, one block under the
  surface at most, chosen per block as land plants are (ADR-060, another
  hash); coarser levels draw the water as before.
- **Result**: unit test (kelp on a floor at y 50: 1 - 1/e of the floor,
  up to y 61 under a sea at 63, the tile through its encoding). The feature
  spike now counts them (dev server, Biomes O' Plenty and Terralith, 8 x 8
  chunks): warm ocean 1,688 real columns, 1,629 in the stand-in, 1,421 at
  the same place; lukewarm 1,599 / 1,548 / 1,525; ocean 1,836 / 1,799 /
  1,799; deep lukewarm 4,068 / 3,960 / 3,843; blocks within 3 %. A dev
  client's tile over the warm ocean of `farfield-test`: kelp 6,214
  columns of 6.5 blocks in 289 chunks, seagrass 37,534, tall seagrass
  21,030. `gradlew build` passes.
- **Not covered**: a look in the user's pack; corals beyond their blocks
  (the real LODs show nothing else of them).

## ADR-106 — An agent's dev client out of the way is silent

Status: accepted, 2026-10-30. Amends ADR-096.

- **Context**: the user heard the minimized dev clients the agent ran:
  "le son du jeu est activé. Il faudra le désactivé par défaut".
- **Decision**: with `-PagentWindow=minimized|background`, the agent
  client sets the sound listener's gain to 0 every tick
  (`SoundManager.updateSourceVolume(MASTER, 0)`), not the master option:
  the run dir's `options.txt` keeps the user's volume for their own runs.
  One `Agent window: sound muted` log line.
- **Result**: a NeoForge dev run logged the line 6 s after launch;
  `soundCategory_master:1.0` unchanged. Not heard (the agent has no ears).

## ADR-107 — Dev runs are silent through options.txt

Status: accepted, 2026-10-30. Reverts ADR-106.

- **Context**: ADR-106 muted an agent's client by the listener's gain,
  every tick, to keep the user's volume in the shared run dirs. The user:
  "pour moi aussi on désactive le son, j'en pas besoin pour tester. ça
  évitera de rajouter un truc chaque tick".
- **Decision**: no code: every dev run dir's `options.txt` holds
  `soundCategory_master:0.0` (the `dev/client` template had it already,
  and so had the Fabric and pack run dirs; `neoforge/run` is set); the
  pack run's first copy of the pack's `options.txt` sets it too
  (`syncPackInstance`). ADR-106's per-tick mute is taken out.
- **Result**: `gradlew build` passes; a fresh copy of the pack's options
  reads `soundCategory_master:0.0` (the user's pack has it at 0 already,
  so the replacement changed nothing there).

## ADR-108 — The preview's features take the place of its water

Status: accepted, 2026-10-30. Amends ADR-079 (feature voxels).

- **Context**: the user's screenshots over a warm ocean: coral reefs in
  the real LODs, none in the preview. The tiles held them (a dev tile over
  the warm ocean of `farfield-test`: 600 to 700 voxels of each of the five
  coral blocks, all under the sea), but `PreviewVoxels` stamps feature
  and tree voxels only into air, and a preview column fills its sea before
  the features are stamped: every feature under the sea was dropped.
- **Decision**: a feature or tree voxel also takes the place of the
  preview's own water (the tile's water material), on every level, as a
  real coral block shows over the water around it in the real LODs. Drawing
  only: the tiles do not change, no format bump.
- **Result**: `PreviewTest.featuresUnderTheSeaTakeThePlaceOfItsWater`
  (a reef run under 20 blocks of sea, on the finest level and on level
  1) fails without the change and passes with it; `gradlew build` passes.
- **Not covered**: a look in the user's pack.

## ADR-109 — Real chunks beside the preview stand at their lowest ground

Status: accepted, 2026-10-30. Amends ADR-090 (the preview's mask of real chunks).

- **Context**: the user's Fabric pack, a single-player world from an old
  map: the sky through the ground in many places, "notamment sur des
  grottes". The store was whole (`storeHoles`: 15,063 full chunks, 0
  without voxels; level 0 matched the region files column by column
  around the hole). The mask of a real chunk holds one ground per chunk,
  read from level 4: the top of its one voxel's fill, near the chunk's
  highest columns (80 for a chunk whose columns top at 55 to 84). A
  preview column beside it goes down only to that ground, and is hollow
  under its skin; the view passed over a real pit at 56, at the edge of
  the real terrain, into that hollow, and met no face.
- **Decision**: in the mask, a real chunk touching a preview chunk
  (diagonals included; across a tile's edge, the neighbor tile's mask in
  use decides, none yet counts as preview) takes the lowest solid column
  top over the chunk, read at the finest level that holds it, 0 to 3
  (`RealGround.lowest`). Fluids are not ground. The preview's wall beside
  it reaches the pit; where the real ground is higher it hides the wall.
  Chunks away from the preview keep the level-4 value: no preview column
  stands beside them.
- **Result**: `RealGroundTest` (a pit column, a chunk held only on level
  1); on a copy of the user's store, the chunk above reads 56 instead of
  80, about 1 ms per border chunk; `gradlew build` passes.
- **Not covered**: a look in the user's pack at the same view.

## ADR-110 — Every build copies both loaders' jars to output/

Status: accepted, 2026-10-30.

- **Context**: the user: "c'est assez embêtant d'aller à chaque fois
  chercher chaque jar dans les sous dossiers".
- **Decision**: the shippable jar task of each loader (`remapJar` on
  Fabric, `jar` on NeoForge) is finalized by `copyJarToOutput`, which
  copies the jar into `output/` at the repository root (gitignored) and
  deletes that loader's previous jar there. Sources jars stay in
  `build/libs`.
- **Result**: from an empty `output/`, `:neoforge:jar :fabric:remapJar`
  logs both copies; after `gradlew build` the two files there have the
  same sha256 as the jars in `build/libs`.

## ADR-111 — The A/B series and flash scoring scripts are tracked

Status: accepted, 2026-10-30.

- **Context**: the bands at the generation front (ADR-100) were measured
  with A/B series of agent runs and scored from the frame probe's
  sessions, by scripts kept in a session's scratch folder, with that
  folder's paths and a temporary switch written in. Flash counts vary a
  lot from one run to the next: a fix is judged on medians of about five
  runs per side, so the series must be easy to run again.
- **Decision**: `dev/agent/series.sh` (single player, fresh world, rounds
  of every mode) and `dev/agent/stream-series.sh` (a fresh Fabric dev
  server world, the Fabric client joined) take each mode as
  `name=<JVM options>`, so a temporary switch is passed, not written in;
  results go to `build/agent-series/`. `score-flashes.py` counts a
  session's far bands (lighter or darker than the frame before), LOD
  flashes and render-edge flashes; `band-keys.py` lists the renderer's
  notes on each far band's chunks. The flights' command files are
  `scenarios/band-sea.cmd`, `band-sea-server.cmd` and `band-land.cmd`.
- **Result**: on a dev session of 2026-10-30 both Python scripts print
  the same counts and notes as the scratch versions; both shell scripts
  pass `bash -n`. A full series was not run with the tracked versions.

## ADR-112 — ADR-094 taken out, ADR-092 kept, on an A/B series

Status: accepted, 2026-11-03. Reverts ADR-094; confirms ADR-092.

- **Context**: ADR-100 found the cause of the bands at the generation
  front and hid the preview there in the shader. The review of
  2026-10-30 left two earlier changes aimed at the bands as candidates
  to take out: ADR-092 (a mask change swaps the preview's new meshes in
  one frame, up to 250 ms) and ADR-094 (a coarse stand-in does not let
  the preview leave a chunk). Both add state and hold the preview longer.
- **Measure**: `dev/agent/series.sh`, NeoForge dev client, render
  distance 4, FOV 90, the sea flight `band-sea.cmd` over a fresh world,
  5 rounds of three modes, each change behind a temporary `-D` switch
  (not committed). Counts of `score-flashes.py`, per run:

  | Mode | Far bands | LOD flashes | Render-edge flashes | Columns |
  |---|---|---|---|---|
  | base | 1, 1, 2, 1, 2 | 53, 32, 34, 36, 32 | 50, 30, 34, 31, 28 | 15, 14, 19, 15, 15 |
  | without ADR-092 | 0, 1, 1, 1, 0 | 42, 45, 40, 43, 44 | 43, 38, 37, 41, 41 | 16, 18, 25, 18, 19 |
  | without ADR-094 | 2, 0, 0, 3, 0 | 56, 35, 33, 36, 33 | 54, 36, 27, 32, 34 | 13, 17, 12, 20, 16 |

  No darker far band (hole) in any run. The switch took effect: the
  holes line counted up to 45 preview swaps per 10 s in base, none
  without ADR-092.
- **Decision**: ADR-094 shows no gain on any count (medians 0 bands, 35
  flashes, against 1 and 34): the selector's stand-in set and the
  renderer's check are taken out; the coarse fallback count and reasons
  of ADR-093 stay. ADR-092 stays: without it the far bands are no worse
  (3 against 7 in all), but the LOD flashes rise from a median of 34 to
  43 and the render-edge flashes from 31 to 41, in 4 of 5 rounds.
- **Result**: `gradlew build` passes (`LodSelectorTest` without the
  stand-in assertions). Control on the final code, 3 runs of the same
  flight: far bands 1, 1, 1, LOD flashes 36, 39, 38, render-edge flashes
  33, 38, 37, no darker band, within the base runs' range.

## ADR-113 — Shader packs through the packs' Voxy contract first, then DH

Status: accepted, 2026-11-03. Details ADR-012 for C.1.

- **Context**: the user wants any shader pack to shade the LODs and the
  preview as it shades vanilla terrain, with no configuration on the
  pack's side, and named Distant Horizons' and Voxy's formats besides our
  own. All six packs of their NeoForge instance (BSL, Complementary
  Reimagined and Unbound, MakeUp, Photon, `photon-gcea`) ship both. Iris
  (1.8.14 on NeoForge 1.21.1; Oculus is not needed there) has no LOD API:
  its DH path is tied to DH's API classes, and Voxy hooks Iris with its
  own mixins. Both contracts are written down in
  `docs/analysis/shader-lod-contracts.md`; Voxy's is taken from the
  packs only, its code being all rights reserved (ADR-001).
- **Decision** (the user's answers, 2026-11-03):
  - Voxy's contract first (`voxy.json`, `voxy_emitFragment`, `vx*`
    samplers and uniforms): our vertex path, textures, tints and the
    pack's `block.properties` ids stay; then DH's (`dh_terrain`,
    `dh_water`, `dhDepthTex*`) for packs that ship only it. A pack with
    both uses Voxy, DH when the Voxy snippet does not link.
  - Through mixins into Iris, `require = 0`, for the Iris versions
    tested; on another version, or with Voxy or DH loaded, the path
    stays off and says so in the log.
  - Later, outside C.1: packs with neither contract (meanwhile the LODs
    turn off under them, with a message), our own contract, LOD shadows.
- **Result**: none yet; C.1a is the spike.

## ADR-114 — Pack test jars come from output/ only

Status: accepted, 2026-11-06. Amends ADR-042 (drops `copyTestJars`).

- **Context**: since ADR-110 every build copies both loaders' jars to
  `output/`. `copyTestJars` put the same two jars a second time into
  `farfield.testJars.dir`. The user: "tu peux virer la copie des jar vers
  [farfield.testJars.dir], le dossier output suffit".
- **Decision**: the `copyTestJars` task and the `farfield.testJars.dir`
  key are removed. Jars handed over for a pack test are taken from
  `output/`.
- **Result**: one place for the jars. A NeoForge jar in `output/` older than
  the build is not stale: `:neoforge:jar` is `UP-TO-DATE` when no code
  changed, while Loom's `remapJar` rewrites the Fabric jar on every build.

## ADR-115 — Biome blending once per column, interpolated per fragment

Status: accepted, 2026-11-06. Amends the biome blending of the renderer (per
fragment since its introduction).

- **Context**: `blendedTint` (`biome_tint.glsl`) averaged the tints of
  every 4x4-voxel column under a window of `2r + 1` blocks around each
  tinted fragment, every frame: up to 25 columns at vanilla's widest Biome
  Blend (7, the user's pack setting). Measured in the Fabric pack under
  Complementary Reimagined, 1920x1080, plains at -1264, 107, 882: LOD GPU
  761 us at blend 7 against 601 us at 0 (opaque 421 against 291,
  translucent 125 against 104). Vanilla blends once, when it builds a chunk.
- **Decision**: `BiomeBlend` (core) computes the shader's sum at each
  column's centre on the render thread, when a section is uploaded, and
  again within 1 ms per frame for its 8 horizontal neighbors, for every
  section on a radius or tint table change. It stores the other columns'
  tints premultiplied by their share of the window, with that share as
  alpha (ABGR8, per slot, column and kind, binding 10), plus the radius
  + 1 it was made with. The fragment interpolates the four nearest centres
  and adds its own face's tint for the rest of the window, so the face's
  biome and the unknown columns keep the per-fragment rule. Only windows of
  2 voxels or more go this way (level 0 from radius 2, level 1 from radius
  4); narrower ones span 2x2 columns at most and stay per fragment, where
  interpolation would blur their sharper transitions. A slot whose radius
  does not match the uniform, or a neighbor without blends, falls back to
  the per-fragment loop or to the section's nearest column.
- **Result**: same spot and settings, blend 7: LOD GPU 616 to 644 us,
  opaque 303 to 319, translucent 107 to 112; most of the blend's cost is
  gone, render-thread time unchanged (227 to 242 us against 257 to 285).
  `BiomeBlendTest`: at column centres the result equals the shader's sum
  within two 8-bit roundings; between centres, over a straight border at
  radius 7, the interpolation is off by at most 6 % of the step between
  the two biomes. Captures before and after look the same; their pixel
  difference (mean 2.0 of 255 below the horizon) is under that of blend 7
  against 0 (4.1), without a measured run-to-run baseline.

## ADR-116 — LOD ambient occlusion follows vanilla's Smooth Lighting

Status: accepted, 2026-11-07. Amends the ambient occlusion of the renderer
(always on since its introduction).

- **Context**: `lod.frag` applies vanilla's smooth-lighting occlusion per
  fragment on opaque LOD faces, reading up to 8 neighbor voxels. Measured
  with `/farfield debug ao` in the Fabric pack, 1920x1080, plains at -1264,
  107, 882: +57 us of the opaque pass under Complementary Reimagined (345
  against 288), +36 us without a pack (227 against 191), 8 to 10 % of the
  LOD GPU time. It ignored vanilla's Smooth Lighting option: with it off,
  the game's terrain had no occlusion and the LODs kept theirs.
- **Decision**: the occlusion runs only while vanilla's Smooth Lighting
  option (`ao` in `options.txt`) is on, read live every frame like Biome
  Blend; the debug switch can still turn it off on top. With the option
  on, the LODs render as before; with it off, they skip the occlusion and
  its cost.
- **Not done**: a per-vertex or per-quad occlusion would need the mesher
  to split greedy quads where the occlusion changes (more quads); not worth
  it for 36 to 57 us at 1080p.
- **Result**: Fabric pack without a shader pack, same spot, Smooth Lighting
  off: opaque 188 us, unchanged by the debug switch; on: the occlusion
  and its switch as before. The effective state is logged when it
  changes.

## ADR-117 — Block light in the preview, from the features' light sources

Status: accepted, 2026-11-07. Amends the preview tiles (ADR-079, format 17)
and the stream protocol (8). Plan items C.1d and D.6.

- **Context**: the preview's voxels had no block light, so at night and
  under shader packs (which light from the lightmap's block light) the far
  terrain showed none of the light the real LODs show. A probe of the 35
  tiles of the test world (the user's Fabric pack) found no light source
  among the feature runs: sea pickles are stored as the sea's water, a
  torch has no mesh class, and one sea pickle or lantern never fills the
  quarter of a 2-block feature voxel that a run needs.
- **Decision**: the server keeps every light source the features place, as
  its own list in the tile: block position and the block state's light
  emission (1 to 15), whatever the block becomes in the runs. Same rule for
  every block, no list: sea pickles, lava, glowing blocks and plants of any
  mod. Sources under the tile's ground are not kept, as the rest of the
  features. The client lights the preview's voxels when it builds them:
  each voxel takes the brightest `emission - distance`, the distance in
  blocks from the source to the voxel's nearest block per axis (vanilla
  spreads block light one level per block; the real mip rule keeps a
  voxel's brightest block). Walls are not counted: with no buried source
  and a skin-only preview, there is little to cross. Sources over real
  chunks are left out, the real LODs carry their own light. A client
  setting turns it off (`preview_light`, Preview Light on the settings
  screen, `/farfield preview light on|off`, default on); switching it
  meshes the resident preview sections again.
- **Format and protocol**: tile format 17 (every preview tile is built
  again, minutes of background work on a server after a deploy); stream
  protocol 8, so a client on the previous jar declines the server's stream
  instead of failing on the new tiles.
- **Result**: Fabric pack, test world, warm ocean near 208, 2700 at
  midnight, 1080p: 5,719 light sources in 42 tiles (minute line); without
  a shader pack and under Complementary Reimagined r5.9.3, the reef and the
  sand around its sea pickles light up with the setting on, as dark as
  before with it off, the patch of real terrain in view lit the same way in
  both. Mesh jobs right after the switch: 2,801 us with the light against
  5,185 us without (noisy, no cost seen).

## ADR-118 — The lakes the features dig, in the preview

Status: accepted, 2026-11-07. Amends the preview tiles (ADR-079, format 18)
and the stream protocol (9). Plan item D.7.

- **Context**: a probe of the light sources the features place in the
  test world (the user's Fabric pack, about 230 tiles) found the surface
  lava lakes missing from the preview, blocks and light alike: a lake digs
  the ground and fills it, its lava lies 1 to 6 blocks under the tile's
  surface, and the features' blocks under the surface were all left out
  (more than 3,000 lava blocks within 6 blocks of it, lakes at -925, 1558
  among others). Up close the real chunks showed the lake glowing in its
  forest; the preview showed a dark forest. The user picked drawing the
  lakes (option 2) over only keeping their light.
- **Decision**: the server follows, per block column on land (surface at
  sea level or above), what the features wrote in the top 8 blocks of the
  ground. From the surface down, the run of air and fluid with no ground
  left above it is a dug column: its bottom, and the fluid filling it from
  there up to its highest fluid block (any liquid block: lava, water, a
  mod's). A pocket under unchanged ground is not one. The tile keeps one
  entry per dug column, its own blocks and the features' margin: word (x,
  z), bottom, fluid top, fluid material. The fluid's top block is a light
  source when it glows (ADR-117). The client lowers a dug column's ground
  to the bottom on the finest level, its floor showing the filler, and
  fills it with the fluid; the columns beside reach down past it, the
  lake's banks. On coarser levels the top voxel shows the fluid where it
  covers half the footprint's columns (read on a 4 x 4 grid), as the real
  mip rule's view from above; the column keeps its height. A margin's
  column is read from the tile whose features reached it.
- **Format and protocol**: tile format 18 (every preview tile is built
  again); stream protocol 9.
- **Result**: Fabric pack, test world, the lake at -925, 63, 1558 seen
  from -925, 120, 1390 (pitch 19, 1080p): the lava shows orange between
  the crowns by day, glows at midnight with the preview light on, stays
  dark with it off; from 400 blocks (coarse levels) a glow remains. Minute
  lines: 1,744 to 6,147 dug columns per minute of tiles.

## ADR-119 — Shader packs through their DH contract, without Distant Horizons

Status: accepted, 2026-11-08. Details ADR-113 (DH second). Plan item C.1e.

- **Context**: ADR-113 follows a pack's Voxy contract first and DH's for
  packs that ship only DH's. Iris (1.8.8 Fabric, 1.8.14 NeoForge, read
  in the jars the build pins and in its 1.21.1 sources, LGPL) loads every
  pack's `dh_terrain` and `dh_water` sources whether DH is installed or
  not, and its DH path is reachable without DH: `getDHTerrainShader`,
  `TransformPatcher.patchDHTerrain`, `createDHFramebuffer`. Its transform
  adds a `_vert_init()` to the vertex shader that fills globals
  (`_vert_position`, `_vert_color`, `_vert_normal`,
  `_vert_tex_light_coord`, `dhMaterialId`) from DH's vertex attributes,
  called first in `main`. The composite side reads `DHCompat`
  (`dhDepthTex0`/`1`, `dhNearPlane`, `dhFarPlane`, `dhRenderDistance`,
  `dhProjection`), which answers placeholders without DH.
- **Decision**:
  - The contract is chosen when Iris loads the pack (a `@ModifyArg` on the
    `ShaderPack` constructor call in `Iris.loadExternalShaderpack`), from
    the pack's files: `voxy.json` means Voxy's, else `dh_terrain.*` means
    DH's. Only that contract's macro is defined (`VOXY` or
    `DISTANT_HORIZONS`), never both, since packs switch their composites
    on it. `/farfield debug shaderpack auto|voxy|dh` forces one (not
    saved; the pack loads again), to test DH on packs that ship both.
  - The pack's DH programs, as Iris transforms them, run on the LOD quads:
    `_vert_init`'s body is cut and a vertex unit of ours
    (`dh_bridge.vert`) defines it from the quads (the geometry shared with
    `lod.vert` in `lod_geometry.glsl`): positions from the camera with
    `modelOffset` 0, the face color with its biome tint blended at the
    corner and no texture, the normal, the light levels, and DH's material
    class from block tags and sound types (`DhMaterials`, our rules). The
    pack's fragment `main` first calls `farfield_clip()`
    (`dh_bridge.frag`): the preview's fragments where real chunks took
    over, and translucent LODs behind the game's opaque terrain.
  - DH's model, not ours: the LODs are drawn under the game's terrain too
    and do not give way to it, because packs fade their terrain into the
    LODs near the render distance (Complementary's dithered
    `DH_BLENDING`); giving way left that band black. Sections the game
    draws entirely are drawn too.
  - Opaque LODs draw into the pack's `dh_terrain` draw buffers with the
    LODs' own depth (`dhDepthTex1`); the water draws at the game's
    translucent stage after the pack's deferred passes, on the buffers as
    after translucent, cull face off, the pack's blend directives
    (`dhDepthTex0` holds both). Iris's DH uniforms are set as its
    `IrisLodRenderProgram` does, with the LODs' projection; `DHCompat`'s
    getters answer the LODs' values while DH's contract is followed.
  - Left out under DH: textures (the contract has none), plants (a plant
    without its texture is a solid rectangle), the depth pre-pass (the
    pack's vertex shader places the faces, not bit-identical to ours),
    LOD shadows.
- **Result**: Fabric pack, Complementary Reimagined r5.9.3 forced to DH,
  1080p: the far plains and sea shaded by the pack by day and night, the
  game's terrain blending into the LODs, no seam (after the fix above).
  GPU 850 to 910 us per frame against 680 to 730 us through Voxy's
  contract at the same spot.

## ADR-120 — The quad buffer shrinks back after a zoom

Status: accepted, 2026-11-09.

- **Context**: the LOD quads live in one GPU buffer, 64 MB at first,
  doubled when full up to 1 GB, never made smaller. In the user's
  NeoForge pack a spyglass zoom on 2026-11-08 meshed about 18,000
  sections in 20 s and grew it from 64 to 256 MB; 32 MB stayed used after,
  the rest held for the whole session.
- **Decision**: every 60 frames, after the unused sections are evicted, a
  buffer at most a quarter used for 10 s in a row is compacted into a new
  one: the smallest 64 MB times a power of two that holds twice what is
  used (`RangeAllocator.shrunkCapacity`), so it is at most half full and
  the next doubling is not right behind. The residents' quads are copied
  on the GPU (`glCopyNamedBufferSubData`) one after another, and each
  section's record gets its new start; draw commands address quads from
  that start, so they are unchanged. The old buffer is deleted. One `info`
  line per compaction.
- **Why these bounds**: a quarter with a target of twice the use leaves a
  factor of two on both sides, so growth and shrinking cannot alternate
  on a steady view; 10 s is the unused-section eviction delay, so a zoom
  shrinks once its sections are gone. Never below the first 64 MB.

## ADR-121 — The player chooses the preview's trees, plants and other features

Status: accepted, 2026-11-09. Plan item D.3.

- **Context**: the preview grows the world's own features (ADR-079) and
  plants (ADR-060, ADR-105); the user wanted a way to switch off what
  bothers them, per kind. The tiles keep the features as blocks in runs,
  with no kind; plants and villages are stored apart.
- **Decision**:
  - Three client settings, on by default: trees, plants, rocks and others
    (`preview_trees`, `preview_plants`, `preview_others` in
    `farfield-client.properties`; the Preview tab; `/farfield preview
    trees|plants|others [on|off]`). The preview only: real terrain keeps
    what it has.
  - Applied when the client meshes the preview (`PreviewVoxels.Shown`): no
    tile format or protocol change, nothing for a server to rebuild. A
    change meshes the resident preview again, as the preview light does.
  - A feature block's kind comes from its block, by tags, not by mod:
    trees are logs and stems, leaves, wart blocks, shroomlights, huge
    mushroom blocks, mangrove roots and bee nests (`TreeMaterials`);
    everything else is "others", and so are villages. Plants are the
    plants without collision on the ground and kelp and seagrass.
  - Snow and ice laid on top of a feature (the freeze feature: snow layers
    on crowns) follow the run they touch below; on no run they always
    show. Without it, hidden trees left floating snow crowns and hidden
    rocks took the snow off the trees (seen in a run, 2026-11-09).
  - A light source shows with the run holding it; one in no run (a dug
    lake's lava) always does.
- **Not done**: a mod's tree whose logs or leaves carry neither tag counts
  as "others".

## ADR-122 — The test harness leaves Farfield: Rehearsal

Status: accepted, 2026-11-09. Plan item F.1. Moves the agent inbox of
ADR-095, the window handling of ADR-096 and the flight replays of ADR-099
out of Farfield.

- **Context**: the test harness lived in Farfield's jar (`AgentClient`,
  `AgentWindow`, `core.agent`), so a run without Farfield (a memory or
  cost baseline, 2026-11-08) had no inbox and no window handling, and the
  user's other mods could not use it. The user's older `mc-test-harness`
  (NeoForge only: JSON scenarios, frame time measures, shader pack
  switches, screenshot comparison) overlapped it.
- **Decision**:
  - A mod of its own, **Rehearsal** (the user's pick of name; repository
    `rehearsal`, private but kept to a public repository's rules, LGPL-3.0,
    NeoForge and Fabric, mod id `rehearsal`), replacing both harnesses: the
    command inbox and its verbs, windows out of the way, flights recorded
    and replayed, plus `measure`, `shader`, `world` and JSON scenarios read
    at launch, both formats running as the same commands (the user's pick).
    Turned on by `-Drehearsal=true` or `-Drehearsal.scenario`; inert
    otherwise.
  - Rehearsal never names Farfield. A mod under test plugs in through one
    class of its own named by `-Drehearsal.extensions`, whose methods
    (`state`, `quiet`, `run`) Rehearsal calls by name with JDK types only,
    so Farfield neither depends on Rehearsal nor ships test code beyond
    that class (`FarfieldRehearsal`: the renderer's counters in `state`,
    `wait stable` waiting for the LODs, the verbs `frames` and `settings`).
  - Farfield keeps what a player uses: `/farfieldclient record` and its
    flight files (Rehearsal reads them), the frame probe. Its dev runs take
    Rehearsal's jar from the checkout named by `rehearsal.dir` in
    `local.properties`; `dev/agent/` became `dev/rehearsal/`, with
    `fabric-pack.py` and `run-commands.sh` calling Rehearsal's scripts.
- **Changes for a test**: the inbox is `<game dir>/rehearsal/` (was
  `farfield-agent/`), flights to replay go to `rehearsal/flights/`, the log
  line to wait for is `Rehearsal inbox on`, and `wait stable` also waits for
  the game's own chunks to be built.

## ADR-123 — The preview is pregenerated while the server is free

Status: accepted, 2026-11-09. Plan item G.1.

- **Context**: a server builds the preview around each player once they
  are there (B.3): the first player after a start, or in a new area, waits
  for it (1 to 2 min for the 4,096 blocks around them in the user's pack).
  The user: build it ahead, around the spawn even with nobody online, and
  in any area an operator names, "un peu comme on lancerait un Chunky la
  nuit".
- **Decision** (the user's picks in a Q&A):
  - Tasks: the tiles within a radius of a point, nearest the point first,
    built at the finest grid whatever their distance (a player coming near
    builds nothing again; the grid only changes the heights stage, under
    10 % of a tile with features). Radius up to 16,384 blocks, past the
    4,096 players see today, for the distances to come (E.1); the tiles
    beyond wait on disk.
  - A dedicated server makes the spawn's task at start,
    `preview_spawn_radius` blocks around the world's spawn (default 4,096,
    0 off) in `farfield-server.properties`; a wider radius or a moved spawn
    runs it again, an operator's cancel holds.
  - `/farfield pregen start <x> <z> <radius> [dimension]`, `pregen spawn
    [radius]`, `pause|resume|cancel [id|all]`, `list` (each task's tiles
    built). Operators only, as the other server commands.
  - Saved in the world (`farfield-pregen.txt`: id, dimension, center,
    radius, state) and resumed after a restart; tiles already built are
    skipped, so progress is never saved.
  - `pregen_when_players`: `pause` (default) holds every task while a
    player is online, `run` keeps them going in the preview threads the
    players' own tiles leave free. The players' preview always comes first.
  - One task at a time per dimension, in their order. One log line at a
    task's start, end and every minute (tiles built, seconds a tile, time
    left), and when players hold or free them.
  - Amended the same day (the user, after a `resume` that did nothing
    while they were online): an operator's `resume`, or `start` while
    players are online, forces that task for the session, with half the
    preview's queue kept for it; a restart goes back to the setting.
- **Later** (the user): the LODs of a world that lived without Farfield
  imported at start the same way, unattended; to study first (region
  files, the import's checkpoints).

## ADR-124 — A dedicated server imports at start the regions its LODs never saw

Status: accepted, 2026-11-09. Plan item G.1b; study in
`docs/analysis/auto-import.md`.

- **Context**: a world that lived without Farfield (installed late,
  removed for a while, edited outside the game) has region files the LOD
  store never saw; an operator had to run `/farfield import` per
  dimension. The user: the server should do it at start, as it pregenerates
  the preview (ADR-123).
- **Decision** (the user's picks):
  - On a dedicated server, at the first tick, every dimension with region
    files is planned: never imported whole (no `import.complete` beside the
    store's checkpoint) reads every region; after a clean stop, only the
    regions modified after it (plus 5 s of slack) and before this server
    started, changed while Farfield was away (the home server's first check
    read again the spawn's region, saved by the start itself); after a crash or a cut import, every region, the checkpoint
    skipping the unchanged ones (`StartImport`, unit-tested). Regions
    nearest the spawn first (scaled to the dimension), the overworld first,
    one dimension at a time, half the processors.
  - The stop mark `farfield-stop.txt` in the world: `running <time>` at
    start, `stopped <time>` once the server has stopped and saved its
    regions (the final save comes after the stopping event: a mark written
    there made the regions saved at stop look changed), at a clean stop
    with nothing left to import.
  - `import_on_start` in `farfield-server.properties`, on by default; the
    pregeneration's player rule holds it (`pregen_when_players`);
    `/farfield import pause` holds it, `import resume` runs it with players
    online until it ends; `import status` lists what waits.
  - With the pregeneration, the user's order: while an import runs or
    waits, tasks build within 1,024 blocks of their center only (what a
    player joining early sees), then the import ends, then they build out
    to their radius.

## ADR-125 — The preview's stand-in chunks made cheaper

Status: accepted, 2026-11-10. Step 2 of `docs/analysis/preview-coarse-to-fine.md`.

- **Context**: measured on the NeoForge dev server and the user's pack
  server, the stand-in chunks and their surface rules took two thirds of a
  vanilla tile and 37 % of a pack tile; a profile (JFR, six far tiles)
  put a third of a tile in `SurfaceSystem.buildSurface`, which walks every
  block of every column down to the world's bottom, and a tenth in
  `Heightmap.primeHeightmaps`, which scans every column from the top.
- **Decision**: the stand-in the surface rules run on (`rulesChunk`) goes
  down to 64 blocks under its lowest surface only; its 240 columns no rule
  is read from hold one block at their top, for the slope; it carries no
  biomes (the rules ask the tile's quart biomes) and its heightmaps are set
  from the heights it was laid from. It stands at the noise status, where
  the game runs its surface rules: there a block set updates the world
  generation heightmaps. The features' stand-in (`chunk`) sets its six
  heightmaps from the columns it lays, each block state asked the
  heightmap's own test, instead of priming them.
- **Result** (dev server, vanilla, the same six far tiles and the spawn's
  228 tiles rebuilt from nothing, runs 7 minutes apart): a far tile 3.1 s
  to 2.2 s on average (-30 %), the stand-ins 1.9 s to 0.9 s, the surface
  rules 1.3 s to 0.5 s; the spawn's 228 tiles in 1.6 min instead of
  2.5 min. Tiles: the heights, the plants and the features unchanged (two
  builds of the same code already differ on 41 of 234 tiles by a few
  feature columns, a race between threads not looked at); the cells of the
  six tiles of eroded badlands differ, 2,413 cells from stone to
  terracotta. The pillars vanilla raises there (`erodedBadlandsExtension`)
  never updated the old stand-in's heightmaps, at the carvers status, so
  the rules started under them and left their stone; at the noise status
  they rule the pillars' tops, as the game does. Against really generated
  chunks over 10 biomes (`/farfield spike surface`), the ruled tops are
  right as often as before, column for column. Not measured in the pack.

## ADR-126 — The preview built as a pyramid, coarse first, with a canopy far away

Status: accepted, 2026-11-10. Step 3 of `docs/analysis/preview-coarse-to-fine.md`;
amends ADR-039 (one kind of tile), ADR-079 (features in every tile) and
ADR-123 (the pregeneration's order).

- **Context**: every tile within 4,096 blocks cost a full level-0 tile
  with its features (2 to 9 s, 236 tiles around a player), whatever the
  detail it is drawn at. In the user's pack the vegetation alone is 55 %
  of a tile after ADR-125. The user (2026-11-10): coarse levels first,
  real features to 1,250 blocks as a setting, a threads setting for the
  pregeneration with nobody online, planned for the world border.
- **Decision**:
  - Tiles have a level (`PreviewTile.level`, format 19): a level-L tile
    covers `512 << L` blocks with the same 129 x 129 samples, cells and
    chunk entries. The server builds level 2 over the drawn range, level 1
    within 2,048 blocks, level 0 within `preview_features_distance`
    (default 1,250, 0 to 4,096), the coarsest first over the whole range,
    then each finer one, nearest and in front first (`PreviewPyramid`).
    The far grid of ADR-038's tiles (8 or 16 blocks) is gone: level 1 and 2
    are those grids.
  - The store keeps one folder per level (`preview/L<level>/`); readers see
    level-0 views only: the stored level-0 tile, else the finest coarser
    tile over the place cut to it (`PreviewTile.expand`), whose canopy
    becomes feature runs. View listeners hear the places whose view
    changed; tile listeners every tile written. Tiles of the old layout are
    deleted at open.
  - A coarse tile carries no features: per cell a canopy (top above the
    ground, thickness, material, snow), per chunk plants, and its ground,
    all from a profile per biome (`PreviewProfiles`) measured from the
    level-0 tiles whose features grew: the share of 2-block columns the
    features top, their mean top and thickness, the most common top
    material, the snowy share, the plants per chunk, the most common top
    and filler of the rules' cells under the sea, on flat and on steep
    land. A cell takes its biome's canopy where a hash of its place falls
    under the biome's cover. A biome not measured yet is sampled first: 4
    x 4 chunks decorated in the stand-in world where it lies (twice at
    most a session). No list of mods or features.
  - A level-0 tile is written twice: its terrain (heights, the rules'
    ground, villages, the profiles' canopy and plants, `complete` false),
    then with its features. A stored tile not complete is built again.
  - The pregeneration builds its pyramid first, then the level-0 tiles
    (`PregenTasks.pyramid`); `pregen_threads` (default auto: the preview's
    threads) sizes the pool while it runs with nobody online.
  - Stream protocol 10: tile keys carry the level
    (`PreviewStore.key(level, x, z)`); clients ask every level, coarsest
    first.
- **Less faithful**: beyond the features' distance no tree stands at its
  place, a biome's density is its mean, villages, lakes the features dig,
  plants under the sea and the features' light sources are left out; a
  coarse tile's ground is its biome's most common, not the rules' per cell
  (badlands bands, a biome's mix of tops); the canopy is one material and
  no trunk. The real trees replace the canopy when the player comes within
  the features' distance.

## ADR-127 — The preview built by quarters, in rings from the player

Status: accepted, 2026-11-10. Amends ADR-126 (whole tiles, coarsest level
first over the whole range, a level-0 tile written twice).

- **Context**: in the user's pack after ADR-126 (2026-11-10, server log): 71
  tiles after joining, in front at 72.8 s, all at 101 s; a level-2 tile is
  2,048 blocks a side and came in at once, "en forme de carré sur le côté
  gauche de mon champ de vision mais le côté droite n'est arrivé que plus
  tard"; 283 biomes sampled inline in the first minute made a coarse tile
  2.8 s instead of about 1. The user asked for a disc growing from the
  player, as vanilla's generation shows, with pieces sized by distance, as
  the real LODs' sections already are (32 voxels a side at every level,
  asked nearest first).
- **Decision**:
  - A tile is built a quarter at a time (tile format 20,
    `PreviewTile.quarters()`): 64 samples a side, 256 blocks at level 0,
    512 at level 1, 1,024 at level 2. A level-0 quarter computes its samples
    and the surface rules' ground a chunk around it too, where its features
    spill; features a neighbor quarter spilled are merged, not replaced
    (`mergeFeatureColumn`, `addLights`, `addPits`). One quarter of a tile
    is in flight at a time. The level-0 terrain pass of ADR-126 is gone: a
    level-0 quarter is written once, with its features.
  - The store shows each quarter of a level-0 view from the finest tile
    with it built (`PreviewStore.read`, `summary`); a view exists once all
    four quarters have one. A write names the quarters it changed, and only
    the views under them are heard.
  - Order: by distance alone, a finer level `PreviewPyramid.LEVEL_LAG`
    (1,024) blocks behind the coarser one (`PreviewPyramid.order`), so a
    coarse disc grows from the player and the detail follows; the stream
    client asks tiles in the same order.
  - Biome samples leave the tile's path: a coarse quarter with a biome not
    measured yet is written without that canopy, incomplete, and the sample
    goes to a queue that gets half the preview's threads first; the quarter
    is built again once its biomes are measured.
- **Front priority or pure circle** (the user asked to measure both and to
  keep the pure circle unless the front one is much faster): NeoForge dev
  client, single player, the same three never generated spots (6000, 0;
  -6000, 6000; 0, -9000), facing east, preview deleted before each run, a
  temporary `-Dfarfield.previewFront` switch (removed). Warm spot B, both
  runs: in front 28.9 s with the front priority, 28.0 s without; within
  1,024 blocks 28.4 s and 20.5 s; all built 32.9 s and 28.0 s. The other
  spots compare a cold join with a warm teleport and say nothing. In both,
  the 6-second shots show the whole view to the horizon. No gain from the
  front priority: the pure circle is kept. One run each: noise not
  measured.

## ADR-128 — The coarse disc keeps its share of the preview's threads

Status: accepted, 2026-11-10. Amends ADR-127 (one queue for every level).

- **Context**: the user, in the pack after ADR-127: "la preview se génère
  en grossier, puis se stoppe, j'ai l'impression que c'est pour laisser les
  niveaux plus fin se générer, puis les grossier reprennent, puis se
  restoppent". On one queue ordered by distance, a level-0 quarter at d
  ranks with a coarse one at d + 2,048 blocks; level-0 quarters take 2 to
  3 s in the pack against about 0.2 s for a coarse one, so whenever the
  near detail's turn came it held every thread and the disc stood still.
- **Decision**: while coarse quarters of the disc remain and level 0 has
  quarters too, level 0 holds at most half the threads in flight (queue
  included) and the coarse levels with the biomes' samples the rest. Once
  the disc is whole, level 0 is held back no more: the samples and the
  canopies waiting for them keep only what it leaves. The fill line gives
  `coarse disc whole at`.
- **Measured** (NeoForge dev client, the route of ADR-127, preview deleted
  before each run, a temporary switch since removed; one run each):

  | | One queue | Shared, first try | Shared |
  |---|---|---|---|
  | Coarse disc whole, spots A / B | 23.0 / 24.5 s | 10.5 / 11.0 s | 10.0 / 10.5 s |
  | Within 1,024 blocks, A / B | 18.5 / 18.5 s | 19.5 / 24.0 s | 18.0 / 18.0 s |
  | All built, A / B | 23.0 / 24.5 s | 23.5 / 31.0 s | 21.5 / 22.0 s |

  The first try held level 0 back while samples or canopies waited, after
  the disc was whole: the detail then came later. Not measured in the
  pack, where level 0 is ten times slower than in dev.

## ADR-129 — The server's own preview threads setting

Status: accepted, 2026-11-10.

- **Context**: the preview's threads came from the client setting
  `preview_threads`, which a dedicated server does not have: it always ran
  on auto (one thread per three logical processors, 1 to 6; 5 on the
  user's 16-core server, 3 while it takes in new chunks). `pregen_threads`
  (ADR-126) covers the pregeneration with nobody online only. The user: let
  the server's admin choose more threads for the preview when the server is
  not busy.
- **Decision**: `preview_threads` in `farfield-server.properties`, auto by
  default (the former behavior) or 1 to 16, used by the preview around
  players on any server, an integrated one included, over the client
  setting. Half of them still stand aside while the server takes in newly
  generated chunks (ADR-084). Logged once: `Noise preview threads around
  players: N (...)`. The file's comment warns that more threads take cores
  from the game's own chunk generation and tick (Linux ignores Java thread
  priorities, measured 2026-10-28).
- **Checked**: the dev server with `preview_threads=7` logged `Noise preview
  threads around players: 7 (preview_threads=7 in
  farfield-server.properties)` and sized its pool to 7. The gain in the
  pack is not measured.

## ADR-130 — The biome profiles kept in the world

Status: accepted, 2026-11-11. Amends ADR-126 (profiles kept for the
server's session).

- **Context**: after each start the server sampled every biome again (283 in
  the user's pack in the first minute, on half the preview's threads). The
  profiles live on the server only: clients get finished tiles, so every
  client already shares one server's samples; what was lost was the server's
  own memory across restarts. The user asked whether the server could
  sample once for all its clients: it does; the fix is to keep the samples.
- **Decision**: `profiles.bin` beside the tiles (`<world>/farfield/preview`
  of each dimension): written every minute when it changed and at stop,
  after the key tables its material and biome ids refer to (ADR-080), read
  when the dimension's preview opens. A stamp names what the profiles were
  measured with: the features left out (`preview_feature_exclude`), the
  features setting, and the generator's biomes (their count and a hash of
  their names); another stamp drops the file and measures again. Logged at
  open: `N biome profiles read from profiles.bin`, or why none were.
- **Checked**: NeoForge dev server, two starts: the first logged `no biome
  profiles yet`, wrote 2,035 bytes; the second `8 biome profiles read from
  profiles.bin`. A mod updated without a change of biomes keeps its old
  profiles; the level-0 quarters built near players go on adding to them.

## ADR-131 — A cost guard for the preview's features

Status: accepted, 2026-11-11.

- **Context**: the tile spike now splits feature time by what each feature
  set (`FeatureCosts`). 16 tiles the user measured at random in the pack
  (2026-11-11): 7.1 s a tile on average (4.8 to 9.5), features 4.9 s;
  of 66.5 s of measured feature time, `supplementaries:shore_barnacles`
  alone 32.2 s (48 %, in 11 of the 16 tiles, up to 4.1 s in one), plants
  only 4 %, trees 9 %, features that set nothing 11 %, features that set
  blocks only under the ground the preview keeps 3 % (`amethyst_geode`,
  `glow_lichen`). Skipping the plants (the option studied) would gain
  little; one costly feature that leaves almost nothing in sight would gain
  half. The user's rule (ADR-079): classes of features, never a list of
  mods.
- **Decision**: `FeatureBudget` measures, per placed feature and biome of
  the chunk, its time in the stand-in world (the stand-in chunks it made
  meanwhile left out) and the blocks it set that the preview keeps (drawn by
  the LODs, above the ground or in the top 8 blocks a lake digs). After 64
  chunks of a biome, a feature costing at least 0.5 ms a chunk and keeping
  fewer than 4 blocks per millisecond is left out in that biome for the
  server's session, logged once: `Noise preview: feature <id> left out of
  the preview in biome <id> for its cost: ...`. Per biome because a feature
  may do nothing where it first ran and matter elsewhere (a check with a
  low threshold left out `freeze_top_layer` in a warm area, the feature
  that lays the snow of cold biomes). The minute line counts the features
  left out. `preview_feature_exclude` still leaves out features by id.
- **Checked**: dev server with the threshold lowered to 0.1 ms (a temporary
  switch, removed): `lake_lava_underground`, `amethyst_geode`,
  `glow_lichen` left out with 0 kept blocks; that check also showed the
  need for the per-biome rule. Not run in the pack at the real threshold:
  whether the barnacles fall under it depends on how many blocks they set.

## ADR-132 — The cost guard's findings kept, and re-checked

Status: accepted, 2026-11-11. Amends ADR-131 (findings for the session,
never looked at again).

- **Context**: in the pack the guard left out `shore_barnacles` and
  `amethyst_geode` in two ocean biomes (0 kept blocks) and the tile at
  200,000, 200,000 went from 8.3 to 4.0 s. The user asked to keep what it
  found across restarts. Kept for good, a feature left out on
  unrepresentative first chunks, or made cheaper or visible by a mod's
  update, would stay out for good.
- **Decision**: `feature-costs.bin` beside `profiles.bin`: the features
  left out per biome, by name and biome id, with their figures, written
  with the profiles (every minute when changed, at stop) under the same
  stamp (ADR-130), read when the preview opens; a name no feature has any
  more is skipped. A feature left out still runs in one chunk in 64 of its
  biome, so its figures stay current; it comes back when it no longer meets
  the rule with a 25 % margin (`Noise preview: feature <id> back in the
  preview in biome <id>, its cost no longer too high: ...`): without the
  margin a feature at the threshold went out and in at every re-check.
- **Checked**: dev server, threshold lowered (a temporary switch, removed):
  4 findings written (271 bytes), the next start logged `4 features left out
  for their cost read from feature-costs.bin`; a feature at the threshold
  flipped at its re-check, which led to the margin. Not run in the pack.

## ADR-133 — The preview's heights searched column by column from vanilla's estimate, without caves

Status: accepted, 2026-11-11. Amends ADR-038 and ADR-057 (the search from
the top, then from a neighbor's height). Step 2 of
`docs/analysis/preview-to-the-border.md`, an idea taken from the SeedGen
mods and adapted.

- **Context**: each sample was searched from its neighbor's height on the
  full density: once a sample fell into a cave or under an overhang the
  next ones started there, so 1 to 2 % of the heights were tens of blocks
  low (pits), worse with the spacing (in the pack, beyond 256 blocks a
  third to a half of the checked samples off by more than 8 blocks). The
  search from the top is right but costs three to five times more. The
  border needs coarse tiles whose samples are kilometres apart, where a
  neighbor tells nothing.
- **Decision**: each sample on its own. Vanilla's preliminary surface
  level (`NoiseChunk`'s: the highest cell where the density without
  jaggedness exceeds 0.390625, searched from the previous sample's, as that
  density has no caves); from two cells below it, down while free to solid
  ground, then up by cell height while solid, bisected; where ground stands
  4, 8, 16, 24 or 32 blocks above the result (a noodle cave under the
  surface, a ledge over a gap), the climb goes on from there. All of it on
  the router's density without its cave branch (`UncutDensity`: a
  `range_choice` whose in-range branch is `min(a, b)` with the choice's
  input in only one of `a`, `b` is replaced by that one; vanilla's
  `min(sloped_cheese, entrances)` and Terralith's
  `min(max(sloped_cheese + beardifier, ...), entrances)` alike; package-
  private records matched by the shape of their components, named
  references unwrapped). Then the full density at the result: where a cave
  opens there, down on it to the ground and the same climb, below the
  first result. Tile format 21: tiles are built again. The old search
  stays as the heights spike's reference.
- **Measured** (`/farfield spike heights at`, 129 x 129 samples, seven
  spacings, against the generator's `getBaseHeight`): dev, 25 to 28 us a
  sample, mean error 2.2 to 5.1 blocks (the neighbor's 23 to 38 us, 5.4 to
  27.2; the top's 76 to 92 us, 2.0 to 5.3); the user's pack, 27 to 42 us,
  1.3 to 3.4 (21 to 62 us, 3.8 to 34.1; 162 to 189 us, 1.3 to 2.6). Left:
  ledges more than 32 blocks above a gap, mostly over the sea.
- **Checked**: NeoForge dev server, `farfield pregen start 16 16 4096`: 312
  tiles built again in 2.6 min, no error; a far tile 2.4 s (heights 0.54 s).
  `:neoforge` and `:fabric` compile, `:core:test` passes. Not seen in a
  client; a data pack that builds its caves another way keeps the full
  density (the spike logs how many branches were cut).

## ADR-134 — The preview's surface rules run column by column

Status: accepted, 2026-11-11. Amends ADR-101 and ADR-125 (the rules run by
`buildSurface` on a stand-in chunk per chunk of a tile). Step 3 of
`docs/analysis/preview-to-the-border.md`, another way than the study's.

- **Context**: in the user's pack the ground took 1.2 to 1.5 s of a 3.7 to
  4.3 s level-0 tile (31 to 36 %). Timed in dev, a quarter's ground was
  mostly `buildSurface` (115 to 230 ms: it builds the rule tree again for
  every chunk and walks every block of every column) and the stand-in
  chunks it runs on (39 to 67 ms), for one top and one filler per 4-block
  cell. The study proposed compiling the rules into an evaluator of our own;
  that would have to follow every mod's rule types.
- **Decision**: the generator's own rule objects, evaluated on the one
  column a cell keeps (`SurfaceColumns`): one `SurfaceRules.Context` and
  one rule tree per tile, the generator's `surfaceRule()` (TerraBlender's
  namespaced rules included); per cell, the context's column and block
  updates as `buildSurface` makes them (stone depth above 1 then 2, the
  stone below down to the stand-ins' old bottom, the sea above lower ground)
  and the rule's `tryApply` for the top and the block under it, down past a
  fluid or air a rule sets at the top, as the heightmap the stand-ins were
  read by did. The slope reads a host chunk's world generation heightmap,
  set from each chunk's heights; the eroded badlands' pillars run on the
  column first, through vanilla's own method. Context, updates, `tryApply`
  and the pillars are not public: found by the shape of their parameters
  (every mapping). Mods' conditions read the same context (Lithostitched's
  slope reads the heightmap at local coordinates). When a piece is missing
  or a rule throws, the stand-in chunks lay the ground as before (logged
  once); `Noise preview of <dim>: the surface rules run column by column
  (ADR-134)` once a dimension when they do.
- **Checked**: the tile spike now lays each chunk both ways and compares:
  NeoForge dev server, three tiles (20,000, 20,000; 35,000, 12,000;
  200,000, 200,000), 0 of 4,624 cells differ in each, the columns 6 to 25
  ms a quarter against 150 to 290 ms for the stand-ins' rules and chunks;
  Fabric dev server, one tile, 0 of 4,624, 33 ms against 499 ms. The
  spawn's 312 tiles built again in 1.6 min (2.6 min with ADR-133 alone).
  Tile format unchanged: the cells are the same. Not run in the pack.

## ADR-135 — Tile levels 3 to 5, with the ground only, from the surface rules

Status: accepted, 2026-11-11. Amends ADR-126 (the pyramid's levels 0 to
2, coarse tiles from the profiles). Lot E.3a of milestone 2, the first of
step 5 of `docs/analysis/preview-to-the-border.md` ("go étape 5").

- **Context**: the preview must reach the world border (E.3). A coarse
  tile took its ground, plants and canopy from the biome profiles, and a
  biome not measured yet held the quarter back until a sample of real
  features ran (1.8 s of a 2.8 s coarse tile in the pack, ADR-126). From
  32-block voxels up a tree is not drawn anyway (the study's idea 2), and
  ADR-134 made the surface rules cheap enough to run on every cell.
- **Decision**: `PreviewPyramid.LEVELS` 3 to 6; from `GROUND_ONLY` (level
  3, 32-block cells) a tile holds the ground only: its heights, the
  generator's surface rules on one column a cell at its center
  (`CoarseGround`, through ADR-134's `SurfaceColumns`; the slope's
  heightmap laid from the tile's samples interpolated over the cell; one
  biome sample a cell, no zoom), the sea, ice and icebergs; no plants, no
  canopy, no biome sample. The snow the rules do not lay is decided at
  the cell's center by its own biome at its interpolated height (by the
  coarse chunk's biome at the highest corner, a forest at a snow border
  came out snowy: 44 % of its tops matched level 0's at level 5, 63 %
  after). The range stays 4,096 blocks until E.3b: levels 3 to 5 cover it
  in a few tiles, each level's range is `min(RANGE, 1024 << level)`. Tile
  format 22; protocol 11 (formats 20 and 21 had kept protocol 10, so a
  client of one declined the other's tiles). Levels 1 and 2 keep the
  profiles. Rules that cannot run column by column fall back on the guess
  (logged once); `Noise preview of <dim>: tiles of level 3 and up hold
  the ground only, from the surface rules (E.3a)` once a dimension when
  they run. A spike, `farfield spike coarse <level> at X Z`, builds a
  coarse tile and compares its cells' tops with the level-0 tile stored
  there (center against center) and with the guess.
- **Checked** (NeoForge dev server): a coarse tile of level 3, 4 or 5 in
  0.69 to 0.86 s (heights about 130 ms a quarter, the rules' ground 44 to
  75 ms), against 0.52 to 0.56 s for a level-2 tile with the profiles.
  Tops matching level 0's at three places (forest at 5,888, 160; snowy
  taiga at 3,050, -170; frozen ocean shore at 2,394, -162): 58 to 83 % at
  levels 3 to 5 against 76 to 86 % for level 2's profiles; most of the
  rest is dirt that level 0's trees leave on their ground, which no coarse
  level grows. The spawn's pregeneration to 4,096 blocks: 328 tiles in 1.6
  min (312 tiles with three levels, 1.6 min, ADR-134); levels 5, 4 and 3
  whole 2.5 to 2.7 s after the start, level 2 at 6.6 s, level 1 at 22.5 s,
  level 0 at 98 s. Not run in a client or in the pack.

## ADR-136 — The LODs and the preview to 32,768 blocks

Status: accepted, 2026-11-11. Amends ADR-034 (the fog distance, 4,096 at
most) and ADR-126 (the preview within a fixed 4,096 blocks). Lot E.3b of
milestone 2 (also plan item E.1).

- **Context**: ADR-135 built tile levels 3 to 5, which reach 32,768 blocks,
  but the renderer, the fog setting and the preview's schedule stopped at
  4,096. The preview's renderer layer drew levels 0 to 4 only, each section
  from level-0 views cut out of the tiles: at draw level 7 a section spans
  64 tiles, whose views (4 KB of summary, about 300 KB once cut) and real
  masks (8 KB) would have cost hundreds of MB to 32,768 blocks.
- **Decision**:
  - The fog distance stays the LODs' distance (nothing is drawn beyond
    it, its tooltip said so), 256 to 32,768 blocks (`MAX_FOG_DISTANCE`),
    4,096 by default (`DEFAULT_DRAW_DISTANCE`); off draws to 4,096 without
    fog, as before. The slider goes by 128 blocks to 4,096, then by 1,024.
    `LodRenderer.MAX_DISTANCE` follows the maximum; the LODs' own fallback
    fog follows the selection's distance.
  - The preview is built to each player's draw distance
    (`PreviewPyramid.range(level, features, distance)`, `MAX_RANGE`
    32,768): in single player the host's own setting, as is; on a server
    the distance in the client's hint (protocol 11, not released yet, gains
    it), at most `streaming_radius`; 4,096 before a hint. Level L's tiles
    within `1024 << L` blocks, the coarsest over the whole distance. The
    client asks tiles within its own distance too.
  - The preview layer draws levels 0 to 7 (`PreviewLayer.LEVELS`; preview
    keys add 8 to 4 bits of level, so 7 is the last without new keys). A
    far section (draw level 5 and up) reads the stored coarse tile of level
    `drawLevel - 2` or coarser as written (`PreviewStore.coarseSource`), not
    level-0 views: `PreviewVoxels.buildFar` scales each tile's samples and
    cells by its level, and lays the ground, sea and ice only (no lakes,
    trees, plants or block light). Its existence comes from that tile's
    summary; real chunks are not looked at for it. A tile without real data
    takes one shared empty mask. The coarse tiles kept decoded go from 16 to
    64. A far section is meshed again when any tile under it changed.
  - The level colors gain purple (32), pink (64) and white (128 blocks).
- **Checked** (dev clients, `farfield-test`, from 48, 330, 32): single
  player, the integrated server built every tile within 32,768 blocks (`0
  left within 32768 blocks`); level colors show levels 5, 6 and 7 out to
  the horizon, where at 4,096 the terrain stops in the fog. 329 sections
  drawn and 10 MB of quads against 109 and 5 MB, about 2.0 against 1.5 ms
  of GPU and 200 against 140 us on the render thread a frame, 118 fps
  both. A NeoForge client asking 32,768 from a Fabric dev server with
  `streaming_radius=16384`: the server built to 16,384 (`left within 16384
  blocks`), the client drew its levels 5 to 7 from the streamed tiles. Not
  run in the pack. Left: real LODs above level 4 (E.3c: explored land far
  away is drawn at level 4); a coarse tile written where a finer one is
  already the finest source tells no view listener, so a far section
  reading it is not meshed again (the coarsest are built first, so not met
  in these runs).

## ADR-137 — Real LODs to level 7, built once from level 4

Status: accepted, 2026-11-11. Amends ADR-008 (levels 0 to 4). Lot E.3c of
milestone 2.

- **Context**: since ADR-136 the LODs are drawn to 32,768 blocks, the
  preview at levels to 7, but the explored land stopped at level 4
  (16-block voxels): far away it was drawn finer than the preview around
  it, and the real selector visited every level-4 section of the distance
  (16,384 columns to 32,768 blocks).
- **Decision**: `LodWorld.LEVELS` 5 to 8, real levels 0 to 7 (the
  preview's keys keep the 8 levels above in `LodKey`'s 4 bits). The mip
  rules are unchanged; a store of fewer levels builds the levels above its
  top from it, once, as a rebuild (a new `mips.levels` marker, absent
  before: 5), the levels under it untouched: `MIPS_VERSION` stays, which
  would have rebuilt every level from level 0. Log `LOD store of <dim>:
  building its coarse levels with the current mip rules, up to level 7
  (once, N sections queued)`. A mirror builds none (ADR-083): the server's
  come. The server pushes level 7 at any distance and the mirror fetches
  it in the background, as level 4 before. `rebuild status` lists every
  level.
- **Checked**: a unit test (a store of five levels builds levels 5 to 7
  from its level 4, the levels under it not queued, the marker written,
  nothing at the next open). NeoForge dev client, `farfield-test`: 82
  sections queued and built in under a second at open; from 20,048, 400,
  32 facing the spawn with the preview off and the level colors on, the
  explored land around the spawn shows white (level 7). Not run in the
  pack, where the server's store builds them once after the deploy.

## ADR-138 — Keys of five level bits, sixteen levels, the preview to the world border

Status: accepted, 2026-11-11. Amends ADR-136 and ADR-137 (draw levels and
real levels 0 to 7, 32,768 blocks). Lot E.3d of milestone 2.

- **Context**: past 32,768 blocks the sections must grow: a selection
  visits every top-level section of the distance, 214 million of 4,096
  blocks to the border, 3,600 of a million blocks. `LodKey` held 4 bits of
  level, half of them taken by the preview's keys (`KEY_LEVEL_OFFSET` 8).
- **Decision**:
  - `LodKey`: 5 bits of level, 24 of x and z, 11 of y (±1,023 sections; a
    world is at most 127 level-0 sections high). Real levels 0 to 15
    (`LodWorld.LEVELS` 16, sections up to a million blocks, voxels of
    32,768), preview keys 16 levels above (`KEY_LEVEL_OFFSET` 16,
    `PreviewLayer.LEVELS` 16). Stored records are keyed by packed keys: a
    section store without `sections/keys.version` rewrites each region
    file's records under the new keys at open (`LogStore.rekey`, as a
    compaction; `LodKey.fromLayout1`), once, logged (`N region files
    converted to the keys of ADR-138, once`). A mirror's versions file is
    renamed (`versions2.bin`): it fetches its sections again once. The
    `sections/L8` cleanup of ADR-038's preview runs only in a store of the
    old keys: since, L8 is the real level 8. Levels 8 to 15 are built from
    level 7 once (ADR-137's marker).
  - The preview: tile levels 0 to 15 (`PreviewPyramid.LEVELS`), the
    coarsest a tile of 16.8 million blocks; `MAX_RANGE` and the fog's
    maximum 2^25 blocks (33,554,432), past the border from anywhere; the
    fog slider doubles from 32,768. Quarters wholly outside the world
    border are not built.
  - Found at the border and fixed: a write of a level-L tile walked its
    (2^L)^2 level-0 places to clear caches and tell the view listeners (a
    billion at level 15: the client hung, then ran out of heap); above
    level 5 only the places read are walked, and the far sections hear the
    coarse tiles' raw keys. Cutting a coarse tile into a view overflowed an
    int from level 10 (its interpolation's area 2^34 at level 15: a
    division by zero after a teleport). The renderer kept per section the
    chunk columns it draws, `(2 << level)^2` bits, for the hole detector:
    none above level 7. The frustum's far plane at 67 million blocks
    against a near plane of 1 was lost in float and culled every section:
    the near plane is now at least far / 4,000,000. A far section's tile
    cache no longer spans its area's tiles (2,048 a side at level 15).
- **Checked**: unit tests (keys of the old layout converted, a store
  converted at open and read, a level-15 tile cut without overflow, level
  8 kept at a reopen, the level count of ADR-137's marker). NeoForge dev
  client, `farfield-test`, fog at 33,554,432: from 48, 600, 32 the terrain
  to the horizon, 2,963 sections drawn, 40 MB of quads, 4.1 ms of GPU and
  0.56 ms of render thread a frame, 118 fps; teleported to 29,000,000, 600,
  32 and facing the border, 430 sections, 1.3 ms of GPU; the levels 6 to
  15 of a place built in about 30 s, about 40 tiles a level; the whole
  preview store 17 MB. Not run on a server or in the pack.

## ADR-139 — Two fronts: the coarsest level to the border first

Status: accepted, 2026-11-12. Amends ADR-127 (quarters in rings) and
ADR-128 (shared threads). Decision 2 of E.3e, milestone 2.

- **Context**: the rings of ADR-127 order a quarter by its distance plus
  1,024 blocks a level coarser than it. The lag is tiny next to the
  coarsest levels' distances (a level-15 quarter is 8.4 million blocks a
  side): the far quarters of level 15 came after every finer quarter
  nearer, last of all, so the terrain to the border was whole only once
  the whole pyramid was built. The coarsest level alone covers the whole
  drawn distance: it is the first image to the border, the finer levels
  only refine it.
- **Decision**: two fronts taken in turn (`PreviewPyramid.twoFronts`):
  the rings as before, and a far front of the coarsest level's quarters
  by distance (`FAR_FRONT_FROM` = 15, `inFarFront`, `farOrder`, which
  orders coarser levels first should the front ever take more). A
  quarter in both is taken at its first turn. The server's scheduler
  submits in that order within ADR-128's shares, and a client asks a
  server for tiles in the same order. The fill line gives `coarsest level
  whole at`. A front of every ground-only level (3 to 15) was tried
  first and rejected: it held the near rings at half speed for a minute.
- **Checked**: unit tests (the far order, the turns, each quarter once,
  one front running out). NeoForge dev client, `farfield-test`, fog at
  33,554,432, the preview folder removed before each run, the same spot
  (970 quarters to build):

  | Order | Coarsest level whole | Within 1,024 blocks | All built |
  |---|---|---|---|
  | Rings only (ADR-127) | 71.7 s | 30.7 s | 71.7 s |
  | Far front of levels 3 to 15 | 11.7 s | 56.2 s | 66.2 s |
  | Far front of level 15 (kept) | 11.3 s | 32.3 s | 66.3 s |

  The captures at 8 s and 30 s from 48, 600, 32 look alike in the three
  runs: from the spawn the band past the explored land's real LODs is a
  few pixels high. Not run on a server or in the pack.

## ADR-140 — The depth range follows the drawn distance; the fog has its own switch; a lighter render thread in flight

Status: accepted, 2026-11-13. Amends ADR-113 (the packs' LOD far plane),
ADR-136 (the fog distance is the draw distance) and ADR-138. The user's
report on the Fabric pack after ADR-138: black squares with the shader
pack on the LODs and the preview, stutters while moving at a large
distance, and a fog to show or hide apart from the distance.

- **Context**:
  - ADR-136 tied the LODs' depth range and the projection handed to
    shader packs (`vxProj`) to the maximum distance: near 8, far
    67,108,864 blocks at every distance (8,192 before). With ADR-138 the
    packs' LOD distance also took the coarsest section's diagonal (1.5
    million blocks) at the default 4,096. Photon's inverse projection lost
    its precision in float: in the Fabric pack with Photon, the old jar's
    day frame came out wholly black and the night sky lost its stars.
  - `fog_distance=off` was the only way to hide the fog, and it held the
    LODs to 4,096 blocks.
  - Flying at 60 blocks a second at a 262,144-block distance in a 4K
    window (dev client), the render thread took 5.4 ms a frame against 0.7
    standing still. A profile: a selection every frame (each new mesh
    asked for one), the preview's section existence all forgotten at each
    tile change, so each selection computed it again (a third of the
    thread), the remeshing test walking every changed tile per resident
    section (9 %), and the quad allocator walking its free ranges in
    address order (8 %).
- **Decision**:
  - The farthest drawn geometry is measured at each selection (the
    farthest corner of a drawn section, plus the reselection step). The
    depth range is near 8, far twice that, the near plane moved out only
    past a far / near ratio of 2^20 (past about 4 million blocks); the
    packs get the same range and that extent as their LOD distance.
  - A client setting `fog` (default true; "LOD Fog" in the screen,
    `/farfield fog on|off`): the fog distance key keeps the draw distance
    ("LOD Distance"), and the fog shows at it or not. `fog_distance=off`
    from an older file reads as the default distance without fog. The
    thick-fog setting keeps its own off. The LODs' own fallback fog (when
    the fog mixin does not run) follows the switch too.
  - Selections at most every 40 ms. A tile change forgets the existence of
    the sections over it only (a near section by its tile, any section
    under a coarse tile written); a first mask forgets nothing, as a
    section is not remembered while its tile's mask is unknown. The far
    sections over the changed tiles are listed once per remeshing batch.
    The range allocator is best fit, indexed by length (the smallest free
    range that holds it, the lowest start of equal ones).
- **Checked**: unit tests (the fog key read and written, an older `off`,
  the allocator's best fit and coalescing). NeoForge dev client, 3840 x
  2018 window, distance 262,144 without fog, a 90 s flight east at 60
  blocks a second (`dev/rehearsal/flights/far-east.flight`): the render
  thread 5.4 ms a frame in flight before, 3.4 ms with the existence,
  touched and allocator fixes, 1.5 ms with the 40 ms selections too (0.7
  standing still), about 5,000 meshes uploaded each 10 s instead of
  15,000. Fabric pack in production with Photon, the same pose, old jar
  (7bb72c6) and new: the old one's day frame all black and its night sky
  black, the new one's day and night drawn. Not checked: the NeoForge
  pack, Photon past a few thousand blocks.

## ADR-141 — Shader packs to 262,144 blocks; the near plane at the nearest LOD; GC pauses behind the stutters

Status: accepted, 2026-11-13. Amends ADR-140. The user's second Fabric
pack test of the day: the stutters while flying in creative with sprint,
Photon still drawing black squares, and seen from 2 million blocks up a
grey cast fighting over the preview.

- **Context**:
  - Photon (read from its `lod_mod_support.glsl`) rebuilds a combined
    depth from the game's near plane (0.05) to `16 * vxRenderDistance`,
    the LODs' extent. In float that depth reaches 1 past about 800,000
    blocks: in the Fabric pack in production, Photon drew right at 4,096,
    65,536 and 262,144 blocks and black from 1,048,576 on. ADR-140's
    capture was at 4,096 only.
  - ADR-140's extent was horizontal: far above the ground the far plane
    could fall short of it; and from 2.2 million blocks up a near plane of
    64 left the preview's surfaces a few thousand blocks of depth apart
    (z-fighting, the grey cast).
  - The stat line's mean hid the stutters: in the pack, flying at 262,144
    blocks without shaders, the longest LOD frame of each 10 s was 20 to
    50 ms, in a different step each time. A JFR: 78 young G1 pauses a
    minute, 17 ms on average, 34 at most; about 4 GB allocated a second.
    A fifth of it was boxed `Long` keys from far sections looking up their
    coarse tiles per column, and a tenth `ConcurrentHashMap` trees: a tile
    key's `Long` hash is its z XOR its x, so a diagonal's tiles shared one
    bin.
- **Decision**:
  - Under a shader pack (Voxy or DH contract) the LODs are drawn to
    262,144 blocks at most, logged once (`Shader pack LODs: drawn to
    262144 blocks, not N`).
  - The depth range: far twice the farthest drawn geometry in 3D, near
    half the nearest drawn section (the LODs' depth is cleared before the
    game's terrain draws, so nothing nearer needs it), at least 8 and far
    / 2^20. The frustum's far plane reaches the drawn extent too.
  - A far section looks each place's coarse tile up once
    (`Long2ObjectOpenHashMap` per build); `PreviewStore` keeps its tile
    maps under spread keys (a multiplication by an odd constant, undone by
    its inverse), the key format unchanged.
  - The stat line gives the longest LOD frame with its steps (blends,
    rewrites, uploads, colors, selection, wanted, commands, eviction,
    draw), the longest frame and the frames over 50 ms.
- **Checked**: unit test (spread keys come back, a diagonal's hashes
  spread). Fabric pack in production, 4K: Photon with the distance at
  33,554,432 drawn at 262,144, day and night, no black; the view from
  2,200,000 up without the grey cast; the flight's young G1 pauses 15.2
  ms on average instead of 17.2, 35 over 15 ms instead of 58, their count
  unchanged (78 a minute: the allocation moved to the meshers' arrays and
  the zstd reads). The same flight with `-XX:+UseZGC -XX:+ZGenerational`
  (Java 21): 157 pauses a minute, 0.023 ms at most (the window minimized,
  so its frame times are not compared). Not checked: the NeoForge pack,
  other shader packs, a client joined to a server.

## ADR-142 — Less garbage while meshing the preview

Status: accepted, 2026-11-13. Follows ADR-141 (the stutters are young
G1 pauses). The user: "Fais la baisse de l'allocation dans la foulée".

- **Context**: a JFR of the Fabric pack flying at 262,144 blocks (the
  stack parser of the first reading dropped frames whose signatures hold
  spaces; read again): a preview build's column arrays (nine arrays of
  34 x 34) and a coarse tree stamp's two arrays of 32^3 ints, new for each
  build and each neighbor layer; a zstd decode per section the meshers'
  cache missed (aircompressor 0.27 allocates in its own sequence loop);
  boxed keys in the preview masks' map; a new map per far section build;
  two work arrays in every decoded `LodSection`.
- **Decision**: the build's column arrays are the thread's, cleared per
  build (a nested build takes new ones); a coarse stamp borrows the
  thread's counts, materials and snow arrays at its first tree block and
  gives them back after (counts and snow blocks cleared; a material is
  read only where counted); the preview masks' map is keyed by
  `PreviewStore.spread` keys; a far section's tile memo is a thread's map
  cleared per build; `LodSection` makes its work arrays at their first
  use; the meshers' section cache holds 4,096 decoded sections (1,024
  before).
- **Checked**: `gradlew build` green. Fabric pack in production, G1,
  window minimized, the same 90 s flight, about 85,000 mesh jobs each, the
  ADR-141 jar against the new one twice: Farfield's allocation 88 GB a
  minute against 59 and 63 (the whole client 218 against 179 and 182);
  young pauses 14.8 ms on average against 11.8 and 13.2, those over 15 ms
  34 against 6 and 10; their count unchanged (73 against 81 and 76): the
  rest of the garbage is the game's and the pack's other mods' (a third of
  it Vec3 and iterators). Generational ZGC (ADR-141) stays the fix for the
  pauses themselves. Not checked: the NeoForge pack, a 4K window.

## ADR-143 — The preview's selection on its own thread; the hidden fog past the LODs; evictions in slices

Status: accepted, 2026-11-13. The user's third Fabric pack test of the
day: "le fog off met plus de fog que fog on" at a large distance, "Pas de
saccades mais baisse de fps notamment quand même en se déplaçant", and an
optimisation pass wanted; answered "go 1 et fais les 3 opti dans la
foulée".

- **Context**:
  - The hidden fog was pushed to a fixed 10 million blocks (start) and 20
    million (opaque): past 16 million drawn, nearer than the shown fog
    (60 % of the distance).
  - The user's stat lines at about 7,000 sections drawn: a selection of
    5 to 14 ms up to 25 times a second while moving, 1 to 1.2 s after a
    teleport or a distance change, evictions of 25 to 50 ms. A JFR of the
    pack at 4K and 33,554,432 blocks: two thirds of a selection were the
    preview's (its sections' existence and readiness, hash lookups), and a
    tenth `HashSet<Long>` trees in the selector (a `LodKey`'s `Long` hash).
- **Decision**:
  - The hidden fog starts at 8 times the maximum distance.
  - The preview's selection runs on a thread of its own
    (`farfield-preview-selection`) with what the render thread knows when
    it starts: the resident preview sections (a set kept with the resident
    map, copied whole), the frustum and camera, the settings. Its existence
    cache is that thread's, the render thread queuing what to forget. Each
    selection of the real sections draws the last preview result with
    them and starts the next preview selection; a result that differs from
    the last asks for a selection, so an idle view settles. The real
    sections' selection stays on the render thread: it reads the server's
    index, which is not thread-safe.
  - The selector's sets are a primitive `LongSet` (core util, keys mixed).
  - A selection waits at least five times the last one's own time (40 ms
    at least): it keeps at most about a fifth of the render thread.
  - Evictions free at most 512 sections a frame, the rest on the next
    frames.
- **Checked**: unit tests (`LongSet`). Fabric pack in production, window
  3840 x 2019 minimized, generational ZGC both sides (G1's pauses made the
  worst frames land anywhere), the same script (150 s at the spawn, the 90 s
  flight at 60 blocks a second at 33,554,432 blocks, a teleport to
  2,000,000): the ADR-142 jar against this one: in flight 1.71 against 1.42
  ms of render thread a frame, 3,011 against 3,282 frames each 10 s, the
  worst flight frame 98 ms (a selection) against 24 (an upload); the worst
  frames after the teleport 97 to 175 ms (selection) against 12; holes
  alike (only while loading and just after the teleport); the far
  captures alike. A first version that rebuilt the resident preview set at
  each selection cost more than it saved in flight (2.25 ms a frame).
  Left: upload frames of 86 to 177 ms while the first view loads (quad
  buffer growth). Not checked: the hidden fog by a capture, the NeoForge
  pack, a client joined to a server.

## ADR-144 — Uploads bounded in time; the GPU buffers start at the last session's sizes

Status: accepted, 2026-11-13. The upload frames left by ADR-143 while the
first view loads; the user chose a time budget and a start at the useful
size ("go 1 et 3").

- **Context**: in the Fabric pack at 4K, the worst frames of the first
  view were uploads of 41 to 178 ms. Broken down: the quad buffer doubling
  (a copy of the whole buffer, 46 and 86 ms), the per-slot buffers
  doubling (occupancy, biome columns, section info, neighbors, blended
  tints: 21 to 80 ms), the quad budget letting 64 to 112 meshes go in one
  frame, and, once the quad buffer started large, its zero clear making the
  first upload wait 57 ms. The needed sizes follow the terrain more than
  the distance or the resolution (128 MB at 4,096 blocks in 4K as at
  262,144 blocks in 480p).
- **Decision**:
  - Uploads stop after 3 ms a frame (the first mesh always goes in); the
    quad budget stays.
  - `config/farfield-quad-buffer.txt` holds the quad buffer's size and the
    section slots (a power of two) the last session reached; the next
    session creates the quad buffer and the per-slot buffers at those
    sizes. The quad buffer's compaction keeps that size as its floor for
    the first minute (the first view loading, mostly empty), then may go
    down, and the size it goes to is remembered.
  - The quad buffer is no longer cleared at creation or growth: it is only
    read where meshes were written.
  - The worst frame's uploads give the buffer growth, the quads sent and
    the biome blends.
- **Checked**: Fabric pack in production, 3840 x 2019 minimized, ZGC, the
  ADR-143 script: before, 4 windows of 10 s with a frame over 30 ms (178 ms
  at most, during growths); a first session, the same growths; the next
  session starting at 256 MB and 32,768 slots, no growth, 2 windows over
  30 ms (45 ms at most, the first frames: colors and blends). Not checked:
  the NeoForge pack.

## ADR-145 — The detail follows the options' field of view; near views from tiles of level 5 at most; the near disc before the far front

Status: accepted, 2026-11-13. The user's Fabric pack test after ADR-144:
"à la création du monde ... d'immenses blocs rectangulaires de stone ou de
dirt" near the player while the rest showed in detail; and 40 to 50 fps
while moving at a 4K screen against 120 standing still. Answered "go 1 et
2".

- **Context**:
  - The user's log: 15 detail changes in the session, 7.5 to 4.7 and back.
    The detail came from the projection, which sprinting and flying widen
    (FOV 70 in the options): each start or stop of a sprint moved every
    section's level, and the meshers rebuilt about 15,000 meshes each 10 s.
    The agent's pack runs used a FOV of 90 and never sprinted.
  - A level-0 view took the finest tile over its place, the level-15 one
    at first (a sample every 131,072 blocks): flat plateaus with cliffs
    around a new world's spawn, near detail whole after 67 s in the pack (3
    preview threads while the first chunks generate).
- **Decision**:
  - The detail's focal length is never below the one of the options' field
    of view: sprinting and flying no longer move it; a spyglass, narrower,
    still raises it (ADR-063).
  - A level-0 view is cut from tiles of level 5 at most
    (`PreviewStore.VIEW_MAX_LEVEL`); nothing is drawn there before. Up to
    level 5 a write tells every place under it, so the view shows as soon as
    its tile is built. The far sections still read coarser tiles as stored.
  - The far front of ADR-139 waits until the quarters of levels 6 and finer
    within 8,192 blocks are built (`PreviewPyramid.nearFirst`), on the
    server's scheduler and in a client's tile requests.
- **Checked**: unit test (a view not cut from a level-6 tile, made once a
  level-5 one is written, its places told). Fabric pack in production,
  3840 x 2019 minimized, FOV 70, ZGC, the ADR-144 jar against this one:
  speed effects on and off twice (the projection widens as with a sprint):
  before, 3 to 4 detail changes each (6.6 down to 4.1) and about 10,900
  meshes again at each return; after, one detail line in the whole session
  and no meshes on a toggle. The detail now holds at the options' 7.5 while
  flying (6.6 before in spectator flight): about 8,000 sections drawn
  instead of 6,900. A new world, the same spot, after 5 s: nothing drawn
  near the player, no plateau; after 15 s the near detail. Not checked: the
  user's own sprinting flight, the NeoForge pack.

## ADR-146 — The far sections culled on the GPU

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

## ADR-147 — The real sections' selection on the preview's selection thread

Status: accepted, 2026-11-13. Item 3 of the same list.

- **Context**: after ADR-146 the selection of the real LOD sections was
  the render thread's largest step left in flight; ADR-143 had already
  moved the preview's selection to the thread `farfield-preview-selection`.
  Each selection also marked every section it relied on to descend (tens of
  thousands) as used.
- **Decision**:
  - The selection job runs the real selector, then the preview's, on that
    thread; the render thread applies the result. It reads snapshots kept
    up to date incrementally by the render thread: the resident real
    sections, their octant masks, the resident preview sections.
  - A worker-owned existence cache; the render thread queues its changes
    (`existenceOps`) instead of touching it.
  - `StreamClient`'s server index (`remote`, `knownRegions`) is written
    under a read-write lock and read under its read side by the selection;
    the regions the selection wants an index of are queued and asked for on
    the client thread at each frame.
  - The detail and the forced level are taken at the job's start.
  - The relied-on sections are no longer marked: the evictions ask the last
    selection's relied sets before evicting a section.
- **Checked**: Fabric pack, same flight: render thread 1.5 to 1.65 ms a
  frame in flight (selection 0.37 to 0.52 ms, commands 0.34 to 0.40 ms),
  GPU about 3.5 ms; holes only while loading and right after a teleport.
  Multiplayer (Fabric dev server, NeoForge dev client): streaming works,
  render thread 1.5 to 1.8 ms in flight, no exception. Not checked: the
  user's own sprinting flight, the NeoForge pack.

## ADR-148 — The selection applied a slice a frame; a swap's quads sent as they come; evictions over per-slot arrays; neighbor links in one pass

Status: accepted, 2026-11-13. Asked after the upload measure ("go a b
et c"): (a) spread the preview's swaps, (b) slice the selection's
application and the evictions, (c) more meshes in flight.

- **Context** (temporary probes, Fabric pack, same flight and teleport):
  - Uploads were never behind: at most 64 meshes waiting, 2 to 3 ms from a
    finished mesh to its upload, the 3 ms budget cut 0 to 7 frames of
    1,000 to 3,000 each 10 s; the quad copy 2 to 5 ns a quad.
  - The worst frames in flight (12 to 17 ms each 10 s) were the selection's
    application on the render thread: the walk over its 25,000 drawn
    sections (resident lookups, the GPU/CPU split, the extent) took 3 to 12
    ms a selection, about 170 ns a section, cache misses.
  - While the view loads, a preview swap put 300 to 600 meshes in one frame
    (10 to 23 ms): their quads, their blends (up to 9 ms) and one buffer
    call per neighbor-table int (up to 27 a mesh, about 8 us a mesh).
  - The evictions walked the whole resident map every 60 frames (1 to 1.5
    ms with nothing to evict) and unlinked 512 sections with 13,000 buffer
    calls after a teleport (5 to 10 ms).
  - (c) The 5 mesher threads were busy all the time (49.7 s of meshing in
    10 s) and a job waited 21 to 66 ms to start: more meshes in flight
    would only lengthen the queue. Left at 64.
- **Decision**:
  - A selection's draw list is applied within 1 ms a frame
    (`APPLY_BUDGET_NANOS`) into a second set of lists (drawn, CPU, GPU,
    translucent), swapped in when whole with the build height the column
    tests read; the last applied lists are drawn meanwhile. The slots freed
    while a list was built are taken out of it before they are freed.
    `evictNotSelected` keeps what the last applied selection used.
  - A swap's mesh has its quads sent into a free range when it arrives
    (within the upload budget); the swap's frame only points the sections
    at them. A staged range is freed when its mesh is replaced, dropped or
    the world changes.
  - A new mesh of a section already resident keeps its slot's last blend
    and is blended again within the blends' own budget.
  - Each slot keeps its key and last use in arrays; the evictions scan
    them in order.
  - The neighbor tables' single ints are collected per frame (the last
    write per int kept) and written by one compute pass
    (`shaders/lod_scatter.comp`) before the draws; a row written whole
    drops the earlier writes into it. Without the program they are written
    one by one, as before.
- **Checked**: Fabric pack in production, 3840 x 2019 minimized, FOV 70,
  ZGC, the 8a94e22 jar against this one in the same session (both with a
  GPU at about 6.9 ms a frame, twice the earlier runs', standing still as
  in flight: the PC's state, not the code):
  - In flight, render thread 2.2 to 2.55 down to 2.1 to 2.45 ms a frame;
    uploads 420 to 490 down to 260 to 350 us, evictions 48 down to 18 us.
  - The worst frame of each 10 s in flight: 12 to 17 ms (selection 7 to 12
    ms) in every window before; 5.5 to 6.8 ms after, except three windows
    with one quad copy of 18 to 33 ms (the driver waiting in
    `glNamedBufferSubData`, seen once at 14 ms before).
  - While the view loads: swap frames of 300 to 500 meshes 7.5 to 10.6 ms
    instead of 10 to 23 ms, their quads already sent (83 to 124 us).
  - Captures against the 8a94e22 jar: 0.08 % and 0.29 % of pixels differ;
    the view's fill and the holes' timeline unchanged.
  - Multiplayer (Fabric dev server, NeoForge dev client): streaming works,
    1.5 to 1.8 ms of render thread in flight, no exception, the captures
    whole.
  - Not checked: shader packs, the NeoForge pack.
  - Left: the quad copies the driver makes wait (one mesh, 14 to 33 ms, a
    few times a minute in flight): a persistent mapped staging buffer with
    GPU copies would remove the wait; the user decides.

## ADR-149 — The quads go to the GPU through a mapped ring

Status: accepted, 2026-11-13. Item 2 of the day, set aside at first for its
mean (about 0.25 ms of uploads a frame), then asked for once ADR-148's
measures showed the frames it costs ("go 2").

- **Context**: after ADR-148 the worst frames left in flight were one
  `glNamedBufferSubData` of one mesh into the quad buffer taking 6 to 33 ms,
  a few times a minute: the driver waiting for the GPU to finish with the
  buffer before it copies.
- **Decision**:
  - The quads are written into a 64 MB buffer mapped persistently
    (coherent) and copied on the GPU into the quad buffer
    (`glCopyNamedBufferSubData`), so the render thread never waits
    (`StagingRing`). The writes of a frame are fenced after the uploads;
    a span is written again once the GPU passed its fence.
  - A copy that finds no free span, or a mesh over a quarter of the ring,
    is sent directly as before: the ring never waits.
  - `-Dfarfield.directUploads=true` sends everything directly. The stat
    line gives the megabytes through the ring and the meshes sent directly.
  - A fix to ADR-148: the quad buffer is never packed smaller while a swap
    holds quads sent ahead of it (the packing moves the residents' quads
    only); it is tried again once the swaps are in.
- **Checked**: Fabric pack in production, 3840 x 2019 minimized, FOV 70,
  ZGC, ADR-148's jar then this one back to back: the frames where one quad
  copy took 6 to 12 ms (four in that run) are gone; 40 to 150 MB of quads
  each 10 s through the ring, no mesh sent directly; render thread in
  flight 1.42 to 1.65 ms against 1.42 to 1.61 (the GPU at 3.5 ms a frame
  on both sides). The spawn captures fall in two families of tree
  placement whichever the jar (ADR-148's jar against the same earlier jar:
  0.08 % in one run, 2.65 % in the next), the preview's known
  nondeterminism; this jar is 0.24 % from one of them, and a crop of the
  difference shows the same clean terrain with other trees.
  Not checked: multiplayer, shader packs, the NeoForge pack, AMD or Intel
  drivers.

## ADR-150 — A section stands in for its children at most two levels coarser

Status: accepted, 2026-11-14. The user's Fabric pack test of ADR-145 to
ADR-149 (the same seen on the NeoForge pack with its server): "des gros
blocs lors du changement du monde dans les régions encore proches du
joueur", and "des LOD qui s'affichent en premier en version grossière" at
the generation front. Answered "Oui va appliquer ces fix".

- **Context** (the user's log and screenshots):
  - At a new world, the real sections of levels 5 to 15 over the spawn
    exist (the spawn's chunks propagated up the mips); levels 14 and 13
    were drawn for their children not meshed yet ("L14[-1, 0, 0] for 1
    children not meshed (L13[-1, 0, 0])"): voxels of thousands of blocks
    around the player, for 12 to 30 s.
  - At the generation front, new real sections refine from level 3 down
    to level 0, one mesh a step; the level-3 one (8-block voxels) drew
    for a frame where the preview's level 0 had shown, since the preview
    leaves a column as soon as any real section draws it.
- **Decision**: a section stands in for children not meshed only when its
  voxels are at most `LodSelector.MAX_FALLBACK_LEVELS` (2) levels coarser
  than what its distance wants (`distance * 4 >= split * size`). A coarser
  one splits anyway: its ready children draw, nothing where they are not
  (the vanilla terrain near the player, the preview held at a generation
  front), and the missing levels are asked for at once instead of one per
  step. The coarse fallbacks line counts these splits.
- **Checked**: unit test (a level-3 section over a level-0 child and its
  missing parents splits, its ready siblings draw, levels 1 and 2 are
  asked for; a level-2 one still stands in). Fabric pack in production,
  a new world (seed 4242) with the deployed jar then this one: the coarse
  fallbacks went from levels 15, 14 and 13 to level 1 over level 0 only,
  187 sections a selection split instead; the view's holes closed in the
  same time. The captures of both runs faced a hill and show no horizon:
  not judged by eye. Not checked: the generation front by eye, the
  NeoForge pack.
- **Left**: the near ring of a new world waits for the preview's fine
  tiles, built late on the server (level 0 behind the coarse levels and at
  most half the preview threads while the coarse disc grows, ADR-128):
  within 1,024 blocks done at 57 to 59 s. Proposed to the user, not done.

## ADR-151 — The near ring of the preview first

Status: accepted, 2026-11-14. The user, on ADR-150's giant blocks: "comment
ça se fait que ces blocs, proche de moi n'ait pas été priorisé par rapport
aux niveaux fins autour ou même lointains ?", "le cercle proche n'est pas
rempli de manière homogène". Answered "go cercle proche".

- **Context**: a quarter's order was its distance plus 1,024 blocks per
  level finer than the coarsest (ADR-127): a level-0 quarter 300 blocks
  away came after every coarse quarter within about 15,000 blocks, and
  level 0 held at most half the preview threads while the coarse disc grew
  (ADR-128), three threads in the pack while the spawn generates. The
  detail within 1,024 blocks was whole at 38 to 59 s.
- **Decision** (`PreviewPyramid.order(level, distance, ring)`, used by the
  server's scheduler and a client's tile requests):
  - The coarsest level first, whatever its distance: the selection
    descends from it, and nothing under one of its sections shows before
    its tile is built. A first version that put the ring before it left
    the ring's holes open until 20 s.
  - Then the near ring: levels 0 to 5 (the levels a near view is cut from)
    within the game's view distance plus 1,024 blocks
    (`NEAR_RING_MARGIN`), a whole level of the ring before the next finer
    one, so the ring shows at level 5 first and level 0 comes last. With
    the usual lag inside the ring, costly level-0 quarters under the game's
    own chunks held the cheap coarser ones at the ring's edge.
  - Then the rest as before.
  - While level-0 quarters of a ring wait, level 0 is no longer held to
    half the threads; the order decides.
- **Checked**: unit test of the order. Fabric pack in production, a new
  world (seed 4242), 4K minimized, ADR-150's jar (two runs) against this
  one: the detail within 1,024 blocks whole at 26 to 28 s instead of 38;
  the coarsest level whole at 1.3 s as before; the holes within 512 blocks
  all closed by 20 s on both, the first batch sooner (5.7 s on average
  against 7.7 to 8.3), the second later (15.3 s against 10.3 to 11.6), one
  run each, not explained. Not checked: a dedicated server (the NeoForge
  pack), by eye.

## ADR-152 — The preview in four steps; holes meshed before drawn sections

Status: accepted, 2026-11-14. Replaces ADR-151's order, and the far front
(ADR-139), the near disc (ADR-145) and the half threads of level 0
(ADR-128) for the players' quarters. The user, on ADR-151 in the Fabric
pack: the coarse preview showed to the border past an empty ring beyond
the first 1,024 blocks; "il faut vraiment prioriser les 1024 blocs en
niveau de détail suffisant puis seulement ensuite lancer la génération du
grossier jusqu'à la distance de rendu puis finir l'affinage partout en
priorisant les proches", and a smaller near ring. Answered "go 4 temps
avec 512 pour commencer".

- **Context**: the empty ring had two causes. ADR-151 built the near ring
  before the levels that cover 1,000 to 15,000 blocks, and ADR-150 no
  longer lets the coarsest level stand in there. And the meshers were busy
  all the time (12,000 to 21,000 jobs each 10 s): every finer tile built
  near the player meshed the same sections again, about three meshes for
  each section drawn, while the sections never meshed farther waited.
- **Decision**:
  - `PreviewPyramid.step` orders the quarters around a player: (0) the
    coarsest level, whatever its distance; (1) within the near ring, the
    level two coarser than wanted (`ACCEPTABLE_LEVELS`, the selection's
    own limit); (2) within the ring, the wanted level; (3) everywhere
    else, the acceptable level; (4) everywhere else, the wanted level;
    each step nearest first. The wanted tile level comes from the drawn
    voxels: level `floor(log2(distance / (detail * 32)))` drawn, its tiles
    two levels finer (`wantedTile`), by each player's own detail (the
    client's hint on a server, the renderer's on the integrated one).
  - The levels between are not built for players; the pregeneration keeps
    its whole pyramid.
  - The near ring reaches the game's view distance plus 512 blocks
    (`NEAR_RING_MARGIN`), to be tuned after the user's test.
  - The steps decide alone: every quarter takes any thread in their order.
  - A client asks for tiles in the same steps.
  - A drawn section's new mesh waits behind the sections not drawn yet
    within 16,384 blocks (`STALE_LAG`).
- **Checked**: unit tests (the wanted tile, the steps and skipped levels).
  Fabric pack in production, a new world (seed 4242) seen from 200 blocks
  up in spectator, ADR-151's jar against this one: sections missing in
  view at 1, 2, 5 and 10 s 651, 1,471, 724, 375 down to 398, 584, 239,
  106; the view whole at 30 s instead of 45; 25,400 meshes instead of
  34,700; 260 quarters instead of 288; the detail within 1,024 blocks at
  24 s instead of 27. By eye: at 5 s the land to the horizon where the
  other showed sky; at 10 s the near trees not there yet where the other
  had them; at 25 s the same image. Not checked: a dedicated server, the
  user's own view.

## ADR-153 — The view revealed as one disc after a join or a teleport

Status: accepted, 2026-11-14. The user on ADR-152 (Fabric pack, the largest
distance): the far ring still showed before the near one; "il ne doit pas
être affiché avant qu'on ait au moins affiché le cercle proche. Entre les
deux, on ne doit pas voir de vide". Asked whether a better way existed
("j'ai l'impression qu'on fix en boucle le même genre de soucis"): the
look depended on four orders (tiles built, tiles asked, meshes, what is
drawn) and each fix moved the fault to another. Answered "go disque".

- **Decision**:
  - What shows is guaranteed in one place, the renderer: after a join or a
    teleport the LODs are drawn only within a disc around the player. It
    starts at the game's own view distance and grows to the nearest hole
    in view (`LodSelector.nearestHole`): a section that exists and that
    nothing draws (not meshed, no coarser section nor its children standing
    in), or one not known yet (`Sections.pending`: no preview tile over it,
    its tile's mask not read, a server's region index not received; past
    the world border nothing is pending). A hole reaching past the game's
    chunks counts at least at their edge. Without a hole the disc takes in
    everything drawn, and ends once that lasts 3 s, or after 60 s.
  - The orders only make the disc grow faster:
    - the coarsest level over the near ring first, the rest of it with the
      acceptable levels elsewhere: at the largest distance its 60 quarters
      to the border held the ring for 9 s;
    - during the disc every hole is meshed before any new mesh of a drawn
      section (its edge waited behind them, ADR-152's lag was not enough).
  - One measure: "LOD disc after joining|a teleport: radius at 1, 2, 5,
    10, 20, 30, 45, 60 s", each with the hole that held it (its key, real
    or preview, not known yet or not meshed).
  - Unchanged in flight: the disc runs only after a join or a teleport.
- **Checked**: unit tests (the nearest hole, the floor, out of view,
  pending sections; the root's step). Fabric pack in production, a new
  world (seed 4242) at the largest distance (33,554,432 blocks), from 200
  blocks up in spectator, ADR-152's jar against this one: sections missing
  in view at 10, 20, 30 s 5,407, 4,077, 4,010 down to 2,766, 878, 0; the
  disc at 64 blocks until 5 s, 6,476 at 10 s, 4.3 million at 20 s, the
  whole distance at 45 s, ended at 59 s with no hole left. By eye: at 10 s
  one continuous image from the near terrain to the horizon where the
  other showed a far band past a gap; at 15 s the near trees not there yet
  (the holes first), there in the other. Three runs on the way, kept in
  the progress log: a crash (a static array read before it was set), the
  disc past unknown tiles, the disc held 10 s by the root to the border.
  Not checked: a dedicated server, a teleport, the user's own view.

## ADR-154 — A real section's new mesh never waits; the disc stops at chunks left empty

Status: accepted, 2026-11-14. The user on ADR-153 (Fabric pack, a new
world, 12 chunks of game view): empty holes near the player while the rest
had its ground, filled all at once "quand les arbres arrivent". The game
log showed them 200 to 300 blocks away, up to 65 at once, open 10 to 13 s
each: the ring of real chunks the integrated server generates past the
game's own view. Once a real chunk is written the preview leaves it to the
real terrain, but the real section's mesh dated from before the chunk
(`real, drawn, none here, stale`), and its new mesh waited behind every
hole to the horizon (ADR-153's lag during the disc). The disc saw the
section drawn, not the hole. Answered "go".

- **Decision**:
  - Only a preview section's new mesh waits behind the holes (ADR-152's
    lag, ADR-153's during the disc): a real section's new mesh is ordered
    by its distance like a hole, since it draws chunks the preview leaves
    to it (and, through a server, chunks newer than the drawn copy).
  - During the disc a drawn real section waiting for its new mesh, of
    level 3 or finer, is looked at chunk column by chunk column: a column
    in view, past the game's chunks, that its mesh does not draw and that
    no other drawn section covers is a hole of the disc (at the game's
    chunks at least, as the selectors' holes). The disc's log names it
    ("real <key> not meshed again at chunk x z").
- **Checked**: Fabric pack in production, a new world (seed 4242) from 200
  blocks up, ADR-153's jar against this one at the user's 12 chunks, then
  at the largest game view (32 chunks). At 12 chunks: holes open 20 and
  30 s after the teleport 73 and 114 down to 4 and 4; at 15 and 25 s the
  black and empty patches of the near ring gone (the other jar showed
  both); everything meshed at 59 s instead of 69. The disc grew slower
  (1,086 against 2,985 blocks at 10 s, 14,768 against 139,022 at 20 s),
  the same from 30 s on. At 32 chunks, against ADR-153's jar too: the
  view continuous at 15 and 25 s in both (the generated ring lies under
  the game's own view there), the render thread's frame the same (2.6 to
  5.5 ms while meshing), the disc slower again (1,536 against 7,384
  blocks at 10 s, 8,095 against 51,810 at 20 s). Not checked: the user's
  own view, the NeoForge pack through the server, a teleport.

## ADR-155 — One order for the meshes: refinement follows coverage at a ratio

Status: accepted, 2026-11-14. Study: `docs/analysis/join-as-a-wave.md`
(steps W0 and W1). The user on ADR-154: the view came in phases, the near
ground without trees, then near trees alone, then everything at once;
what he wants is the world unrolling from the player as a wave. On the
ratio: "Oui on peut priorisé le proche et retarder un peu le loin. On
commence avec 4 et on ajustera." Supersedes ADR-152's fixed lag and
ADR-153's lag during the disc.

- **Decision**:
  - A mesh job's place in the order is its distance (behind the camera
    counted farther, ADR-056) times a ratio: 1 for coverage, 4 for a
    refinement (`WantOrder.REFINE_RATIO`; `-Dfarfield.refineRatio` for a
    bench). A refinement is a preview section drawn whole and meshed again
    for finer tiles. Coverage is a section without a mesh, a real
    section's new mesh (ADR-154), and a preview section whose last build
    found a place with no tile (`PreviewLayer.builtPartial`). The front of
    refinement follows the front of coverage at that ratio at every
    distance, during the disc as outside it.
  - A far preview section (level 5 and up) is meshed again for a coarse
    tile's write only when it reads a quarter that write changed, itself
    or the section beside it. It was meshed again under any coarse tile
    written over it, though most read a finer tile: with the lags gone,
    that was 78,000 new meshes in a minute, most of them the same mesh
    again, and coverage came later than before.
  - The mesh jobs are counted by what asked for each, in the performance
    logs (`MeshJobs`): "LOD mesh jobs: ..." every stat line, and in the
    fill line since the join or teleport, with the meshes replaced before
    being drawn and those outdated on arrival.
- **Checked**: unit tests (the ratio's order, the counts). Fabric pack in
  production, a new world from 200 blocks up, the largest distance, 12
  chunks of game view, one run each, over the first 60 s:

  | | ADR-154 | The ratio alone | With the far sections' rule |
  |---|---|---|---|
  | Meshes uploaded | 93,283 | 117,573 | 71,464 |
  | Preview sections meshed again | 35,515 (50 s) | 77,970 | 29,443 |
  | Sections missing in view at 20, 30, 45 s | 2,445, 125, 126 | 3,537, 2,321, 2,476 | 3,494, 1,676, 0 |
  | Disc at 20, 30, 45 s (blocks) | 34,755, 7.6 M, 23.7 M | 1,024, 29,536, 262,144 | 1,448, 236,293, 26.5 M |

  By eye at 25 s: the near trees and the first of the middle distances
  with the horizon whole, where ADR-154's jar showed the horizon and
  almost no tree; at 15 s the horizon is not there yet (it was). The ratio
  alone at 2, 4 and 8 gave the same figures (the repeated meshes hid it);
  2 and 8 were not run again with the far sections' rule. The first 20 s
  still go mostly to the spawn's real sections (W4), and the near detail
  still waits for the tiles (within 1,024 blocks built at 54.5 s, W2).
  Not checked: the user's own view, a dedicated server, a teleport, a
  flight at the generation front (the ratio now applies there too).

## ADR-156 — Real sections rest before a new mesh; sections not drawn are ordered where they show

Status: accepted, 2026-11-14. Step W4 of `docs/analysis/join-as-a-wave.md`
("go w2 et w4"; W2, the same order for the tiles, is not built yet).

- **Decision**:
  - A resident real section written again is meshed again once its writes
    rest 250 ms, at most 1 s after the first: a server generating terrain
    writes a section once per chunk. The preview holds a chunk 2 s for the
    real terrain (ADR-154), so the rest stays inside it.
  - A section waiting for a new mesh that the selection does not draw
    (kept to descend through, its children drawn) is a refinement, ordered
    at the distance where a section of its size shows (the split detail
    times its size), not where it lies: the large sections around the
    player lie at no distance, and their new meshes, one per finer tile
    built under them, came before everything.
- **Checked**: Fabric pack in production, a new world, the largest
  distance, 12 chunks of game view, one run each, against ADR-155: mesh
  jobs of real sections at level 1 and up 5,198 down to 2,763; meshes
  replaced before being drawn 17,284 down to 12,079 in the minute, 2,738
  down to 1,500 in the first 10 s; first meshes of preview sections in the
  first 10 s 734 up to 2,326; the columns within 32 chunks all drawn at
  about 15 s (20 s with ADR-155, 10 s with ADR-154). Real sections at
  level 0 did not change (their chunks come more than 250 ms apart). Runs
  differ by more than these steps on some timings (the PC was in use):
  the counts are the evidence, not the times. Built without the unit
  tests run again (no core file changed). Not checked: the user's view, a
  dedicated server, a teleport, a flight.

## ADR-157 — The preview's cached climate sampler only for multi-noise biome sources

Status: accepted, 2026-11-14. The user's Fabric pack: no preview in the
End.

- **Context**: the preview reads biomes through a copy of the world's
  climate sampler with vanilla's per-column caches (ADR-057). Fabric's
  biome API, once a mod adds End biomes, picks them with a seed it sets on
  the world's own sampler; the copy has none, and every End tile failed
  (`MultiNoiseSampler doesn't have a seed set`, 477 failures in the pack's
  log).
- **Decision**: the cached copy only for a `MultiNoiseBiomeSource` (the
  Overworld and most modded worlds, where the climate is what the source
  reads, and where the caches pay: ADR-102). Any other biome source (the
  End, a mod's own) is given the world's sampler itself.
- **Checked**: Fabric dev server, an End pregen of 77 tiles at 3000, 3000
  with a temporary End biome added through Fabric's API (the seed path
  runs only then): 3,100 failures without the change, none with it, the
  77 tiles built in 0.3 min. The user's NeoForge pack (no Fabric API, so
  no failure there): the End drawn, islands and chorus plants
  (screenshots 2026-11-14_21.53.57 to 21.59.18). Not checked: the Fabric
  pack after the change; the cost of the End's uncached biome reads.

## ADR-158 — Without a preliminary surface, the preview searches from the top of the world

Status: accepted, 2026-11-14. After ADR-157 the End's tiles built on the
user's Fabric pack, but nothing showed.

- **Context**: every tile searches its surface from vanilla's preliminary
  surface (the highest cell where the density without jaggedness exceeds
  0.390625, ADR-133). Where nothing exceeds it, vanilla has no estimate;
  the preview took the bottom of the world, and the search found nothing
  above it. The End's density without jaggedness (its islands less
  0.703125) never exceeds it: the tiles of the user's pack held heights
  only where features stand (the obsidian pillars), from level 3 up none
  at all.
- **Decision**: no estimate means the top of the world: the search goes
  down from there to the first solid cell. The Overworld is not touched
  (the bottom of its world always exceeds the threshold); a modded
  dimension whose router lacks that density gets a surface too.
- **Checked**: Fabric dev server, End pregen of 77 tiles at 3000, 3000,
  heights read from the stored tiles: islands at 48 to 86 at level 0,
  surfaces at 48 to 68 up to level 6, where the pack's tiles held 0. Cost:
  a quarter 1.3 s, heights 1.2 s of it (void columns are searched whole).
  Not checked: the End drawn in a client; an Overworld spike after the
  change.

## ADR-159 — Tiles store the undersides of floating ground

Status: accepted, 2026-11-14. The user, after ADR-158 on the Fabric
pack: the End's islands show, "le dessous des iles est trop plein" ("go
B").

- **Context**: a tile holds one surface per sample, and a preview column
  goes down to under the lowest of its neighbors (a skin). Beside an
  island the neighbors are the void, at the bottom of the world: every
  edge column hung down to it, walls under each island.
- **Decision**:
  - Tile format 23, stream protocol 12: per sample, the lowest solid
    block of the ground under the surface where it floats, stored only in
    tiles that have some (as depths under the surface, a flag per tile).
    The server searches it, on the density without caves, only where
    vanilla has no preliminary surface (ADR-158: the End); elsewhere
    nothing changes and nothing is stored.
  - A floating column is whole from its underside to its surface, so an
    island is seen from below; samples without ground count for nothing
    in a column.
  - Between samples with ground and samples without, those without take
    the middle level of those with, height and underside: an island's
    edge thins toward that level instead of sloping down to the bottom of
    the world (in blocks, in coarse tiles cut into views alike).
- **Checked**: core unit tests (an island ends at its underside, nothing
  under it in its section, while without undersides its edge reaches the
  section's bottom; undersides round trip, tiles without them stay
  without; the summary goes down to them; a coarse tile's cut keeps them).
  Fabric dev server, End pregen of 77 tiles at 3000, 3000: tiles of levels
  0, 3 and 6 hold undersides, about half the samples ground 32 to 56
  blocks thick, the rest void; a quarter 1.3 s as before. Not checked:
  the islands drawn in a client.
- **Cost**: the format change rebuilds every preview tile once, the
  Overworld's included (minutes of background work on a server); clients
  with protocol 11 are declined until they update.

## ADR-160 — The disc ignores selections asked before it started

Status: accepted, 2026-11-14. The user on the Fabric pack, teleports of
20,000 blocks: the near ring drawn, then sky, then the far band, until the
middle filled; "ça fait comme si les zones autour de moi proches étaient
invalidées". Answered "go oui".

- **Context**: the disc of ADR-153 grew to the whole distance in the first
  second after both teleports ("radius at 1 s 33551915", a hole named
  beside it), so it hid nothing, while after a join it grew from 192
  blocks. The selection runs on its own thread (ADR-143): the first ones
  applied after a teleport were asked with the camera before it, their
  nearest holes measured from the old place, and the disc only grows.
- **Decision**: each selection keeps when it was asked; while the disc
  runs, one asked before the disc started does not move it.
- **Left**: what the disc hides is ADR-150's split of a section too
  coarse to stand in, the middle ring empty until its finer sections are
  meshed; with the disc working it shows as the disc's edge, not as a
  ring of sky.
- **Checked**: built, unit tests run (no core change). Not checked: a
  teleport in a pack.

## ADR-161 — Spawn pregeneration to the world border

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

## ADR-162 — Features placed and never seen are left out of the preview

Status: accepted, 2026-11-16. The user: "pourquoi traiter des choses qui
n'arriveront jamais dans la vue ? On le fait aussi".

- **Context**: the cost guard (ADR-131) left out a feature only when it
  cost at least half a millisecond a chunk for few kept blocks. A cheaper
  feature that keeps nothing still ran in every chunk: geodes (73 to 173 ms
  a tile on the pack server), glow lichen.
- **Decision**: a feature that set blocks in `MIN_PLACEMENTS` (32) chunks
  of a biome, with none of them kept by the preview, is left out in that
  biome whatever its cost; the re-checks (one chunk in 64) bring it back at
  its first kept block, which counts for good. Placements, not runs: a rare
  feature (a desert well) sets nothing in most chunks. The costs file keeps
  each feature's placements (version 2; an older file is measured again).
- **Left**: a feature that reaches the surface rarely, after 32 placements
  unseen, shows 64 times less often until a re-check catches one.
- **Checked**: built; a dev server run. Not checked: the pack server.

## ADR-163 — A join waits less: cached looks cheap, a wider fetch window

Status: accepted, 2026-11-16. Amends ADR-062 (the looks' budget), ADR-078
(cached looks) and the client's fetch window. The user on the pack server:
"ça a mis un peu de temps à afficher les LOD/preview", then "ça s'est
affiché d'un coup en entier"; answered "go 1 et 2".

- **Context**: at the join, the mirror held its 110,415 sections and 4,861
  tiles, yet the view settled at 25.1 s: `LOD looks: 45064 built in 21995
  ms`, 45,058 of them from `looks.bin`, and a section is drawn only once
  its looks are built (ADR-062), so it came all at once. A cached tile was
  turned into floats before the atlas checked it already had it, and a new
  one built its mips on the render thread, in a frame budget of 3 ms when
  the frame was full. After a teleport, the client kept at most 64 section
  requests in flight, one fetch message: 1.2 MB/s of a 4 MB/s budget with
  the window always full and the server's queue empty.
- **Decision**:
  - `FaceTextures.addEncoded` looks the tile up first; the mips of the
    cache's tiles are made ahead on a thread of their own when the cache
    opens (`prepare`), the same function of the tile's bytes as before,
    dropped once every look is built.
  - While more than 64 looks wait, they take at least 6 ms a frame.
  - The fetch window goes to four fetch messages (256 requests), starts at
    128, still grown and cut by its answers' times; a message keeps at most
    64 keys.
- **Result**: dev, a join of `farfield-test` from an empty mirror at the
  pack server's budgets: a cached look 0.23 to 0.28 ms against 1.6 before
  (3,697 in 0.84 to 1.05 s); sections in the first 10 s 6,832 against
  4,033 and 4,291, the view settled at 14.1 s against 15.2 and 16.2. Not
  checked: the user's pack (45,064 looks).

## ADR-164 — The disc does not wait for sections the game draws

Status: accepted, 2026-11-16. Amends ADR-153 (the disc) given F6 of the
performance review (the game's own sections meshed last). The user after
ADR-163: "j'ai l'imprtession que ça a été encore plus long", answered "go
disque".

- **Context**: on the pack, the looks were ready 2.5 s after the player
  was in game (10 to 12 s before ADR-163), yet the view settled 14.4 s
  after: "LOD disc after joining: radius at 1 s 64, ... 10 s 64, 20 s 64
  (real L0[-1, 3, -2] not meshed), 30 s" the whole distance, with 14,399
  sections resident and 9 drawn. The disc stops at the nearest hole; a
  section the game draws whole is meshed after every other (F6, it shows
  nothing), and the hole rule counted it past the floor of the game's
  distance (its corner within the game's chunks, its section past it).
- **Decision**: the selector skips, as holes, the sections the game draws
  whole (`LodSelector.setDrawnByGame`); the renderer hands the selection
  thread a copy of the compiled-sections grid taken on the render thread
  (`gameDrawsAllSnapshot`), none under a level lock or a DH pack.
- **Result**: unit test (`theNearestHoleInViewPastTheFloorIsKept`). Dev,
  a join of `farfield-test` at 4 chunks from an empty mirror: the disc at
  64 blocks at 5 and 10 s before (`real L0[2, 6, -1] not meshed`), at 251
  and 2,221 blocks after; the whole distance at 20 s both. Not checked:
  the user's pack.

## ADR-165 — Several Minecraft versions: Stonecutter for the game code, modules for whole backends

Status: accepted, 2026-11-18. Settles the open point of ADR-004 (how
several Minecraft versions are built). The user, after 1.0.0: start the
1.21.x ports with 1.21.11, then "Ok pour l'option D".

- **Context**: `core` and `api` import no Minecraft type and do not change
  between versions. `common` is not a thin adapter: 76 files, 24,600 lines,
  46 of them importing `net.minecraft`, 9 touching `RenderSystem` or
  Blaze3D, 20 mixins (12 for Iris and Sodium). The loader projects hold 9
  files. Between 1.21.1 and 1.21.11 the game reworks its shaders (1.21.2),
  Blaze3D (`GpuDevice`, `RenderPipeline`) and NBT (1.21.5), then its GUI;
  26.1 is 1.21.11 without obfuscation, on Java 25.
- **Options weighed**:
  - One git branch per version: no tooling, but every fix ported N times,
    `core` included, and two histories for the progress logs and ADRs.
  - Stonecutter everywhere: one source tree, but a whole backend (Vulkan,
    ADR-007) written in conditional comments would be unreadable.
  - One `common` module per version over a neutral `common-base`: plain
    Java, but a refactor of 24,600 lines before the first gain, an
    interface per Minecraft type touched, and mixins copied per version.
  - One jar for every 1.21.x through reflection: ruled out by the 1.21.5
    rendering rework.
- **Decision**:
  - `core` and `api` stay as they are, built once, Java 21 bytecode while a
    supported version runs Java 21.
  - `common` and the loader projects go under **Stonecutter**: one source
    tree, one build node per Minecraft version, the differences in
    conditional comments and token replacements (renamed classes, mixin
    targets, NBT accessors, shader and Blaze3D calls).
  - A part that differs as a whole between versions becomes a **module of
    its own** behind an interface, never a Stonecutter block: the rule is a
    file whose conditional blocks would cover most of it. The first known
    case is the Vulkan backend for 26.x (ADR-007).
  - Supported versions: **1.21.1 and 1.21.11**, each on NeoForge and
    Fabric. A version in between (1.21.4, 1.21.8) only when asked for.
  - Version-specific dependencies (Iris, Sodium, Mod Menu, Parchment,
    NeoForm, Loom, ModDevGradle) are properties of each version node.
  - Jars keep the Minecraft version in their name
    (`farfield-<loader>-<mc>-<version>.jar`); `release.yml` publishes every
    node's jars with their own game versions.
  - LOD stores stay readable across a world upgrade: their block states and
    biomes are kept as text keys (`block_states.txt`, `biomes.txt`), so a
    1.21.11 game gives new blocks new ids and reads the old ones as they
    are. A key the newer game no longer knows falls to the resolver's
    unknown path; the spike checks that path does not drop the section.
  - The stream protocol stays in `core`, one version for every node: the
    client and the server already run the same Minecraft version.
  - CI boots a dev server per node to `Done` with no `Mixin apply failed`,
    since a broken mixin target only shows at boot.
- **First step, a spike**: Stonecutter on 1.21.1 alone with no change of
  behavior (both jars still build and the dev clients and servers still
  boot), then a 1.21.11 node; its compile errors size the port. The spike
  also checks Stonecutter works with the Groovy `buildSrc`, or converts the
  settings and the controller to the Kotlin DSL.

## ADR-166 — The renderer checks the functions it calls, not OpenGL 4.6

Status: accepted, 2026-11-19. Amends ADR-007 (OpenGL 4.6 first) on how the
renderer decides it can run. The user, on NeoForge 1.21.11's early window:
"il n'y a pas d'autres solutions pour qu'on récupère le bon contexte
OpenGL 4.6 ?", then "go détection".

- **Context**: up to 1.21.1 FML's early window tried OpenGL 4.6 down to 3.2
  and kept the highest. Since FML 7.0.4 (PR #262: "Mods are supposed to just
  use the extension capability detection and use the features directly")
  it asks for exactly vanilla's version, 3.3 core since 1.21.9, before any
  mod loads; the game takes that window over. With `earlyWindowControl =
  true`, the default, the renderer's `caps.OpenGL46` test turned the LODs
  off for every NeoForge 1.21.11 player. Distant Horizons 3 draws through
  the game's own GPU device; Voxy (Fabric) runs in the game's 3.3 context
  and tests function pointers, its shaders in `#version 460 core`.
- **Decision**: `GlFeatures.missing` lists the functions the renderer calls
  (direct state access, indirect draws and counts, compute, texture storage,
  copies and clears, blending per draw buffer, timer queries, fences) and
  the LODs turn off only when one is missing, naming it. The indirect count
  and the per-buffer blend fall back to their ARB entry points
  (`ARB_indirect_parameters`, `ARB_draw_buffers_blend`) when the context has
  no 4.6 or 4.0 one. The shaders keep `#version 460`. A context under 4.6
  logs `LOD rendering on an OpenGL <version> context`. `WindowMixin` still
  asks for 4.6 where it can (Fabric, NeoForge without its early window).
  Rejected: closing FML's window to make a 4.6 one (the user: "un peu
  bancal"; NeoForge's loading overlay reads a texture of FML's context).
- **Result**: dev, NeoForge 1.21.11 with FML's early window (OpenGL 3.3.0,
  NVIDIA 621.01): 428 sections drawn, as on a 4.6 context, draw counts from
  the ARB entry point; `-PearlyWindow` keeps the early window in an agent's
  run for this check. Not checked: AMD and Intel drivers, Iris on 3.3.

## ADR-167 — Beside another LOD mod, Farfield's renderer stays off

Status: accepted, 2026-11-19. The user, after his PC went down in a
1.21.11 Fabric pack that shipped Distant Horizons beside Farfield: "go
détection de Distant Horizons et aussi de Voxy tant qu'à y être, autant
essayer de détecter le plus de mod concurrent et sortir avec grâce au lieu
de provoquer des blue screens".

- **Context**: the pack (Iris 1.10.5, the Reverie pack with only a DH
  contract, Distant Horizons 2.4.5 with distant generation, Farfield at the
  world border's distance) bug-checked Windows with `0x10E`
  (VIDEO_MEMORY_MANAGEMENT_INTERNAL, parameter `0x37`) at the first frame
  after joining a new single player world. The game log stops at `Joined
  server`. Farfield had taken the pack's DH contract (`DHCompatMixin` into
  Iris's `DHCompat`, which DH itself drives) while DH drew too. Only Voxy
  was detected before, and only to skip the Iris mixins. The dump was not
  read (no debugger here); the user: "le pc ne faisait rien d'autres à ce
  moment".
- **Decision**: `RivalLodMods` finds Distant Horizons
  (`com/seibel/distanthorizons/api/DhApi.class`) and Voxy
  (`me/cortex/voxy/client/VoxyClient.class`) as resources, so none of their
  classes load and the check runs in a mixin config plugin. With one
  installed, the Iris mixins are not applied and `LodRenderer.init` turns
  rendering off before any GPU resource is made, logs `LOD rendering
  disabled: <mod> is installed`, and tells the player once in the chat
  (`farfield.rival_lod_mod`, both lang files). The integrated or dedicated
  server's side is left as it is. A new rival is one more line in the list.
- **Result**: dev, Fabric 1.21.11 with Distant Horizons 2.4.5 (its auto
  updater off: its update prompt held the first run at the title screen):
  the warning and the chat line, 0 sections drawn, Distant Horizons drawing
  alone. Not checked: Voxy, NeoForge, the user's pack again.

## ADR-168 — Beside another LOD mod, all of Farfield stays off

Status: accepted, 2026-11-19. Amends ADR-167, which turned off the
client's rendering only. The user: "coupe aussi le côté serveur à côté de
DH. En gros, on coupe tout si jamais on détecte un autre mod concurrent.
ça sert à rien de prendre des ressources si on ne les utilisera pas", and
"Il faut parcontre toujours logger et avertir dans le chat".

- **Decision**: `Farfield.init` returns false beside a rival
  (`RivalLodMods`): it logs `Farfield stays off: <mod> is installed ...`,
  starts no CPU stats thread, and each loader's entry point then registers
  nothing (server lifecycle and ticks, chunk events, commands, the stream
  payload, the client's ticks, key and commands; Sodium's pages are not
  registered). The mixins still apply: the renderer's `init` turns
  rendering off and tells the player in the chat (ADR-167), the fog mixin
  leaves the game's fog alone, the others find no pipeline running.
- **Result**: dev, Fabric 1.21.11 with Distant Horizons 2.4.5: the `stays
  off` line, the chat line, and no LOD store, pipeline, preview or
  streaming line. Not checked: NeoForge, Voxy, a dedicated server.

## ADR-169 — The pack's GPU hang was not Farfield's: the rival rule stays

Status: accepted, 2026-11-19. Corrects the cause ADR-167 gave; ADR-167
and ADR-168 stay as they are. The user: "Ok le pack sans Farfield plante
aussi."

- **Context**: in the same pack (Distant Horizons 2.4.5 with distant
  generation, Iris 1.10.5, Reverie Alpha v0.5 through its DH contract), a
  new world crashed again with Farfield off (ADR-168: no store, preview or
  renderer): an NVIDIA TDR (`A TDR has been detected`, error code 7) and
  `javaw.exe` failing in `nvoglv64.dll`, a second after the world's first
  shaders loaded. Then the pack without Farfield's jar crashed too. The
  first crash (bug check `0x10E` at the same moment) is most likely the
  same GPU hang, from which Windows did not recover.
- **Decision**: the crash is the pack's (DH and that shader pack), not
  Farfield's. The rival rule of ADR-167 and ADR-168 stays: two LOD mods
  still do the same work twice, and two engines over Iris's DH contract
  were never tested.

## ADR-170 — 1.21.11 in a real pack: C2ME's densities, Sodium's fog, the chunk fade

Status: accepted, 2026-11-19. The user, in his 1.21.11 Fabric pack (Sodium
0.8.4, C2ME 0.3.6, shaders off): "la preview ne se charge pas, les LOD au
deco reco sont affiché bizarrement et le brouillard vanilla est toujours là".

- **Preview**: every tile failed (1,299 in the log) with C2ME's density
  function compiler: its compiled functions refuse a visitor that wraps
  their nodes (`Unsupported transformation on Wrapping node`), which the
  per-column caches are, and hide their branches from the cave cut (0 cave
  branches instead of 1). `ColumnDensity.vanilla` reads a C2ME-compiled
  function through the tree it was compiled from (its `getFallback`, by
  reflection), for the caches and for `UncutDensity`; a function that
  still refuses is read as it is, without caches, and logged once.
- **Fog**: Sodium 0.8 reads the frame's `FogData` for its own terrain
  shader; the 1.21.11 fog mixin changed only the values uploaded, so the
  game's terrain kept vanilla's fog under Sodium. The mixin now changes
  `FogData` once the game has filled it (after `renderDistanceEnd` is set).
- **Reconnect**: since 1.21.9 a section the game builds fades in over the
  Chunk Fade time (0.75 s by default; Sodium 0.8 does it too), and the LODs
  gave way as soon as it was built: the sky showed through the fading
  terrain, white patches over whole areas after a reconnect. The LODs now
  give way once the section has been built for the Chunk Fade time
  (Sodium) or is fully opaque (vanilla, `getVisibility` at 1).
- **Result**: dev, Fabric 1.21.11 with Sodium 0.8.14 and the pack's C2ME:
  `C2ME's compiled density functions read through their original trees`,
  `1 cave branch`, no tile failed (the test world's tiles were cached, so no
  new tile built); no vanilla fog ring under Sodium. Not checked: new tiles
  under C2ME, the fade on a reconnect (the user's pack).

## ADR-171 — Minecraft 26.x: 26.1.2, 26.2 and 26.3 on Java 25, built unobfuscated

Status: accepted, 2026-11-19. Continues ADR-165 for 26.x. The user picked
the versions: "26.1.2, 26.2 et 26.3" (26.4 is still a snapshot).

- **Context**: 26.1 ships unobfuscated (Mojang's names, no mappings) and
  runs Java 25. Fabric's Loom 1.19 builds both kinds of version from one
  jar (the plugin `net.fabricmc.fabric-loom` without remapping,
  `net.fabricmc.fabric-loom-remap` with it), but runs on Java 25 and Gradle
  9.8 or later only. Parchment publishes nothing for 26.x. Sodium 0.9, Iris
  1.11, NeoForge, Fabric API and Mod Menu exist for all three versions.
- **Decision**:
  - **Build**: Gradle 9.9.1, its daemon on Java 25
    (`gradle/gradle-daemon-jvm.properties`, provisioned through foojay when
    missing), Loom 1.19.4. A version's `java_version` comes from its
    `versions/<mc>.properties` (25 from 26.1; `core` and `api` stay Java
    21 bytecode). From 26.1 the Fabric nodes apply Loom without remapping,
    put mods on the plain configurations and have no mappings; the 26.x
    nodes have no Parchment.
  - **No refmap**: since Loom 1.19 the remapped 1.21.x jars carry the
    intermediary names in their mixins themselves (checked in the 1.21.1
    jar: `method_12010`, `field_45616`); the refmap and its configs go.
  - **Versioned folders**: a node takes the `src/versioned/<version>/`
    of the newest version not above its own, so `src/versioned/26.1/`
    serves 26.1.2 and 26.2; a version gets its own folder only when one of
    its files must differ. Files there call version-dependent code through
    the compat classes, never directly, since Stonecutter does not process
    them.
  - **The GL backend's classes are package-private from 26.1**: accessor
    mixins by name (`GlDevice`, `GlCommandEncoder`, `GpuDevice.backend`);
    from 26.2 the raw draws make their own framebuffers, one per pair of
    target textures, dropped once the game closes one.
  - **LOD stores across the upgrade**: 26.1 keeps the vanilla dimensions in
    `dimensions/minecraft/<name>` and moves only its own folders; a store
    left at the 1.21.x place (`farfield`, `DIM-1/farfield`,
    `DIM1/farfield`) moves to the new one when the dimension opens, and an
    emptied `DIM-1` or `DIM1` goes.
  - **26.3** reworks world generation (the surface rules become
    `levelgen/material`, the density functions move to
    `levelgen/densityfunction`) and moves the GPU API into Renderpearl
    (`com.mojang.renderpearl`). The noise preview's files that read those
    internals become versioned files for 26.3 (ADR-165's rule).
- **Result (26.1.2 and 26.2)**: all six jars of 1.21.1, 1.21.11 and 26.1.2
  build, and 26.2's; dev servers boot to `Done` on both loaders of 26.1.2
  and 26.2 with no exception and no mixin failure; a 1.21.1 world upgraded
  to 26.1.2 moved its two stores (`LOD store of minecraft:the_nether moved
  from DIM-1\farfield`) and read them; chunks saved by 26.1.2 and 26.2 read
  back by the import (324 chunks, 0 failed). Not checked: the dev clients
  (the renderer's mixins, the GL path, Sodium and Iris), the shipped jars
  in a real 26.x install, CI on Java 25.
- **Clients (2026-11-19, later)**: the user: "teste dans un premier temps. On
  sécurise les deux premières versions avant de se lancer sur le gros
  morceaux". What the dev clients showed and what changed:
  - **26.2 draws with reversed depth** (clip control zero to one, depth
    cleared to 0, tests greater or equal). The LODs keep their own
    convention: their draws put back 26.1's clip control and clear the
    target's depth to 1, then restore the game's clip control and clear the
    depth to the game's value; the shaders' "the game drew here" test
    compares with that value (`FARFIELD_GAME_CLEAR_DEPTH`).
  - **26.2 renames the level renderer's hooks** (`render`,
    `invalidateCompiledGeometry`, `resetLevelRenderData`) and its encoder
    keeps the vertex array it set up last: `src/versioned/26.2/`, and the
    raw draws clear that cache as they do the last program.
  - **26.2's surface rules context** takes the possible biomes, last,
    instead of the registry.
  - **NeoForge 26.2 warns about `logoFile`** and holds the game on its
    loading warning screen: the key is per version (`neoforge_logo_key`,
    `iconFile` from 26.2).
  - **Rehearsal** builds for 26.1.2 and 26.2 (the window's focus is the
    window's since 26.1), answers the upgrade questions a 1.21.x test world
    asks in 26.1 (backup, then join), and logs each screen a run meets.
  - Checked, minimized runs, both loaders of both versions: the world opens,
    `LOD renderer ready` on the OpenGL 3.3 context with its 4.x extensions,
    429 to 455 sections drawn, the day and night views, the level colors, the
    settings screen's tabs; on 26.2 the frame with the LODs on matches 26.1.2's
    and comes back after `render off` then `on`. No exception, no mixin failure.
    Not checked: Sodium 0.9, Iris 1.11 and shader packs on 26.x, the user's
    installs.


## ADR-172 — A running pregeneration keeps an empty dedicated server ticking

Status: accepted, 2026-11-20. Found by the 26.x dev server checks after the
user's "fais les test qu'il reste".

- **Problem**: from 1.21.2 the game stops ticking a dedicated server left
  empty for `pause-when-empty-seconds` (60 by default, "Server empty for 60
  seconds, pausing"). The preview's planner (ADR-123, ADR-126) runs on the
  server's ticks, so a pregeneration, meant for an empty server, stopped a
  minute in on 1.21.11 and 26.x: 55 of 64 level-0 tiles then nothing for
  minutes (26.2), the workers idle in a thread dump (26.1.2). 1.21.1 has no
  such pause.
- **Decision**: while a pregeneration task is running, the server does not
  pause when empty (`DedicatedServerMixin` makes `pauseWhenEmptySeconds`
  return 0, listed in the mixin configs of 1.21.11 and later); once no task
  runs, the server's own setting applies again. Logged on each change.
  Driving the planner from a thread of its own was set aside: the planner
  reads the levels and their players on the server thread.
- **Also found in the same checks**: the 26.2 surface rules context takes
  `updateY(stoneDepthAbove, stoneDepthBelow, waterHeight, blockY)` (four
  ints): the preview's column-by-column rules failed to resolve on 26.2 and
  fell back to the stand-in chunks; and since 26.1 water's biome color is
  its fluid model's tint source, so LOD water was baked grey (looks bake 2).


## ADR-173 — A client API: the LOD depth for mods that draw over the far terrain

Status: accepted, 2026-11-20. Makes the `api` project public (ADR-006).

- **Context**: a player asked for compatibility with Create: Sky
  (https://www.curseforge.com/minecraft/mc-mods/create-sky, NeoForge 1.21.1,
  All Rights Reserved), which replaces the clouds with 3D clouds, cloud
  shadows and light shafts. Next to Farfield its clouds stopped short of the
  horizon, cast no shadow on the LODs and were drawn over every LOD pixel: the
  LODs draw with their own depth range, then the main depth is cleared for the
  game's terrain, so a mod that reads the depth after the level sees sky where
  the LODs are. The mod sizes its clouds from the vanilla render distance and
  reads Distant Horizons' depth, matrices and distance when that mod is there;
  run alone at a render distance of 32 it shows the shadows a player expects.
  The user: "une fois livrée, la compatibilité serait du ressort du créateur de
  Create Sky".
- **Decision**:
  - **`FarfieldClientApi`** (`api`, package `io.lakio.farfield.api.client`,
    `FarfieldApi.API_VERSION` 1): `requestLodDepth(modId)` once, then
    `lodFrame()` each frame, a `LodFrame` with `active()`, `depthTexture()`
    (a depth texture the size of the main target, 1 where no LOD drew),
    `reverseZ()` and `zeroToOne()` (false on every version: the LODs keep
    OpenGL's default convention, ADR-171), `inverseViewProjection(float[16])`
    (normalized device position to a camera-relative position in blocks) and
    `viewDistance()` (the farthest LOD geometry drawn, in blocks). The state
    behind it lives in `api.internal` (not API), written by the renderer.
  - **Cost only when asked**: after the opaque LODs drew and before the main
    depth is cleared, `LodDepthShare` copies the depth (`glCopyImageSubData`,
    same sized format as the game's) into a texture of its own, once a mod
    asked. Logged: `LOD depth shared with <mods>`, then the size and format on
    the first copy; a failed copy logs `LOD depth not shared` and stops.
  - **The matrix**: `LodDepthMath` (`core`, unit tested) builds the LODs'
    view-projection as `lod.vert` does (the game's x, y and w, the depth row
    over the LODs' own near and far planes), whatever the game's own depth
    row, reversed on 26.2.
  - **Not shared**: under a shader pack (`active()` stays false; the packs'
    LOD paths have their own depth), and the translucent LODs (water writes no
    depth).
  - **Consumers write their own bridge**: Farfield never patches another mod.
    The check against Create: Sky used a test-only bridge mod outside the
    repository, playing the part of the other author's code; the mod's own jar
    was not modified.
- **Result**: dev, NeoForge 1.21.1, 3840x2019, Farfield + Create: Sky 0.1.0 +
  the test bridge: `LOD depth shared: 3840x2019, depth format 0x81a6`, the
  bridge read texture 66 and 4,104 blocks. The clouds reach the LOD horizon,
  distant LOD mountains stand in front of the clouds behind them, the cloud
  shadows fall on the LODs and carry on across the vanilla edge. The LOD
  renderer's times did not move (313 against 342 us on the render thread,
  2,191 against 2,224 us on the GPU, same view). The frame rate fell from 251
  to 209 fps and from 219 to 157 at the high view: Create: Sky now draws its
  far and horizon clouds, as it does beside Distant Horizons. All 8 jars build
  (1.21.1 to 26.2); `LodDepthMathTest` passes, a reversed infinite projection
  included. Not checked: 26.x and Fabric in a game (no consumer exists there),
  draw distances above 4,096 blocks with the other mod's far clouds.


## ADR-174 — The client API's view distance: the geometry drawn, not the setting

Status: accepted, 2026-11-20. Amends ADR-173.

- **Context**: in the user's Cobblemon pack (NeoForge 1.21.1, Sodium 0.8.13,
  Iris without a shader pack), with Create: Sky and the test bridge, the
  bridge logged `33554440 blocks`: `LodFrame.viewDistance()` returned the
  renderer's `drawnExtent`, which is at least the draw distance setting, and
  the pack runs it at its maximum, 33,554,432. Nothing is drawn that far; a
  consumer that scales an effect by the distance (Create: Sky fades over 45 to
  85 % of it) never shows it. The user on the noise preview: it looks like
  LODs, so it counts.
- **Decision**: `viewDistance()` is the farthest geometry of the last applied
  draw list, the preview sections included (they are in the same list and
  write the same depth), plus the reselection step, capped by `drawnExtent`.
  Until a list with geometry is applied the frame stays inactive. Logged:
  `LOD depth shared: view distance N blocks`, again each time it moves by a
  quarter. The depth range and the packs' LOD distance still follow
  `drawnExtent` (ADR-140, ADR-141). The API doc also tells authors that the
  game turns its clouds off below 4 chunks, a common setting with Farfield
  (the user's pack check: no clouds below 4); keeping them on is the
  consumer's call, as Create: Sky already does for Distant Horizons.
- **Result**: the user's pack, same setup: `view distance 95 blocks` on the
  first frame with geometry, then 4,634 blocks 6 s in and 31,977,114 at 18 s.
  With the preview on and the setting at its maximum, the preview's coarsest
  tiles do reach that far, so the announced distance stays that large in this
  setup (the user: the preview looks like LODs, so it counts); it differs
  from the setting while the LODs load and with the preview off. A consumer
  tuned for a shorter range caps it on its side, as the API doc says.


## ADR-175 — The preview's fluid mask hides its ice faces too

Status: accepted, 2026-11-22. Amends ADR-055 for the preview's mask.

- **Context**: the user, over a frozen lake in the test world: "la ligne
  droite qui traverse le lac. La teinte de la glace LOD au delà est ok. Donc
  c'est l'ADR 55 qui a été cassé ou un truc lié". The line, measured: LOD
  geometry (gone with `render off`, there with level colours), 1 block of
  ice wall seen at a grazing angle, 10 to 16 RGB levels lighter, exactly on
  z = 240, the border between the last real chunk (stored terrain to z 239)
  and the preview's first chunk (positions projected on the ice plane with
  the spectator's flying field of view, 77 degrees; the vanilla edge falls on
  176.4 the same way). Not the stored data (ice at y 62 over water, uniform),
  not the real mesh (the real sections meshed alone show no wall there), not
  an overlap (the column report gives the real section and not the preview
  quads in the real chunk, the preview's and not the real ones beyond).
  The cause: in a real chunk the preview fills its columns with the fluid
  mask up to the real fluid's top, ice included (the chunk's fluid top is
  63), so it draws no wall toward real water; but the mask is a fluid, and
  since ADR-055 a translucent voxel hides only its own kind, so the
  preview's ice showed its face against the mask: an ice wall along every
  real frozen sea's border with the preview, seen through the real ice.
  A unit test reproduced it (`Quad[-Z at 0,19,10 ... material 12]`).
- **Decision**: `MaterialClassifier.hidesTranslucent`: a translucent
  material that hides every translucent neighbor, fluid or not. Only the
  preview's fluid mask has it (`MaterialTable.packMaskFluid`, from
  `BlockKeys`); the coarse levels' wrapper classifier passes it on. In a
  section that holds both kinds, the mesher adds those voxels to what hides
  the non-fluid kind (`BinaryGreedyMesher`, rows and columns kept only when
  such a voxel is there). The preview's land still shows its faces against
  the mask, and real shores (ice beside water) keep both faces.
- **Result**: unit test `previewIceShowsNoWallTowardARealFrozenLake`
  (failed before, passes); `core` 283 tests pass; all 10 jars build.
  NeoForge 1.21.1 dev client, same two views as before (48, 100, 40 facing
  yaw 20 pitch 15; 48, 160, 40 facing south pitch 30): the line's pixels go
  from 122/153/215 back to the ice around (112/137/201); over the whole
  frames, the line is the only change in the LODs (the rest: clouds moving,
  water animation and the game's own dashes near the camera). Not checked:
  Fabric, Sodium, 26.x, coarse levels in a game (the same mask and rule).
  Unrelated and left: dashed pale strips on vanilla's own frozen lake (seen
  without Farfield too), the thin band at the vanilla edge (ADR-055's).


## ADR-176 — Translucent quads far to near inside a section

Status: accepted, 2026-11-22. Amends ADR-055 ("quads inside one section are
not sorted").

- **Context**: GitHub issue #1 ("Ice seems to show the wrong faces /
  projecting in wrong order?"). Its captures are inside the vanilla render
  distance, but the LOD side had the flaw ADR-055 left: a section's
  translucent groups were drawn -X, +X, -Y, +Y, -Z, +Z, each in the
  mesher's order (planes rising). The Z walls of an ice sheet's edge, under
  the water's top, blended over that top; inside a negative group the
  nearest plane came first.
- **Decision** (`core/mesh/TranslucentOrder`):
  - At mesh time each translucent direction group is sorted far to near:
    positive faces by rising plane, negative faces by falling plane; on one
    plane of an upward group, the lower fill first (a water top under the
    ice top beside it). Back faces are culled, so for every face that shows
    the camera is on its front side: that order holds for any camera,
    with no sort per frame.
  - At draw time a section's groups go sides first (X, then Z), then the
    horizontal faces, those facing the camera last (camera above or below
    the section's middle). Translucent voxels are mostly thin horizontal
    layers (the sea, ice over it) whose walls stand under the top seen over
    them. Not exact between directions in general (glass walls rising
    above a translucent floor); sections stay far to near as before.
  - Ranges that follow each other in the buffer still share one command.
- **Checked**: unit tests `TranslucentOrderTest` (every group far to near
  for 225 camera positions per direction; the water top under the ice top;
  the group order). Fabric 1.21.1 dev client, A/B on one build with a
  temporary switch (removed), 2560x1440, render distance 2, three views
  (2394, 126, -162 facing 31, 18; 2394, 100, -162 facing 70, 35; -80, 85,
  160 facing 90, 30): 10,000 to 22,000 pixels change, all on LOD ice edges
  over open water; the edge walls now show tinted by the water in front of
  them with a thin strip above it, as vanilla, where they showed bright over
  the water. The vanilla area and everything opaque are unchanged. Not
  checked: NeoForge, Sodium, shader packs (`voxy_translucent` takes the same
  commands), 26.x in a client.

## ADR-177 — Minecraft 1.20.1 on Forge and Fabric, the engine at Java 17

Status: accepted, 2026-11-22. Continues ADR-165 (several Minecraft versions)
and amends it on the engine's bytecode level. The user, after 1.1.0: "C'est
parti lance le portage"; on the plan's three questions, "Ok ça me va on
fixe ça dans le plan", "Oui si pas de régression", "Oui on peut faire en
deux temps mais la 1.20.1 devra sortir avec les shader compatibles".

- **Context**: 1.20.1 runs Java 17 and predates NeoForm (1.20.2) and the
  NeoForge API. NeoForge for 1.20.1 is the 47.1 fork of Forge
  (`net.neoforged:forge`, last build 47.1.106, May 2024), with Forge's
  packages, and loads Forge 1.20.1 jars. Forge itself goes on (47.4).
  GeckoLib's CurseForge files show the path: a `neoforge-1.20.1` jar up to
  4.4.9, then the `forge` jar alone. A spike (`docs/plans/port-1.20.1.md`)
  compiled `api` and `core` at `--release 17` with no change and a
  `common` node against MCP 1.20.1 with 50 errors in 14 files.
- **Decision**:
  - 1.20.1 ships two jars: **Forge 47.4** (a `forge` loader project, nodes
    for 1.20.1 only) and **Fabric**. The `neoforge` branch has no 1.20.1
    node. The Forge jar is tagged for NeoForge on the stores only once it
    ran on NeoForge 47.1.106; a NeoForge 1.20.1 jar of its own only if
    that fails and a pack needs it.
  - `common` for 1.20.1 compiles against MCP's Mojang names through
    ModDevGradle's legacy plugin (`net.neoforged.moddev.legacyforge`,
    `mcpVersion`), the other versions keep NeoForm.
  - `api` and `core` compile at Java 17 level (`options.release = 17`) for
    every version: one source, no Java 21 syntax or API in them. The loader
    nodes still compile those sources with their own toolchain, so the
    1.21.x and 26.x jars keep their bytecode (checked: `build` green, class
    version 65 in the NeoForge 1.21.1 jar, 69 in the Fabric 26.3 jar).
  - Shader packs (Iris 1.7 on Fabric, Oculus 1.8 on Forge, with Sodium 0.5
    and Embeddium) come in a second step of the work, but **no 1.20.1 jar
    is released before they work on both loaders**.

## ADR-178 — The preview's features run in the game's own generation region

Status: accepted, 2026-11-24. Extends ADR-079 (the stand-in world).

- **Context**: the user's Fabric 1.20.1 pack logged 957 feature warnings
  in 90 s from the preview's thread, all for lake features. During real
  generation a feature's world is always the game's generation region, and
  mods rely on it: they cast the world to that class, or to an accessor of
  theirs on it, to read its center or its structures (a lake, a geode, an
  ore that stays out of a structure). The stand-in world was a world of its
  own class: those features threw, the preview had none of them, and where
  another mod turns a feature's exception into a warning the preview never
  counted the failure nor left the feature out. Two of the user's three
  packs hold about ten mods that read the region from a feature's world
  (lakes, basalt columns, deltas, vines, magma, geodes, ores kept out of
  structures). The user chose to give those features what they read, over
  leaving them out ("go 2 pour rendre les lacs").
- **Decision** (`SandboxRegion`): the features are given a subclass of the
  game's region that stands over the stand-in world.
  - It is a region by its class only. Every method the game's region
    declares is taken over and answered by the stand-in world, so a feature
    sees the same world as before and nothing of the real region's own
    state (its chunk cache) is read. Its center is the chunk being
    decorated; it holds an empty chunk and, since 1.21, a cache of one
    place and the first generation step, only so the game's class can be
    made.
  - Other mods change the game's region class (a faster chunk lookup,
    light from their own engine). Their changes inside the methods taken
    over never run. Three defaults of the level interfaces they are known
    to give the region their own are taken over too (the chunk at a
    position, the two brightness reads).
  - A level method a mod **adds** to the region's class that this one does
    not take over would run on the real region's empty state. At the first
    stand-in world the class is read once for such a method; when there is
    one, or when the game's region refuses to be made, the features keep
    the plain stand-in world, as before this decision, and the log names
    the cause. One line says which world the features got.
  - The game's constructor already asks the region for its level (1.20.1)
    or its registries (26.3), before the subclass's own field is set: the
    stand-in world of the region being made is held per thread meanwhile.
  - 26.3 included: its region maps its cache at construction, which the
    first step leaves empty.
- **Not chosen**: making the stand-in world itself extend the region (any
  method a mod adds to the region would then replace the stand-in's own,
  with no way to tell); leaving failing features out after their first
  failures (stops the warnings, keeps the preview without lakes).
- **Cost**: one more call per block read or set, and one empty chunk per
  stand-in world. Lakes that used to fail now run; the cost guard
  (ADR-131) still leaves out those that keep nothing seen.
- **Checked** (2026-11-24): the user's Fabric 1.20.1 pack (678 mods, run
  in production from a folder of its own, the preview rebuilt from
  nothing, 170 s): `features run in a generation region over the stand-in
  world`, 0 `errored during placement` lines where the jar before logged
  1,008, `0 features failed`, no new exception; 52,348 light sources kept
  against 51,135 (lava lakes), the cost guard leaving a mod's oil lake out
  of a biome where it keeps nothing seen. The features stage: 273 then
  89 ms a quarter in the first two minutes, against 282 then 73 ms before
  and 321 then 87 ms in another run of the old path: no difference beyond
  the spread between runs. Dev servers, a tile spike over new ground
  (`farfield spike tile at 3000 3000`): the region line and `0 features
  failed` on Fabric 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3, on
  Forge 1.20.1 and NeoForge 1.21.1. `build` of every version green. Not
  checked: a lake seen in a capture of the preview; the NeoForge and
  Fabric 1.21.1 packs; a pack where a mod adds a level method to the
  region (the fallback's first branch; its second ran in the pack on the
  first build, the features as before).

## ADR-179 — No boss fog while LODs are drawn

Status: accepted, 2026-11-25. Amends ADR-033 and ADR-034 (LODs in thick
fog). From issue #3: a player saw no LOD in the End until he set the thick
fog distance to off.

- **Context**: the game has two sources of thick fog, and gives them the
  same treatment: a dimension's own (the Nether) and a boss bar's (the
  ender dragon's, shown to players within 192 blocks of the End's centre
  while the dragon lives). Both end the terrain fog 96 blocks away and
  leave the sky undrawn. ADR-033 and ADR-034 were written for the Nether:
  with the thick fog distance at its default, vanilla, the LODs take the
  game's fog and nothing is selected beyond it. The boss bar's fog fell
  under the same rule, so a new world's End showed no LOD at all from its
  main island, where every player arrives, until the dragon died; the
  owner's own checks in the End, away from the island or after the fight,
  showed them.
- **Decision** (`BossHealthOverlayMixin`): while LODs are drawn, a boss
  bar creates no world fog. The game then sets up the fog, the sky and the
  light of the dimension as it does without the boss, and the LODs follow
  the rule of that dimension: the fog distance in the End, the thick fog
  distance in a dimension whose own fog is thick. One log line each time
  the fog is left out.
  - The game's question (`shouldCreateWorldFog`) is answered, not its
    callers: the fog distances, the sky and the End flash's light all ask
    it, from classes that changed with each Minecraft version (the level
    renderer up to 1.21.1, the fog environment, the game renderer and the
    light map since). One mixin serves every version.
  - With LOD rendering off, or no LOD world, the boss fog stays as the
    game draws it.
  - The thick fog distance now names dimensions only, as its label and
    tooltip already said.
- **Not chosen**: telling the two fogs apart in the fog mixin and moving
  the boss's out like normal fog (the sky stays undrawn, and each version
  needs the dimension's own fog read again); a third fog setting for
  bosses (one more choice for a fog met in one place of one dimension);
  changing the thick fog default (the Nether's haze was the user's choice,
  ADR-033).
- **Cost**: the dragon fight loses its fog while LODs are drawn; the End
  flash lights the sky at its full strength there, as away from the fight.
- **Checked** (2026-11-25, NeoForge dev clients on the test world, its
  dragon alive, the scenario `dev/rehearsal/scenarios/dimension-fog.cmd`;
  the counts are LOD sections drawn). Before, on 1.21.1: 2 under the boss
  bar with the thick fog distance at vanilla (a black frame), 135 with it
  off, 111 out of the bar's range at vanilla; in the Nether 2 at vanilla
  and 93 off. After, on 1.21.1: 135 under the boss bar at vanilla, with
  the far islands, the End's sky and the dragon in the capture and the log
  line once; the four other counts as before. After, on 1.21.11: 185 under
  the boss bar at vanilla and off, 151 out of range, the Nether 2 and 139.
  `build` of every version green. The same day, the same scenario on every
  other dev client (counts under the boss bar at vanilla, then off, out of
  range, the Nether at vanilla and off): NeoForge 26.1.2 181, 181, 149, 2,
  139; NeoForge 26.2 185, 185, 152, 2, 139; NeoForge 26.3 176, 176, 148, 2,
  139; Fabric 1.20.1 161, 161, 149, 2, 136; Fabric 1.21.1 140, 140, 109, 2,
  83; Fabric 1.21.11 178, 178, 150, 2, 139; Fabric 26.1.2 and 26.2 185,
  185, 152, 2, 139; Fabric 26.3 176, 176, 148, 2, 139; Forge 1.20.1 161,
  161, 149, 2, 136; Fabric 1.21.1 with Sodium 0.8.13 139, 139, 109, 2, 87;
  Fabric 1.21.11 with Sodium 0.8.14 153, 153, 150, 2, 127. Each run: the
  log line once, no `Mixin apply failed`, no crash report. Not checked: a
  shader pack, the fight itself (the dragon's breath, the End flash), a
  player's pack, a production jar in game.

## ADR-180 — Floating ground of two layers is not joined

Status: accepted, 2026-11-28. Amends ADR-159 (the undersides of floating
ground). The user, in his pack's End (Nullscape): the far islands, in
preview, show "beaucoup trop de relief" beside the real ones.

- **Context**: a tile holds one top and one underside per sample. Between
  two samples with ground the preview interpolated both, and a voxel
  column took the highest top and the lowest underside of its footprint,
  whatever the height between the two slabs. Where an island floats over
  another (Nullscape stacks them, 100 blocks and more apart), the block
  between a sample of each became a ramp, and the column over both a solid
  wall from the lower island to the upper one: towers and curtains where
  the real terrain has the void. The samples themselves were right: on
  195,608 real columns of a Nullscape world, the level-0 tiles' tops
  differ from the chunks' by 3.7 blocks on average.
- **Decision**: two slabs more than a sample's spacing apart in height
  (`PreviewTile.layerGap`, 4 blocks at level 0, doubling per level) are
  two layers and are not joined.
  - Between samples (`PreviewTile.floatCorners`): a place takes the layer
    of the cell's corner nearest to it, and the corners of other layers
    count there as corners without ground do since ADR-159: the layer
    thins toward its own middle level. An island's edge thus ends half way
    to the next sample, where the other island's begins.
  - In a voxel column (`PreviewVoxels.columnHeight`): the column is the
    layer of its highest point, down to the lowest underside the layer
    reaches in the footprint. The lower island loses the columns it
    shares with the upper one's edge.
  - Slabs nearer than the spacing stay one piece, so a thin slope whose
    samples do not overlap is still a slope.
  - The tiles do not change: no new format, no new protocol, nothing to
    rebuild. A sample still holds one layer, the highest: the part of a
    lower island right under an upper one is not stored and not drawn.
- **Not chosen**: several slabs per sample (a new tile format, and the
  surface search of a column, about 5 s a quarter under Nullscape,
  would run once per layer); splitting on any gap between slabs (a thin
  slope at a coarse level, whose samples are 64 blocks apart and more,
  would break into steps).
- **Checked** (2026-11-28): core tests that failed first (a block between
  two layers read 56 to 66 for islands at 30 to 39 and 100 to 109; 463
  blocks stood in the gap at 1 block a voxel; a view cut from a level-1
  tile held a sample at 65 to 75) and pass now, with one that a thin slope
  stays whole; the 290 core tests green. NeoForge 1.21.1 dev client with
  Nullscape, the test seed, the same two views of the End (from 700, 170,
  384 facing east, and from 0, 197, 0) before and after, then with the
  zone's chunks real: the towers and curtains between stacked islands are
  gone, the islands float in layers as the real ones do. Not checked: the
  cost of a preview mesh job (no line of the run before to compare with),
  the other Minecraft versions and Fabric (the code is in `core`), the
  user's pack, a tall mound that stays in both views outside the real
  zone.


## ADR-181 — The LODs' depth in the game's own, for other mods' effects

Status: accepted, 2026-11-30. Extends ADR-173 (the client API); amends
ADR-034 where a fog another mod had changed was left alone.

- **Context**: players asked for compatibility with Living Horizons
  (https://www.curseforge.com/minecraft/mc-mods/living-horizons, All Rights
  Reserved, Minecraft 1.20.1, 1.21.1 and 26.3): haze, light shafts, sun glare
  and shading without a shader pack. Beside Farfield (its 1.14.2, NeoForge
  1.21.1, render distance 8, its default settings) nothing of the LODs
  showed: a frame was the same with the LODs on and off, at the snowy spawn
  and over a temperate forest. Two causes, each seen alone:
  - Its effects are a pass at the end of the level that reads the game's
    depth, where the LODs are sky (the context of ADR-173). With its two
    distance fog settings off the LODs showed, crisp and saturated behind
    a hazed game terrain, with a band of mist on the edge between them.
  - Its fog: it changes the game's terrain fog once the game has set it up,
    as Farfield does, and ran after Farfield. The fog Farfield had moved out
    came back to the edge of the game's terrain, and the LODs, which take
    the game's fog once Farfield moved it, were drawn in full fog.
  ADR-173's API does not help here: the other mod does not know Farfield,
  and its shader would have to change. The user chose when this is on:
  "Auto + API", with a setting to force it.
- **Decision**:
  - **The depth, written back** (`LodDepthStamp`): at the end of the level
    (the return of each version's level renderer mixin), one screen pass
    writes the LOD depth kept by ADR-173's copy into the game's depth
    buffer. No color; the depth test keeps what is nearer, so the game's
    terrain, clouds and entities keep their depth. The value is in the
    game's own depth range: the LODs keep the game's clip x, y and w, so w
    comes back from the LOD depth alone, and the game's clip depth from a
    row computed each frame (`LodDepthMath.gameDepthRow`, in `core`),
    whatever the game's projection carries (view bobbing, 26.2's reversed
    depth over a zero-to-one clip range, tested less on one side, greater
    on the other).
  - **The far plane does not move**: LODs beyond it are written a few
    depth steps before the far value (`FAR_MARGIN`), so they read as land
    at about the far plane's distance, not as sky. An effect that grows
    with the distance stops growing there; a mod that needs the true
    distance reads ADR-173's frame.
  - **When** (`depth_for_mods` in `farfield-client.properties`: auto, on,
    off; Depth for Other Mods on the settings screen; `/farfield
    moddepth`): on automatic, once a mod asked
    (`FarfieldClientApi.requestGameDepth(modId)`, an addition, the API
    version stays 1) or a mod known to read that depth is installed (a
    list in `LodDepthShare`: Living Horizons). Never under a shader pack:
    the packs' LOD paths have their own depth. Logged: `LOD depth for other
    mods on: <why>` and `off`, the first write, and with the performance
    logs its cost every 10 s.
  - **The fog, after the other mods** (1.20.1 and 1.21.1): the fog mixin
    runs after theirs (priority 1500). A terrain fog that ends in the last
    tenth before the far plane, the game's own or a mod's, hides the edge
    of the game's terrain and moves out to the LOD fog distance (ADR-034).
    A mod's fog that ends closer is the thick air it wants (a storm, a
    swamp): it stays, and the LODs take it as they take water's, where
    they kept their own far fog behind it before. Blindness and darkness
    are told by the effect on the player, not by the fog's values.
  - **Other authors**: `docs/api/client-api.md` and the listing's For mod
    developers section give the two ways, this one first.
- **Not chosen**: the other author's side alone (he is not known to want
  it, and players asked now); a mixin into the other mod or a change to
  its jar (ADR-173: never); always on (a copy and a pass per frame for
  every player, with no reader in most installs); the LOD depth left in
  the game's depth during the level (the LODs lie under the game's terrain
  at the hand-off and would fight it, which is why ADR-011 clears it);
  moving the game's far plane out (the game's own depth precision goes
  with it).
- **Checked** (2026-11-30, dev clients, minimized, 854x480, the test
  world, `LOD depth written into the game's depth at the end of the level`
  in every log):
  - Living Horizons 1.14.2 at its defaults, NeoForge 1.21.1, Fabric 1.21.1
    with Sodium 0.8.13, Fabric 1.20.1: its haze now runs over the LODs to
    the horizon without an edge, by day, at a low sun and at night, over
    the forest by -925, 150, 1390 and at the snowy spawn. `moddepth off`
    in the same run brings the edge back (hazed game terrain, crisp LODs,
    a mist band at the spawn); `render off` shows its fog alone.
  - A temporary probe (removed) read the game's depth at 48 x 27 points
    before and after the write, every 5 s: every LOD point where the game
    had drawn nothing was written (396 of 396 and the like, 20 to 36
    readings a run), no sky point changed, no GL error; the distance the
    game's projection reads back is 0.9993 to 1.0007 of the LODs' own on
    1.20.1 and 1.21.1, 1.0000 on NeoForge 26.3 (reversed depth, the
    setting on, no reader). Game points nearer than the LODs kept their
    depth, but for 1 point once on 1.21.1 and 94 points in one reading on
    26.3, while the terrain loaded.
  - NeoForge 26.3, the setting on and off at one view: 1,244 of 409,920
    pixels differ, one by more than 16 levels (the water's animation): the
    write changes nothing on screen without a reader.
  - Cost at 854x480, 1.21.1: 5 to 14 us on the render thread and 2 to 12 us
    on the GPU per frame for the pass; the depth copy of ADR-173 is not in
    these figures. At 3840x2019 (the
    control run on the final code, NeoForge 1.21.1, an RTX 4070 Ti SUPER,
    about 330 frames a second): 7 to 16 us on the render thread and 68
    to 117 us on the GPU.
  - `LodDepthMathTest` (the row against the game's own projection:
    standard, reversed and infinite, under view bobbing) and
    `RenderConfigTest` (the key: missing, on, off, invalid, round trip);
    `gradlew build` green, the 12 jars.
- **Not checked**: Living Horizons on 26.3 (in the NeoForge 26.3 dev
  client its own light shader is refused when the resources load, before
  any LOD draws, and the client stays on the reload's error) and on Forge
  1.20.1 (its mixin does not apply in the Forge dev client; the code is
  Fabric 1.20.1's). **Not done**: the fog part on 1.21.11 and later, where
  the fog mixin changes the fog's data in the middle of the game's method
  and a mod that changes it at the end still wins; Living Horizons does so
  on 26.3. 1.21.11, 26.1.2 and 26.2 in game. The cost on 26.x (a minimized
  26.3 client draws 10 frames a second) and on a weak GPU. Fabulous
  graphics. A mod that asks through `requestGameDepth` (no consumer
  exists). The user's packs.
- **Checked after the first commit** (2026-11-30, dev clients, minimized,
  854x480, the same views, `moddepth off` and `render off` in the same
  run; no mixin failure in any log):
  - Forge 1.20.1 with Living Horizons 1.14.2: its jar goes into the Forge
    dev run through the build tool's remapping, as the test harness mod
    does (a test-only Gradle init script, outside the repository). The
    haze runs over the LODs by day and at a low sun; `moddepth off`
    brings the edge back. The pass: 6 us on the render thread and 4 us on
    the GPU per frame.
  - 26.3, NeoForge and Fabric, with Living Horizons 1.12.0: the haze, the
    sun's glare and the night run over the LODs to the horizon, the game's
    depth reversed; `moddepth off` gives the hazed game terrain before
    crisp LODs, `render off` its fog alone. Fabric there needs Fabric
    Loader 0.20.1, which the other mod asks for (the dev runs have 0.19.5;
    Farfield's jar takes 0.16.9 and later).
  - Its 1.14.1 and 1.14.2 do not run on 26.3, with or without Farfield:
    the game's shader compiler refuses a reserved word in its light
    shader at the first frame of a world and the game goes back to the
    title screen. A player reports the same on its page. 1.12.0 is the
    latest of its versions that enters a world there.
  - The fog on 26.3 needs no hand-off for this mod: at the end of the
    game's fog setup it derives its fog from the distances it finds there,
    which Farfield has already moved out, where on 1.20.1 and 1.21.1 it
    put back distances of its own. The rule for another mod that sets
    distances of its own on 1.21.11 and later stays not done.
  - The cost of the pass on 26.3 read 175 us on the render thread and 40
    to 80 us on the GPU, on a minimized client the game holds at 10 frames
    a second: not a figure for a game at full rate, which stays unmeasured.
- **Measured after the merge** (2026-12-01, NeoForge 26.3, no other mod,
  the setting on, a 3840x2019 window behind the others at about 278
  frames a second, the view of the 1.21.1 run): the pass takes 18 us on
  the render thread and 190 to 204 us on the GPU per frame, against 7 to
  16 us and 68 to 117 us on 1.21.1; the LOD passes read about 1,620 us
  against 1,458. Why it is twice the GPU time on 26.3 was not looked for.
  The run had the game's inactivity frame limit set to "minimized": left
  at its default, the game holds an untouched client at 30 frames a
  second after a minute and every GPU time reads several times higher.


## ADR-182 — Skill evidence files stay local

Status: accepted, 2026-12-01. Amends ADR-042, where the project skills
were tracked with everything autoharness writes beside them but its
counters.

- **Context**: autoharness writes, for each change it makes to a skill, a
  `references/evidence-<hash>.md` file: the slice of the session that
  justified the change, kept as it was said. 431 of them were tracked.
  Each skill commit needed a manual pass over them, since a slice can
  quote another mod's code, a player's comment or the user's own messages,
  and the repository is public: on 2026-11-30 three were left out of a
  commit for that reason, with nowhere to go. Only the ledger
  (`.ledger.jsonl`) points at these files, no `SKILL.md` does, and the
  ledger is already local (ADR-042): on another machine they are orphans.
  The user's own setup repository already ignores them. The user:
  "je me demande s'il ne faudrait pas ne plus les envoyer sur github".
- **Decision**: `.gitignore` takes `.claude/skills/**/references/evidence-*.md`,
  and the 431 files leave the index (`git rm --cached`): they stay on the
  disk, where autoharness reads them. What is tracked of a skill is what a
  reader uses: `SKILL.md`, the references written by hand, scripts and
  templates. Why a skill changed is read in its diff and its commit.
- **History is not rewritten**: a scan of the 431 files found the Windows
  user folder's path in 19 of them (the same name as the code's package)
  and one method signature read from another mod's jar; no e-mail
  address, host name, network address or secret. They stay in the past
  commits.


## ADR-183 — The fog hand-off after the game's fog setup call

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


## ADR-184 — A mod's ambience fog on 1.21.11 and later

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
