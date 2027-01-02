# Architecture Decision Records

One file per structuring decision, `NNN-title.md`. This index has one line per decision. Decisions are **binding**. A decision file is never rewritten: a new decision amends or supersedes it, and this index marks the old one.

- **Status** here says whether a decision still holds: `active`, or `superseded by NNN`. "amended by" names the later decisions that change a part of it: read them with it. It was first filled from the relation each decision states in its opening lines ("Amends ADR-023"); a decision amended only further down its text is not marked.
- The status line inside a file is the one it was written with (`accepted`).
- A file is one line per paragraph and per list item, with no hard wrap (ADR-185). The decisions up to ADR-184 were written wrapped at about 78 characters and were unwrapped on 2026-12-02, their words unchanged.
- To add a decision: take the next free number on your branch, write the file, add its line here, and mark the decisions it amends or supersedes. The check fails when two files share a number; the branch merged second renumbers its own at the rebase.

Background for the first entries: `docs/analysis/lod-engine-state-of-the-art.md` (the analysis and Q&A of 2026-10-14).

| ADR | Decision | Date | Status |
|-----|----------|------|--------|
| [001](001-a-fresh-project-and-what-we-may-reuse.md) | A fresh project, and what we may reuse | 2026-10-14 | active |
| [002](002-identity.md) | Identity | 2026-10-14 | active, amended by 066 |
| [003](003-license-deferred.md) | License deferred | 2026-10-14 | active |
| [004](004-minecraft-versions.md) | Minecraft versions | 2026-10-14 | active |
| [005](005-loaders-and-server-platforms.md) | Loaders and server platforms | 2026-10-14 | active, amended by 084 |
| [006](006-project-layout.md) | Project layout | 2026-10-14 | active |
| [007](007-rendering-architecture.md) | Rendering architecture | 2026-10-14 | active, amended by 047, 166 |
| [008](008-data-model.md) | Data model | 2026-10-14 | active, amended by 055, 137 |
| [009](009-storage.md) | Storage | 2026-10-14 | active |
| [010](010-visual-target.md) | Visual target | 2026-10-14 | active, amended by 061 |
| [011](011-hand-off-with-vanilla-terrain.md) | Hand-off with vanilla terrain | 2026-10-14 | active, amended by 033, 034, 052, 189 |
| [012](012-shader-packs.md) | Shader packs | 2026-10-14 | active |
| [013](013-multiplayer-and-network.md) | Multiplayer and network | 2026-10-14 | active, amended by 204 |
| [014](014-language-and-toolchain.md) | Language and toolchain | 2026-10-14 | active |
| [015](015-conventions-and-process.md) | Conventions and process | 2026-10-14 | active, amended by 185 |
| [016](016-deferred-scope.md) | Deferred scope | 2026-10-14 | active |
| [017](017-region-file-import.md) | Region-file import | 2026-10-14 | active |
| [018](018-meshing-on-the-cpu-with-binary-greedy-meshing.md) | Meshing on the CPU with binary greedy meshing | 2026-10-14 | active |
| [019](019-lod-storage-format-and-container.md) | LOD storage format and container | 2026-10-14 | active |
| [020](020-downsampling-rule-for-the-mip-levels.md) | Downsampling rule for the mip levels | 2026-10-14 | active, amended by 028, 036, 060 |
| [021](021-zstd-implementation-and-the-lod-world-engine.md) | zstd implementation and the LOD world engine | 2026-10-14 | active |
| [022](022-who-builds-the-lods.md) | Who builds the LODs: three modes, one engine | 2026-10-14 | active, amended by 063 |
| [023](023-screen-space-level-of-detail.md) | Screen-space level of detail | 2026-10-15 | active, amended by 024 |
| [024](024-default-level-of-detail.md) | Default level of detail: 8 px per voxel | 2026-10-15 | active, amended by 027 |
| [025](025-textured-lod-faces-by-distance.md) | Textured LOD faces by distance | 2026-10-15 | active, amended by 026 |
| [026](026-textures-on-every-lod-by-default.md) | Textures on every LOD by default | 2026-10-15 | active |
| [027](027-default-level-of-detail.md) | Default level of detail: 6 px per voxel | 2026-10-15 | active |
| [028](028-fill-height-of-coarse-voxels.md) | Fill height of coarse voxels | 2026-10-15 | active, amended by 036 |
| [029](029-client-settings.md) | Client settings: file, screen and key | 2026-10-16 | active |
| [030](030-biome-blending-of-lod-tints.md) | Biome blending of LOD tints | 2026-10-16 | active |
| [031](031-release-versions-and-channel.md) | Release versions and channel | 2026-10-16 | active |
| [032](032-client-mode-as-built.md) | Client mode, as built | 2026-10-16 | active |
| [033](033-lods-in-thick-dimension-fog.md) | LODs in thick dimension fog | 2026-10-16 | active, amended by 034, 179, 198 |
| [034](034-fog-distances-chosen-by-the-player.md) | Fog distances chosen by the player | 2026-10-16 | active, amended by 136, 179, 181, 183, 184, 198 |
| [035](035-naming-a-remote-world.md) | Naming a remote world | 2026-10-17 | active |
| [036](036-shaped-blocks-drawn-as-their-boxes.md) | Shaped blocks drawn as their boxes | 2026-10-18 | active, amended by 205 |
| [037](037-terrain-not-generated-yet.md) | Terrain not generated yet: spike S6 and proposal | 2026-10-18 | active |
| [038](038-noise-preview-of-terrain-not-generated-yet.md) | Noise preview of terrain not generated yet | 2026-10-18 | active, amended by 039, 056, 057, 133, 204 |
| [039](039-noise-preview-as-height-tiles-drawn-at-every-level.md) | Noise preview as height tiles, drawn at every level | 2026-10-18 | active, amended by 045, 053, 054, 076, 089, 101, 126, 199 |
| [040](040-trees-in-the-noise-preview.md) | Trees in the noise preview | 2026-10-18 | active, amended by 041, 049, 060, 077, 079 |
| [041](041-plants-huge-mushrooms-and-villages-in-the-noise-preview.md) | Plants, huge mushrooms and villages in the noise preview | 2026-10-18 | active, amended by 059, 079, 199 |
| [042](042-machine-independent-dev-setup.md) | Machine-independent dev setup | 2026-10-19 | active, amended by 114, 182 |
| [043](043-depth-pre-pass-for-opaque-lod-faces.md) | Depth pre-pass for opaque LOD faces | 2026-10-20 | active, amended by 044 |
| [044](044-depth-pre-pass-without-discard-where-nothing-can-be-cut.md) | Depth pre-pass without discard where nothing can be cut | 2026-10-20 | active |
| [045](045-frozen-seas-in-the-noise-preview.md) | Frozen seas in the noise preview | 2026-10-20 | active, amended by 049, 054 |
| [046](046-gpu-gains-of-e-12-and-e-13-measured-without-a-frame-cap.md) | GPU gains of E.12 and E.13 measured without a frame cap | 2026-10-20 | active |
| [047](047-gpu-occlusion-culling-tried-not-kept.md) | GPU occlusion culling tried, not kept; sections the game draws are skipped | 2026-10-20 | active |
| [048](048-indexed-quads-a-section-cache-thread-settings-coarser-far.md) | Indexed quads, a section cache, thread settings, coarser far preview | 2026-10-20 | active |
| [049](049-snow-on-preview-tree-tops.md) | Snow on preview tree tops; vanilla spruce and pine crowns | 2026-10-21 | active, amended by 050 |
| [050](050-partial-blocks-keep-whole-faces-on-coarse-levels.md) | Partial blocks keep whole faces on coarse levels; preview snow by vote | 2026-10-21 | active |
| [051](051-preview-sections-mesh-by-their-draw-level.md) | Preview sections mesh by their draw level | 2026-10-21 | active |
| [052](052-vanilla-hand-off-from-its-visible-sections.md) | Vanilla hand-off from its visible sections | 2026-10-21 | active |
| [053](053-sky-light-fades-through-preview-seas.md) | Sky light fades through preview seas | 2026-10-21 | active |
| [054](054-frozen-ocean-icebergs-in-the-noise-preview.md) | Frozen ocean icebergs in the noise preview | 2026-10-21 | active |
| [055](055-translucent-layers-as-vanilla-sorted-far-to-near.md) | Translucent layers as vanilla, sorted far to near | 2026-10-24 | active, amended by 063, 175, 176 |
| [056](056-lod-meshes-and-preview-tiles-nearest-and-in-front-first.md) | LOD meshes and preview tiles nearest and in front first | 2026-10-24 | active |
| [057](057-per-column-caches-in-the-previews-density.md) | Per-column caches in the preview's density | 2026-10-24 | active, amended by 058, 133 |
| [058](058-shared-climate-caches-and-one-sea-biome-per-quart-in-the.md) | Shared climate caches and one sea biome per quart in the preview | 2026-10-24 | active |
| [059](059-plants-as-crossed-quads-on-the-finest-level.md) | Plants as crossed quads on the finest level | 2026-10-25 | active, amended by 060, 080 |
| [060](060-grounds-covered-by-plants-on-coarse-levels.md) | Grounds covered by plants on coarse levels; plants in the preview | 2026-10-25 | active, amended by 061, 079, 082, 105 |
| [061](061-map-colors-until-a-look-is-built.md) | Map colors until a look is built; the preview's plants by the renderer's rule | 2026-10-25 | active, amended by 062 |
| [062](062-sections-wait-for-their-looks.md) | Sections wait for their looks; more time for looks while many wait | 2026-10-25 | active, amended by 078, 163 |
| [063](063-spyglass-detail-in-view-only.md) | Spyglass detail in view only; no section kept empty for want of room; waterlogged blocks are fluid | 2026-10-25 | active, amended by 064 |
| [064](064-the-kelps-body-is-water.md) | The kelp's body is water | 2026-10-25 | active, amended by 065 |
| [065](065-kelp-and-seagrass-are-water-with-crossed-quads.md) | Kelp and seagrass are water with crossed quads | 2026-10-25 | active |
| [066](066-the-repository-is-public.md) | The repository is public | 2026-10-25 | active |
| [067](067-license.md) | License: LGPL-3.0-only | 2026-10-25 | active |
| [068](068-server-streaming-of-lods-and-the-noise-preview.md) | Server streaming of LODs and the noise preview | 2026-10-25 | active, amended by 070, 073, 074, 075, 204 |
| [069](069-vanilla-columns-drawn-whole-at-the-hand-off.md) | Vanilla columns drawn whole at the hand-off | 2026-10-25 | active |
| [070](070-streamed-mirrors-translate-the-servers-ids.md) | Streamed mirrors translate the server's ids; other versions declined | 2026-10-27 | active, amended by 190 |
| [071](071-coarse-water-lights-the-faces-in-it-by-depth.md) | Coarse water lights the faces in it by depth | 2026-10-27 | active, amended by 072 |
| [072](072-the-noise-previews-water-lit-by-depth-too.md) | The noise preview's water lit by depth too | 2026-10-27 | active |
| [073](073-the-surface-filter-hides-the-finest-level-only-seen-from.md) | The surface filter hides the finest level only, seen from around | 2026-10-27 | active |
| [074](074-new-terrain-streams-in-coarse-first-never-as-a-hole.md) | New terrain streams in coarse first, never as a hole | 2026-10-28 | active, amended by 075, 076, 093 |
| [075](075-the-server-pushes-what-it-writes.md) | The server pushes what it writes | 2026-10-28 | active, amended by 085 |
| [076](076-transitions-keep-something-drawn.md) | Transitions keep something drawn | 2026-10-28 | active, amended by 077, 087, 088, 091, 093, 094 |
| [077](077-holes-detected-in-the-client.md) | Holes detected in the client; meshing follows what changed | 2026-10-28 | active |
| [078](078-block-looks-cached-across-sessions-and-built-by-need.md) | Block looks cached across sessions and built by need | 2026-10-28 | active, amended by 081, 163 |
| [079](079-the-preview-grows-the-worlds-own-features.md) | The preview grows the world's own features | 2026-10-28 | active, amended by 080, 084, 086, 101, 105, 108, 117, 118, 126, 178 |
| [080](080-vegetation-classed-as-plants.md) | Vegetation classed as plants; the preview's keys persisted | 2026-10-28 | active |
| [081](081-the-looks-cache-is-appended-to-not-rewritten.md) | The looks cache is appended to, not rewritten | 2026-10-28 | active |
| [082](082-farfield-rebuild-builds-the-coarse-levels-again.md) | `/farfield rebuild` builds the coarse levels again | 2026-10-28 | active, amended by 083, 085 |
| [083](083-new-chunks-before-a-rebuild.md) | New chunks before a rebuild; mirrors never rebuild | 2026-10-28 | active |
| [084](084-new-chunks-reach-the-store-sooner.md) | New chunks reach the store sooner; the preview gives way | 2026-10-28 | active, amended by 103 |
| [085](085-a-section-written-during-its-first-mesh-is-meshed-again.md) | A section written during its first mesh is meshed again; `/farfield rebuild cancel` | 2026-10-28 | active, amended by 086 |
| [086](086-pushed-sections-are-meshed-once-stored.md) | Pushed sections are meshed once stored; snowy grass under the preview's features | 2026-10-28 | active |
| [087](087-the-preview-leaves-new-real-chunks-one-by-one.md) | The preview leaves new real chunks one by one | 2026-10-28 | active, amended by 088 |
| [088](088-a-section-drawing-a-chunk-no-longer-holds-the-preview-over.md) | A section drawing a chunk no longer holds the preview over it | 2026-10-28 | active, amended by 089 |
| [089](089-the-preview-learns-new-real-chunks-from-level-0.md) | The preview learns new real chunks from level 0 | 2026-10-28 | active, amended by 090 |
| [090](090-level-0-hides-the-preview-only-once-it-reaches-the-surface.md) | Level 0 hides the preview only once it reaches the surface | 2026-10-28 | active, amended by 091, 109 |
| [091](091-the-preview-leaves-a-chunk-once-its-real-column-is-whole.md) | The preview leaves a chunk once its real column is whole | 2026-10-28 | active, amended by 092 |
| [092](092-a-mask-change-swaps-the-previews-new-meshes-in-one-frame.md) | A mask change swaps the preview's new meshes in one frame | 2026-10-28 | active |
| [093](093-an-unmeshed-section-with-ready-children-lets-the-descent.md) | An unmeshed section with ready children lets the descent through | 2026-10-28 | active, amended by 094 |
| [094](094-the-preview-does-not-leave-a-chunk-to-a-coarse-stand-in.md) | The preview does not leave a chunk to a coarse stand-in | 2026-10-28 | active |
| [095](095-an-agent-inbox-drives-the-dev-client-without-keystrokes.md) | An agent inbox drives the dev client without keystrokes | 2026-10-29 | active, amended by 096 |
| [096](096-an-agents-dev-client-stays-out-of-the-users-way.md) | An agent's dev client stays out of the user's way | 2026-10-29 | active, amended by 106 |
| [097](097-a-pack-run-beside-the-dev-client-fresh-worlds-on-demand.md) | A pack run beside the dev client, fresh worlds on demand | 2026-10-29 | active |
| [098](098-connector-reads-a-clean-game-jar-in-the-pack-run.md) | Connector reads a clean game jar in the pack run | 2026-10-29 | active |
| [099](099-flights-are-recorded-and-replayed.md) | Flights are recorded and replayed; a frame probe writes glitches out | 2026-10-29 | active |
| [100](100-the-preview-gives-way-in-the-shader-the-frame-the-real.md) | The preview gives way in the shader the frame the real terrain takes a column | 2026-10-30 | active |
| [101](101-the-previews-ground-comes-from-the-generators-surface-rules.md) | The preview's ground comes from the generator's surface rules | 2026-10-30 | active, amended by 102, 104, 134, 200 |
| [102](102-the-previews-surface-rules-sample-a-biome-per-quart-column.md) | The preview's surface rules sample a biome per quart column, and no preliminary surface | 2026-10-30 | active, amended by 104 |
| [103](103-the-preview-keeps-half-its-threads-while-new-chunks-come-in.md) | The preview keeps half its threads while new chunks come in | 2026-10-30 | active |
| [104](104-the-previews-surface-rules-get-a-biomemanager-modernfix.md) | The preview's surface rules get a BiomeManager ModernFix leaves alone | 2026-10-30 | active |
| [105](105-kelp-and-seagrass-in-the-previews-water.md) | Kelp and seagrass in the preview's water | 2026-10-30 | active |
| [106](106-an-agents-dev-client-out-of-the-way-is-silent.md) | An agent's dev client out of the way is silent | 2026-10-30 | active |
| [107](107-dev-runs-are-silent-through-options-txt.md) | Dev runs are silent through options.txt | 2026-10-30 | active |
| [108](108-the-previews-features-take-the-place-of-its-water.md) | The preview's features take the place of its water | 2026-10-30 | active |
| [109](109-real-chunks-beside-the-preview-stand-at-their-lowest-ground.md) | Real chunks beside the preview stand at their lowest ground | 2026-10-30 | active |
| [110](110-every-build-copies-both-loaders-jars-to-output.md) | Every build copies both loaders' jars to output/ | 2026-10-30 | active |
| [111](111-the-a-b-series-and-flash-scoring-scripts-are-tracked.md) | The A/B series and flash scoring scripts are tracked | 2026-10-30 | active |
| [112](112-adr-094-taken-out-adr-092-kept-on-an-a-b-series.md) | ADR-094 taken out, ADR-092 kept, on an A/B series | 2026-11-03 | active |
| [113](113-shader-packs-through-the-packs-voxy-contract-first-then-dh.md) | Shader packs through the packs' Voxy contract first, then DH | 2026-11-03 | active, amended by 140 |
| [114](114-pack-test-jars-come-from-output-only.md) | Pack test jars come from output/ only | 2026-11-06 | active |
| [115](115-biome-blending-once-per-column-interpolated-per-fragment.md) | Biome blending once per column, interpolated per fragment | 2026-11-06 | active |
| [116](116-lod-ambient-occlusion-follows-vanillas-smooth-lighting.md) | LOD ambient occlusion follows vanilla's Smooth Lighting | 2026-11-07 | active |
| [117](117-block-light-in-the-preview-from-the-features-light-sources.md) | Block light in the preview, from the features' light sources | 2026-11-07 | active |
| [118](118-the-lakes-the-features-dig-in-the-preview.md) | The lakes the features dig, in the preview | 2026-11-07 | active |
| [119](119-shader-packs-through-their-dh-contract-without-distant.md) | Shader packs through their DH contract, without Distant Horizons | 2026-11-08 | active |
| [120](120-the-quad-buffer-shrinks-back-after-a-zoom.md) | The quad buffer shrinks back after a zoom | 2026-11-09 | active |
| [121](121-the-player-chooses-the-previews-trees-plants-and-other.md) | The player chooses the preview's trees, plants and other features | 2026-11-09 | active |
| [122](122-the-test-harness-leaves-farfield.md) | The test harness leaves Farfield: Rehearsal | 2026-11-09 | active |
| [123](123-the-preview-is-pregenerated-while-the-server-is-free.md) | The preview is pregenerated while the server is free | 2026-11-09 | active, amended by 126 |
| [124](124-a-dedicated-server-imports-at-start-the-regions-its-lods.md) | A dedicated server imports at start the regions its LODs never saw | 2026-11-09 | active |
| [125](125-the-previews-stand-in-chunks-made-cheaper.md) | The preview's stand-in chunks made cheaper | 2026-11-10 | active, amended by 134 |
| [126](126-the-preview-built-as-a-pyramid-coarse-first-with-a-canopy.md) | The preview built as a pyramid, coarse first, with a canopy far away | 2026-11-10 | active, amended by 127, 130, 135, 136 |
| [127](127-the-preview-built-by-quarters-in-rings-from-the-player.md) | The preview built by quarters, in rings from the player | 2026-11-10 | active, amended by 128, 139 |
| [128](128-the-coarse-disc-keeps-its-share-of-the-previews-threads.md) | The coarse disc keeps its share of the preview's threads | 2026-11-10 | active, amended by 139, 152 |
| [129](129-the-servers-own-preview-threads-setting.md) | The server's own preview threads setting | 2026-11-10 | active |
| [130](130-the-biome-profiles-kept-in-the-world.md) | The biome profiles kept in the world | 2026-11-11 | active |
| [131](131-a-cost-guard-for-the-previews-features.md) | A cost guard for the preview's features | 2026-11-11 | active, amended by 132 |
| [132](132-the-cost-guards-findings-kept-and-re-checked.md) | The cost guard's findings kept, and re-checked | 2026-11-11 | active |
| [133](133-the-previews-heights-searched-column-by-column-from-vanillas.md) | The preview's heights searched column by column from vanilla's estimate, without caves | 2026-11-11 | active, amended by 199 |
| [134](134-the-previews-surface-rules-run-column-by-column.md) | The preview's surface rules run column by column | 2026-11-11 | active, amended by 200 |
| [135](135-tile-levels-3-to-5-with-the-ground-only-from-the-surface.md) | Tile levels 3 to 5, with the ground only, from the surface rules | 2026-11-11 | active |
| [136](136-the-lods-and-the-preview-to-32-768-blocks.md) | The LODs and the preview to 32,768 blocks | 2026-11-11 | active, amended by 138, 140 |
| [137](137-real-lods-to-level-7-built-once-from-level-4.md) | Real LODs to level 7, built once from level 4 | 2026-11-11 | active, amended by 138 |
| [138](138-keys-of-five-level-bits-sixteen-levels-the-preview-to-the.md) | Keys of five level bits, sixteen levels, the preview to the world border | 2026-11-11 | active, amended by 140 |
| [139](139-two-fronts.md) | Two fronts: the coarsest level to the border first | 2026-11-12 | active, amended by 152 |
| [140](140-the-depth-range-follows-the-drawn-distance.md) | The depth range follows the drawn distance; the fog has its own switch; a lighter render thread in flight | 2026-11-13 | active, amended by 141 |
| [141](141-shader-packs-to-262-144-blocks.md) | Shader packs to 262,144 blocks; the near plane at the nearest LOD; GC pauses behind the stutters | 2026-11-13 | active |
| [142](142-less-garbage-while-meshing-the-preview.md) | Less garbage while meshing the preview | 2026-11-13 | active |
| [143](143-the-previews-selection-on-its-own-thread.md) | The preview's selection on its own thread; the hidden fog past the LODs; evictions in slices | 2026-11-13 | active |
| [144](144-uploads-bounded-in-time.md) | Uploads bounded in time; the GPU buffers start at the last session's sizes | 2026-11-13 | active |
| [145](145-the-detail-follows-the-options-field-of-view.md) | The detail follows the options' field of view; near views from tiles of level 5 at most; the near disc before the far front | 2026-11-13 | active, amended by 152 |
| [146](146-the-far-sections-culled-on-the-gpu.md) | The far sections culled on the GPU | 2026-11-13 | active |
| [147](147-the-real-sections-selection-on-the-previews-selection-thread.md) | The real sections' selection on the preview's selection thread | 2026-11-13 | active |
| [148](148-the-selection-applied-a-slice-a-frame.md) | The selection applied a slice a frame; a swap's quads sent as they come; evictions over per-slot arrays; neighbor links in one pass | 2026-11-13 | active |
| [149](149-the-quads-go-to-the-gpu-through-a-mapped-ring.md) | The quads go to the GPU through a mapped ring | 2026-11-13 | active |
| [150](150-a-section-stands-in-for-its-children-at-most-two-levels.md) | A section stands in for its children at most two levels coarser | 2026-11-14 | active |
| [151](151-the-near-ring-of-the-preview-first.md) | The near ring of the preview first | 2026-11-14 | active, amended by 152 |
| [152](152-the-preview-in-four-steps.md) | The preview in four steps; holes meshed before drawn sections | 2026-11-14 | active, amended by 155 |
| [153](153-the-view-revealed-as-one-disc-after-a-join-or-a-teleport.md) | The view revealed as one disc after a join or a teleport | 2026-11-14 | active, amended by 155, 164, 207 |
| [154](154-a-real-sections-new-mesh-never-waits.md) | A real section's new mesh never waits; the disc stops at chunks left empty | 2026-11-14 | active |
| [155](155-one-order-for-the-meshes.md) | One order for the meshes: refinement follows coverage at a ratio | 2026-11-14 | active |
| [156](156-real-sections-rest-before-a-new-mesh.md) | Real sections rest before a new mesh; sections not drawn are ordered where they show | 2026-11-14 | active |
| [157](157-the-previews-cached-climate-sampler-only-for-multi-noise.md) | The preview's cached climate sampler only for multi-noise biome sources | 2026-11-14 | active |
| [158](158-without-a-preliminary-surface-the-preview-searches-from-the.md) | Without a preliminary surface, the preview searches from the top of the world | 2026-11-14 | active |
| [159](159-tiles-store-the-undersides-of-floating-ground.md) | Tiles store the undersides of floating ground | 2026-11-14 | active, amended by 180 |
| [160](160-the-disc-ignores-selections-asked-before-it-started.md) | The disc ignores selections asked before it started | 2026-11-14 | active |
| [161](161-spawn-pregeneration-to-the-world-border.md) | Spawn pregeneration to the world border | 2026-11-16 | active |
| [162](162-features-placed-and-never-seen-are-left-out-of-the-preview.md) | Features placed and never seen are left out of the preview | 2026-11-16 | active |
| [163](163-a-join-waits-less.md) | A join waits less: cached looks cheap, a wider fetch window | 2026-11-16 | active |
| [164](164-the-disc-does-not-wait-for-sections-the-game-draws.md) | The disc does not wait for sections the game draws | 2026-11-16 | active |
| [165](165-several-minecraft-versions.md) | Several Minecraft versions: Stonecutter for the game code, modules for whole backends | 2026-11-18 | active |
| [166](166-the-renderer-checks-the-functions-it-calls-not-opengl-4-6.md) | The renderer checks the functions it calls, not OpenGL 4.6 | 2026-11-19 | active |
| [167](167-beside-another-lod-mod-farfields-renderer-stays-off.md) | Beside another LOD mod, Farfield's renderer stays off | 2026-11-19 | active, amended by 168 |
| [168](168-beside-another-lod-mod-all-of-farfield-stays-off.md) | Beside another LOD mod, all of Farfield stays off | 2026-11-19 | active |
| [169](169-the-packs-gpu-hang-was-not-farfields.md) | The pack's GPU hang was not Farfield's: the rival rule stays | 2026-11-19 | active |
| [170](170-1-21-11-in-a-real-pack.md) | 1.21.11 in a real pack: C2ME's densities, Sodium's fog, the chunk fade | 2026-11-19 | active |
| [171](171-minecraft-26-x.md) | Minecraft 26.x: 26.1.2, 26.2 and 26.3 on Java 25, built unobfuscated | 2026-11-19 | active |
| [172](172-a-running-pregeneration-keeps-an-empty-dedicated-server.md) | A running pregeneration keeps an empty dedicated server ticking | 2026-11-20 | active |
| [173](173-a-client-api.md) | A client API: the LOD depth for mods that draw over the far terrain | 2026-11-20 | active, amended by 174, 181 |
| [174](174-the-client-apis-view-distance.md) | The client API's view distance: the geometry drawn, not the setting | 2026-11-20 | active |
| [175](175-the-previews-fluid-mask-hides-its-ice-faces-too.md) | The preview's fluid mask hides its ice faces too | 2026-11-22 | active |
| [176](176-translucent-quads-far-to-near-inside-a-section.md) | Translucent quads far to near inside a section | 2026-11-22 | active |
| [177](177-minecraft-1-20-1-on-forge-and-fabric-the-engine-at-java-17.md) | Minecraft 1.20.1 on Forge and Fabric, the engine at Java 17 | 2026-11-22 | active |
| [178](178-the-previews-features-run-in-the-games-own-generation-region.md) | The preview's features run in the game's own generation region | 2026-11-24 | active |
| [179](179-no-boss-fog-while-lods-are-drawn.md) | No boss fog while LODs are drawn | 2026-11-25 | active |
| [180](180-floating-ground-of-two-layers-is-not-joined.md) | Floating ground of two layers is not joined | 2026-11-28 | active |
| [181](181-the-lods-depth-in-the-games-own-for-other-mods-effects.md) | The LODs' depth in the game's own, for other mods' effects | 2026-11-30 | active, amended by 183, 184, 192, 193, 196 |
| [182](182-skill-evidence-files-stay-local.md) | Skill evidence files stay local | 2026-12-01 | active |
| [183](183-the-fog-hand-off-after-the-games-fog-setup-call.md) | The fog hand-off after the game's fog setup call | 2026-12-01 | active, amended by 196 |
| [184](184-a-mods-ambience-fog-on-1-21-11-and-later.md) | A mod's ambience fog on 1.21.11 and later | 2026-12-01 | active, amended by 192 |
| [185](185-the-common-process-rules.md) | The common process rules: one file per decision, a journal, a status file | 2026-12-02 | active, amended by 187 |
| [186](186-the-check.md) | The check: the engine's tests, a file size ratchet, the ADR numbers | 2026-12-02 | active, amended by 187, 188 |
| [187](187-no-layout-formatter.md) | No layout formatter: a white space hygiene check | 2026-12-03 | active |
| [188](188-static-analysis.md) | Static analysis: Error Prone and ruff, a short list of rules | 2026-12-03 | active, amended by 203 |
| [189](189-sodiums-section-grow-read-from-its-bytecode.md) | Sodium's section grow read from its bytecode | 2026-12-06 | active |
| [190](190-the-server-dictates-dimensions-left-alone.md) | The server dictates the dimensions left alone: a refusal that names the dimension | 2026-12-06 | active |
| [191](191-a-world-that-wraps-around-two-frames.md) | A world that wraps around: the game's frame and the world's | 2026-12-08 | active |
| [192](192-a-fog-set-as-shares-of-the-render-distance.md) | A fog set as shares of the render distance | 2026-12-09 | active |
| [193](193-a-mods-edge-fog-where-the-game-asked-for-thick-fog.md) | A mod's edge fog where the game asked for thick fog | 2026-12-11 | active |
| [194](194-a-compatibility-fix-costs-nothing-on-the-frame-without-its-case.md) | A compatibility fix costs nothing on the frame without its case | 2026-12-11 | active |
| [195](195-a-seasons-mods-snow-on-the-lods-from-its-data-or-the-precipitation.md) | A seasons mod's snow on the LODs, from its data or the precipitation | 2026-12-14 | active |
| [196](196-a-mods-fog-that-follows-the-render-distance-told-by-asking-the-game.md) | A mod's fog that follows the render distance, told by asking the game | 2026-12-14 | active |
| [197](197-a-mods-fog-that-follows-the-render-distance-on-1-21-11-and-later.md) | A mod's fog that follows the render distance, on 1.21.11 and later | 2026-12-19 | active |
| [198](198-the-lods-take-the-fog-of-blindness-and-darkness.md) | The LODs take the fog of blindness and darkness | 2026-12-23 | active |
| [199](199-the-preview-asks-a-generator-with-its-own-terrain.md) | The preview asks a generator with its own terrain | 2026-12-27 | active, amended by 201, 202 |
| [200](200-a-generators-own-surface-step-lays-the-previews-ground.md) | A generator's own surface step lays the preview's ground | 2026-12-27 | active |
| [201](201-the-sea-of-a-generator-read-from-its-water.md) | The sea of a generator read from its water | 2026-12-27 | active |
| [202](202-the-far-tiles-ask-copies-of-a-mods-generator.md) | The far tiles ask copies of a mod's generator | 2026-12-28 | active |
| [203](203-dead-code-fails-the-check.md) | Dead code fails the check | 2026-12-31 | active |
| [204](204-the-preview-of-a-dimension-under-a-ceiling-holds-its-caves.md) | The preview of a dimension under a ceiling holds its caves | 2027-01-01 | active |
| [205](205-banners-drawn-as-their-cloth.md) | Banners drawn as their cloth | 2027-01-01 | active, amended by 206 |
| [206](206-the-flags-of-supplementaries-drawn-as-their-cloth.md) | The flags of Supplementaries drawn as their cloth | 2027-01-01 | active |
| [207](207-the-disc-waits-for-a-preview-only-where-one-comes.md) | The disc waits for a preview only where one comes | 2027-01-01 | active |
| [208](208-the-animated-textures-move-on-the-lods-from-frames-kept-in-memory.md) | The animated textures move on the LODs, from frames kept in memory | 2027-01-02 | active |
