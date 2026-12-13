# The LODs' biome tints follow a seasons mod (R-24)

A player asked for compatibility with Ecliptic Seasons, a seasons mod: its weather effects did not look right with Farfield. Ecliptic Seasons is BSD-3 for its code; what follows describes what it does, not its code.

## Found

- Read from its sources (branch `neoforge-1.21.x`, 2026-11-26) and its jar 0.15.6.0.1 (Modrinth, sha512 checked): it changes the season's look on the client in three ways. It swaps the game's grass and foliage color resolvers for ones that read the current solar term (and blend towards the last one as the term goes by, in steps of a tenth of a game day, about two minutes). It lays a fake snow over the terrain in winter by swapping block models, without real snow blocks. It tints the sky, water and fog colors. Its falling rain and snow are the game's own, near the player. An experimental rain fog (`FoggyWeather`, off by default) draws a screen pass from a copy of the main depth taken at the weather stage, where the LODs' depth is not.
- It has an integration for Distant Horizons: the snow and the seasonal tints go into that mod's LOD colors, and its LODs reload when the season changes. Nothing of the kind for Farfield.
- Dev client, NeoForge 1.21.1, the main checkout's build, Ecliptic Seasons alone beside Farfield, the forest at -925, 170, 1390 of `farfield-test`, a term set with `eclipticseasons solar setTerm`: the LODs kept the join's season (spring) through summer, autumn and winter, while the game's terrain turned yellow, then white. After a resource reload (`reload`) the LODs took the winter's tints, but no snow. Falling snow and the darker sky of rain showed over the LODs as they should.
- Cause of the tints: `BiomeTints` read each biome's tint once, then only again on a new level, a resource reload or a new tint kind. The resolvers are those Ecliptic Seasons installed (the table is built after the mod's client setup), so a read at the right time gives the season's colors.

## Done

- `refactor(render)`: the tint table (its rebuild on a reset or new slots, the white of unused kinds) moved from `BiomeTints` to `core`'s `TintTable`, with unit tests. No behavior change.
- `fix(render)`: `TintTable` reads every tint again once a period (one second, from `BiomeTints`) and reports `CHANGED` when one differs; `BiomeTints` returns that as a change, so `LodRenderer` uploads the table and blends the resident sections again, as it did after a rebuild. A change logs `Biome tints changed with the same biomes (a mod's colors, such as its season): N biome slots read again in X us` (the slots count the fallback biome of slot 0). Nothing names the mod: any mod whose resolvers change with time is followed.
- A resolver that throws gave white with no trace; as it is now read every second, `BiomeTints` warns once per resolver (`Biome tint of <resolver> failed, the LODs use white for it`, with the exception) and keeps the white.
- ADR-194, accepted the same day, found when the user asked for every test that could run: the read every second called the game's resolvers for every player, those without a seasons mod included. `fix(render)`: `TintTable` reads again only when its changes are followed (`followChanges`), and `BiomeTints` follows them once one of its resolvers is not the game's own (its class outside `net.minecraft.`, which holds in the dev and production names of every loader). The game's resolvers give a biome one color for good, so without such a mod nothing is read after the build: no clock, no call. Decided once per resolver, when it is added, and logged (`Biome tints follow a mod's colors (<resolver class>): read again every second`). A mod that changes the season's colors inside the game's own resolvers (by a mixin into the biome's colors, as other seasons mods may do) is not followed; none is known to work that way with Farfield's users, and it was not followed before this subject either.
- The review of that commit, by an agent without the session's context: a table turned to following kept the deadline of an unfollowed build, taken with a clock of 0, which a negative `System.nanoTime()` could have pushed past the first read (harmless as called, since the only caller also reset the table). `followChanges()` now builds at the next update, and lost its boolean, never false. The class test moved to `TintTable.isGameClass`, tested with the dev name, Fabric's production name and Ecliptic Seasons' class. Left as is: a mod's fixed resolver for its own blocks turns following on too (a read cannot tell it from a seasonal one; about 1.6 us per frame); a mod resolver that only enters as kind 3 or higher through a warm looks cache would not be followed (it gets white, as before this subject); the perf run with Ecliptic Seasons read the cache and still logged the follow line, its resolvers being in the game's resolver fields.
- Rebased on `main` on 2026-12-12 (R-30, R-31 and the Iris fix had landed): only the roadmap and the status conflicted, the R-24 line kept beside the new ones.
- The snow is a separate subject, left to the user (it needs Ecliptic Seasons' snow map, from its side or ours).

## Verified

- `projectCheck` on each commit (BUILD SUCCESSFUL), again on each of the six commits after the rebase on `main` (`git rebase --exec`), and `build` of every loader and Minecraft version on the final commit (12 jars, BUILD SUCCESSFUL in 2m 5s).
- `TintTableTest`, 7 tests, each seen failing on a planted bug, then passing once it was removed: the old behavior (no read after the build) failed `tintsThatChangeWithTheSameBiomesAreReadAgainAfterThePeriod` (`expected CHANGED, was NONE`); unused kinds at 0 instead of white failed `firstUpdateBuildsEverySlotWithWhiteBeyondTheKindsInUse`, `newSlotsAndResetBuildAgain` and the change test; a build at every update failed `withinThePeriodUnchangedSlotsAskNothing`, `tintsThatStayTheSameAfterThePeriodNeedNoUpload`, `twoChangesInARowKeepTheLatestTints`, `slotsAddedAfterAChangeAreReadToo` and the change test.
- `tintsNotFollowedAreNeverReadAgainButStillBuilt` (ADR-194), written before the code: with `followChanges` still a stub, it failed on `asked again`; it passes with the gate, and `TintTableTest` holds 8 tests. After the review: `followingTakesTheTintsAtOnceWhateverTheClock` failed with `expected BUILT, was NONE` and `onlyTheGamesOwnClassesAreTheGames` with `expected true, was false` against stubs, then passed: 10 tests. The in-game runs below ran the commit before that fix.
- Dev client, NeoForge 1.21.1, this branch, Ecliptic Seasons 0.15.6.0.1, the same spot and terms: within a second of each term set, the log said `Biome tints changed with the same biomes ...: 54 biomes read again in 142 us` (summer; 54 slots: 53 biomes and the fallback, the line now says slots), `44 us` (autumn), `49 us` (winter). The captures show the LODs in autumn's yellow and winter's olive, matching the game's terrain at their edge, with no reload.
- 2026-12-12, after the ADR-194 fix, Ecliptic Seasons 0.15.6.1 (0.15.6 on Forge) in the dev client of each other version it ships for, the same spot and terms (summer, autumn, winter), window minimized: NeoForge 26.1.2 (55 slots read again in 65 to 117 us), NeoForge 26.2 (56 slots, 63 to 68 us; its jar's deprecated `logoFile` key stops NeoForge 26.2 on a warning screen, so the run used a copy of the jar without that key, kept in the scratchpad), NeoForge 26.3 (57 slots, 60 to 62 us), Forge 1.20.1 on the rebased code (remapped through a test init script, a new world of the same seed; 53 to 54 slots, 62 to 346 us). Each log has the `Biome tints follow a mod's colors (com.teamtea.eclipticseasons...)` line at join, one change line per term set, and no error; the captures show the LODs yellow in autumn and olive in winter. On Forge 1.20.1 the game's own terrain near the player stayed green through the three terms (the capture with the LODs off shows it), while the LODs turned: that part is the game's drawing with Ecliptic Seasons on that version, not Farfield's.
- Fabric 1.21.1 (Ecliptic Seasons has no Fabric build), the rebased code, without the mod: vanilla tints on the LODs, no `Biome tints follow` line and no change line, so nothing is read after the build; no error.
- ADR-194 measurement, NeoForge 1.21.1 at the worst case (3840x2019, `fov:0.0`, render distance 32, `fog_distance=33554432`; the log said `window height 2019`), `main` (340b010b) against the branch, same run dir, back to back, the means of the 11 or 12 `LOD renderer:` lines of a two-minute window after the view settled (about 23,000 sections drawn):

  | Run | Render thread us | GPU us | `colors` step us per frame | `blends` step us per frame |
  |---|---|---|---|---|
  | `main`, without the mod | 1692 | 4041 | 2.7 | 22.0 |
  | branch, without the mod | 2000 | 4026 | 3.2 | 24.8 |
  | `main` again, without the mod | 1605 | 4017 | 2.5 | 22.0 |
  | `main`, with Ecliptic Seasons | 2010 | 4052 | 3.9 | 24.6 |
  | branch, with Ecliptic Seasons | 1990 | 4058 | 5.5 | 24.8 |

  The GPU times agree within 1 %. The render thread does not: the branch without the mod read 2,000 us against 1,605 and 1,692 for `main`, more than the 87 us between the two runs of `main`, so these three runs alone did not meet the ADR's test. The gap is not in the step that holds this change: `colors`, where the tint table is updated, moved by half a microsecond, inside the spread of `main` itself (2.5 to 3.9). It is in `compiled` (594 and 660 us for `main`, 844 for the branch) and `commands`, which this change does not touch, and `main` with the mod read 2,010 us on `main`'s own code: the render thread's mean varies by about 400 us between runs of the same code here, and within one run its lines range from 1,294 to 2,174 us. Four more runs without the mod, alternated at the user's request (branch, `main`, branch, `main`; the branch on its last commit, 8e09897), settled it:

  | Run | Render thread us | GPU us | `colors` step us per frame |
  |---|---|---|---|
  | branch | 1488 | 4069 | 3.0 |
  | `main` | 2058 | 4135 | 4.0 |
  | branch | 1696 | 4139 | 3.2 |
  | `main` | 1327 | 4151 | 2.9 |

  Over the seven runs without the mod, `main` read 1,327 to 2,058 us (four runs, mean 1,670) and the branch 1,488 to 2,000 us (three runs, mean 1,728): the 58 us between the means is far inside the 731 us between two runs of `main`, so the ADR's test is met. `colors` reads 2.5 to 4.0 us for `main` and 3.0 to 3.2 for the branch.
- With Ecliptic Seasons, the branch's `colors` step costs 5.5 us per frame against 3.9 for `main`: the read once a second (about 100 us over 60 frames).
- The blend after a change, measured: the branch with the mod, a term set at 18:56:30; the stat line of the next 10 s gives 249 us of blends per frame on average and 1,040 us in its longest frame (the 1 ms budget), and the line after it is back to 23 us: the 23,000 sections were blended again within 10 s. The longest LOD frame of that window, 15,006 us, is below `main`'s in the same window after its own term set (18,968 us).

## Not verified

- The snow on the LODs: not part of this subject.
- Leaves whose block color reads the season without going through a resolver (Ecliptic Seasons replaces the spruce and birch leaf colors that way): such a color is most likely taken once, when Farfield builds the block state's look, and would keep that season, also across restarts through the looks cache. Not checked.
- NeoForge 1.21.11: Ecliptic Seasons has no build for it. Fabric with the mod: none exists.
- The production jars with the mod: only dev clients ran it.
- A seasons mod that changes the colors inside the game's own resolvers: not followed (see Done).
- The player's own install.

## After the merge: the user's test

2026-12-13, NeoForge 1.21.1 dev client on `main` (589ce907) with Ecliptic Seasons 0.15.6.0.1, played by the user in `farfield-test` (a birch forest near 2459, -2490 and the snowy taiga at 3050, -170), terms set by hand: the near terrain changes, the LODs follow neither the seasonal leaf colors Ecliptic Seasons sets without a biome resolver (birch and spruce) nor its thick snow. The log of that run reads the follow line and no error. The user made both a subject of 1.4.0: R-32 (the leaves) and R-33 (the snow).
