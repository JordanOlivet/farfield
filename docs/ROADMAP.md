# Roadmap

All of Farfield's planned work, in order: one section per coming version, then "Not scheduled", then "Released". The rule is the global one (ADR-185); a subject's detail is in the plan its line links to, the reasons in `docs/journal/`.

States: `[ ]` todo, `[~]` in progress, `[x]` done and verified, `[-]` dropped (with the reason).

## v1.5.0

- [x] R-13 `LodRenderer.java` (5,332 lines) split below the ratchet's threshold
- [x] R-14 The dead code Error Prone's `UnusedVariable` reports removed, and the rule on so it does not come back (ADR-203, journal 2026-12-31-dead-code)
- [~] R-18 The preview and the LODs in every dimension: the Nether first, and with it the modded dimensions under a ceiling, such as Antarchy's Thoraxis and Cavaryn (#3, plan: plans/every-dimension.md)
- [x] R-39 The preview in a world whose terrain comes from a mod's own generator, such as Archipelago World, at the overworld's quality (#43, plan: plans/mod-generators.md)
- [x] R-44 The sea of a generator with its own terrain drawn at its real height: Archipelago World's stands one block above the sea level it answers, and the preview drew it a block too low (ADR-201, journal 2026-12-28-mod-sea)
- [x] R-46 Archipelago World at the maximum draw distance without running out of memory: the far tiles filled the generator's own cache, and now ask copies of it that are let go (#43, ADR-202, journal 2026-12-28-generator-memory)
- [~] R-45 The CurseForge project id out of the public release logs: given to the shared release workflow as a secret, not as an input; the old logs stay. Remains: read the masked id and the CurseForge uploads in the log of the 1.5.0 release (journal 2026-12-28-curseforge-id-secret)
- [x] R-40 No black strips in the preview along distant coasts, nor dotted black lines on the sea where two levels meet; far seas drawn as water, not land (journal 2026-12-27-black-strips)
- [ ] R-37 Rehearsal's `wait stable` often never settles on 26.x and on NeoForge 1.21.1, with nothing meshing and nothing wanted in view: find whether the cause is Farfield's state or Rehearsal's test of it (journal 2026-12-19-release-1.4.0)
- [~] R-4 26.x: Sodium 0.9, Iris 1.11, a real install, and the store text on what was not tested (plan: plans/milestone-2.md, H.8)
- [ ] R-25 The shader pack LODs with Iris 1.12 and later (26.3), whose new sampler and uniform API Farfield's hooks do not support: they stay off there (PR #33); until then the LODs are still drawn under the pack, unseen, about 0.5 ms a frame on the render thread and 0.2 ms on the GPU at 854x480 (R-29.6)
- [ ] R-35 A mod's fog that thickens slowly past 90 % of the far plane (Living Horizons on 1.21.1): Farfield then keeps it at the edge of the game's terrain and the LODs should go behind it, read in a log and not seen yet; the rule is ADR-181's (journal 2026-12-19-release-1.4.0, R-29.7)
- [ ] R-8 Farfield's own shader pack contract: packs with neither contract, LOD shadows ; a shader pack at a very long draw distance (Photon), never tried, is checked there (plan: plans/milestone-2.md, C.2)
- [ ] R-12 A 1.20.1 template world in `dev/`, `-PquickPlay` on 1.20.1, a dev client opening the template save (plans: plans/port-1.20.1.md, A.7; plans/milestone-1.md, A.9)
- [~] R-22 `NoisePreview` (split by R-18, E.1) and `StreamClient` (879 lines, remains) split below the 600-line threshold, a refactoring with no behavior change
- [x] R-38 The scripts of the 1.4.0 retests (one client per loader and version on a copy of a world, with another mod's jars, the run dir put back, then the evidence and the captures) as one tested tool in `dev/rehearsal/`: `mod-check.py` (journal 2026-12-23-mod-check-tool)
- [x] R-51 Banners drawn in the LODs, and by the game up to where the LODs start, a player's report (ADR-205, journal 2027-01-01-banners)
- [x] R-53 The flags of Supplementaries drawn in the LODs, and by the mod up to where the LODs start (ADR-206, journal 2027-01-01-supplementaries-flags)
- [x] R-52 The LODs hidden for up to a minute after a teleport or a join where no preview is built (a server without Farfield, the Nether): the view's disc waited for a preview that never comes, a player's report (ADR-207, journal 2027-01-01-teleport-lods)
- [x] R-54 Dark textures drawn in their own color on the LODs: netherrack, blackstone and the like came out lighter than the game's, found by the user in the Nether; and, since 1.21.11, the LODs' light read as the game reads it (journal 2027-01-02-lod-dark-colors)
- [ ] R-55 The animated textures move on the LODs as the game's do: lava first, water and the others; its cost in the frame and in memory measured before it is kept, the user's request (2027-01-02)

## Not scheduled

- [~] R-1 Custom clouds behind the LODs (#9)
  - [ ] R-1.1 Create: Sky: its author guided on its Discord, waiting on his answer
  - [ ] R-1.2 Cirrus: a pull request per branch, on its author's yes
  - [ ] R-1.3 Barometry: answer its review, then its 26.1 port once its branch exists
- [ ] R-47 Archipelago World's small islands with few or no plants (its setting "Small islands' plants" at 1 or 0, or absent from the world; new worlds have 2, which removes nothing): the preview draws all of their vegetation (#43, plan: plans/mod-generators.md, C.1)
- [ ] R-2 Listing: the "Tested with other mods" line for Create: Sky, Cirrus and Barometry
- [ ] R-16 A chunk pregenerator of our own (plan: plans/milestone-2.md, G.2)
- [ ] R-17 Native code for the LODs' build, the preview's build and their rendering (plan: plans/milestone-2.md, G.3)
- [ ] R-41 `mod-check.py` calls a run clean although the game refused the scene's commands: a world made by a dedicated server allows none, so every teleport failed and all the captures showed the same place (journal 2026-12-26-mod-generators)
- [ ] R-42 The render thread's time for far seas: 0.44 ms a frame before R-40, 0.80 ms after, at the worst case, most likely their sections sorted and written again each frame in the translucent list, to be measured apart first (journal 2026-12-27-black-strips)
- [ ] R-43 Flat land at the water's edge drawn as sea in the preview: its height is often one block under the real ground, 1,672 of 5,951 samples near the sea (journal 2026-12-27-black-strips)
- [ ] R-48 Nether Overworld's author told of its two crashes, both in its own fog code: its Forge 1.20.1 jar is not remapped and crashes without Farfield (#37), and on 1.21.11 it takes the fog's color for the fog's data on entering the Nether; then #37 answered with the run without Farfield (journal 2026-12-19-release-1.4.0, R-29.5)
- [ ] R-49 The error `LOD maintenance ... failed` as a world closes: `LodWorld.buildAll` gives work to threads already shutting down (seen once, journal 2026-12-31-lod-renderer-split)
- [ ] R-50 With Sodium and no shader pack, the game's frozen sea is darker than the LODs', with a stepped edge where they meet (journal 2026-12-31-lod-renderer-split)

## Dropped

- [-] R-5 The preview built by a dedicated server: the faint grid lines on frozen sea (plan: plans/milestone-2.md, B.3): the lines were never seen again; a new subject if they show again

## Released

Versions released before this roadmap, up to 1.3.0 (2026-12-01): the GitHub Releases, `docs/releases/` and the plans of `docs/plans/`.

## v1.4.0 (2026-12-23, tag v1.4.0)

- [x] R-23 Exotic Worlds: the LODs and the preview on a world that wraps around (#20, plan: plans/exotic-worlds.md)
- [x] R-24 The LODs' biome tints follow a seasons mod's grass and foliage colors as the season changes (Ecliptic Seasons), a user's request
- [x] R-26 Another mod's fog that follows the render distance moves out with the LODs, a constant one stays (Antarchy's Elythia), found in a test of the user's; done on 1.20.1 and 1.21.1 (ADR-196, 1.21.11 and later are R-34)
- [x] R-27 The preview's surface rules found past another mod's Mixin accessors (Antarchy), a player's request
- [x] R-28 No preview pregeneration task in a dimension without preview: refused, and the saved ones wait
- [x] R-30 Fog (IMB11): its fog spreads over the LODs at the same shares of the view, with its colors, on every version the two mods share, and with Iris and Sodium on 26.x (ADR-192, PR #30)
- [x] R-31 Nether Overworld: no grey gaps between the game's terrain and the LODs in its Nether (ADR-193, PR #31)
- [x] R-32 The LODs' leaves follow the seasonal colors a seasons mod gives them without a biome resolver (Ecliptic Seasons: birch and spruce), found in the user's test of R-24
- [x] R-33 The LODs take a seasons mod's snow, drawn on the client only (Ecliptic Seasons), found in the user's test of R-24
- [x] R-34 Another mod's fog that follows the render distance on 1.21.11 and later, where the game's fog setup cannot be asked twice (Antarchy's Elythia on 26.x), found in R-26's study (ADR-197)
- [x] R-36 The LODs hidden by the Darkness and Blindness effects on 1.20.1 and 1.21.1, as the game's terrain is (#40)
- [x] R-29 Every mod made compatible in 1.4.0 tested again with the release's final jars, before the tag
  - [x] R-29.1 Exotic Worlds (R-23): the eight pairs of its plan's E.1, Fabric and NeoForge on 1.21.1, 26.1.2, 26.2 and 26.3, run on 2026-12-23 with its 1.6.2; #20 told that 1.4.0 is out
  - [x] R-29.2 Ecliptic Seasons (R-24, PR #32; R-32; R-33): NeoForge 1.21.1, the LODs' tints, leaves and snow through the seasons
  - [x] R-29.3 Antarchy: the preview's surface rules (R-27, PR #27) on NeoForge and Fabric 1.21.1, NeoForge 26.1.2 and Forge 1.20.1; Elythia's fog (R-26, R-34) on NeoForge 1.21.1, NeoForge and Fabric 26.1.2 and 26.3, and on Fabric 1.21.1 and Forge 1.20.1 for the first time
  - [x] R-29.4 Fog (PR #30): the ten pairs it shares with Farfield, and Fog with BCLib on Fabric 1.21.1
  - [x] R-29.5 Nether Overworld (PR #31): the Nether's thick fog on Forge 1.20.1, Fabric 1.20.1, NeoForge and Fabric 1.21.1, Fabric 26.2 and 26.3
  - [x] R-29.6 Iris 1.12 (PR #33): no crash with a shader pack on 26.3, Fabric and NeoForge
  - [x] R-29.7 Mods made compatible before 1.4.0 whose fog path these subjects change: BCLib on Fabric 1.20.1, 1.21.1, 26.1.2, 26.2 and 26.3 and NeoForge 26.3 (it has no NeoForge 1.21.1 build), Living Horizons on NeoForge 1.21.1 and 26.3 and Fabric 26.3
- [x] R-3 Living Horizons 1.14.x on 26.3, once its author fixes its shader: 1.14.3 enters the world on NeoForge and Fabric 26.3 with no shader error, and the LODs take its fog (2026-12-19, journal 2026-12-19-mod-fog-follows-render-distance-26x; ticked on the user's word)
- [x] R-9 A cheap preview beyond 4,096 blocks: done since 2026-11-11, the preview reaches the world border (ADR-126, ADR-133, ADR-136, ADR-138; plan: plans/milestone-2.md, E.2)

## v1.3.2 (2026-12-06, tag v1.3.2)

- [x] R-11 The 1.20.1 Fabric jar without the unused `sodium:config_api_user` entrypoint (plan: plans/port-1.20.1.md, A.6)
- [x] R-20 A list of dimensions where Farfield builds and draws nothing (`dimension_exclude`, server and client), a user's request
- [x] R-21 No preview in a dimension whose noise fills with air (Zoni's Void Dimension): it drew islands the world never has, a user's report

## v1.3.1 (2026-12-06, tag v1.3.1)

- [x] R-19 No black chunks at the vanilla edge with Sodium 0.6: Sodium's section grow read from the loaded Sodium (ADR-189)
- [x] R-6 The preview built ahead of time around the spawn (plan: plans/milestone-2.md, G.1)
- [x] R-7 Block light in the preview, with a setting to turn it off (plan: plans/milestone-2.md, D.6)
- [x] R-10 CurseForge: the 1.20.1 listing text pasted (plan: plans/port-1.20.1.md, E.3)
- [x] R-15 The LODs loaded from the player outward, in a circle, on entering a world or a dimension
