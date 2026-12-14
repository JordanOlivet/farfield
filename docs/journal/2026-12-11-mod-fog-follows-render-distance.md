# Another mod's fog that follows the render distance (R-26)

## Plan

Validated by the user on 2026-12-11, with the three decisions at its end.

### Goal

A fog another mod sets moves out with the LODs when it follows the game's render distance, and stays as it is when it is constant. The rule is the user's (2026-12-11): a fog that moves when the game's render distance changes must move with Farfield's distance too; a fog that is the same everywhere is left alone.

It must cost nothing on a frame where no mod changed the fog, and next to nothing elsewhere: the renderer's frame is a hot path, and the user wants no test paid on every frame.

### What was found

- Antarchy 2.5.2 (NeoForge 1.21.1), in its Elythia dimension, sets a terrain fog of its own once the game has set its fog up: by day from 32 blocks to 90 % of the render distance, by night from 0 to 60 % of it, eased between the two at dusk and dawn. A setting of its own turns it off.
- Today's rule (ADR-181, ADR-183) reads one frame's values: a fog that ends in the last tenth before the far plane is the edge's fog and moves out, one that ends closer is the thick air a mod wants and is kept. Elythia's night fog ends at 60 %: kept, and the LODs stay behind it. The user saw it in a dev client: the fog sat on the game's terrain, the LODs dark behind it, and it moved back when the render distance went from 8 to 32.
- Elythia's day fog ends at 90 % exactly, the rule's limit. The same fog was logged both ways in one session: `moved out ... 32.0 to 115.2 blocks`, then `kept, thicker than the game's own ... 31.999989 to 115.19998 blocks`. A float's rounding decides: a defect of its own.
- One frame cannot tell the two kinds apart: a constant fog and one that follows the render distance can hold the same values. A constant fog at 120 blocks under a far plane of 128 moves out today, wrongly.
- The user's play test, 2026-12-11 (NeoForge 1.21.1 dev client, a new world, render distance 8): arriving in Elythia in the morning, `Terrain fog kept, thicker than the game's own ... 31.98688 to 115.158394 blocks`, a wall of fog about a hundred blocks out; at noon the fog stood far out with the LODs. The dawn easing puts the day fog just under the 90 % limit. Scripted clients that set noon before entering Elythia never logged the kept line, which is why their views were clear.
- A biome of Elythia brings a thick fog of its own at noon too: the user walked into it, the fog closed in, and it lifted on walking out. Which biome, its distances, and whether they follow the render distance were not read: the `Terrain fog` line is logged once per kind, so the log shows no change after the first one. The fix must tell this fog from the day fog; a reading per frame of the values Antarchy sets, in and out of that biome at two render distances, comes first.

### Approach

Ask the game. On a frame where the fog found is not the game's own, Farfield asks the game's fog setup once more, with the LOD fog distance in the place of the render distance, and takes what comes back: a fog that follows the render distance comes back further, a constant one comes back the same. No threshold, and no list of mods.

Paid only when needed:

1. The fog found is exactly the game's own for this far plane (the formula is known): nothing asked, today's path, two float comparisons more. That is every player without a fog mod, and every place where a fog mod does nothing.
2. The fog found differs: one question, and its answer is kept with the values that led to it (the fog found, the far plane, the LOD fog distance). While those values do not change, the answer is reused and nothing is asked.
3. The fog found changes from frame to frame (Elythia's dusk and dawn): one question per frame while it changes.

A mod whose fog depends on how often it is asked (one that eases toward its target at each call): after the question, the game's real setup is asked again, which also puts the game's own values back. If its answer is not the first one's, that mod's fog cannot be asked: Farfield stops asking for the session, says so once in the log, and falls back to today's rule.

Left as they are: the game's own fog (Farfield's own shape, from 60 % of the fog distance, ADR-034), the dimension's thick fog and a boss bar's (ADR-033, ADR-179), fluids, blindness and darkness.

Where the code goes: the decision (the game's own or not, the kept answer, the fog that depends on the calls) in a plain class of `core`, tested alone; `TerrainFog` and the level renderer's wrap stay thin and only carry the values.

### Steps

1. Unit tests of the decision in `core`, written first and seen failing: the game's own fog asks nothing; a kept answer is reused; a fog that follows the distance moves out; a constant one stays; a fog that depends on the calls is given up, once.
2. 1.20.1 and 1.21.1 (NeoForge, Fabric, Forge): the question goes through the level renderer's wrap, so through every mod's change, as the hand-off does (ADR-183). The game's setup holds no state on these versions (read in the game's source, 2026-12-11): it only sets the fog's start, end and shape.
3. Measure before any other mod is checked: the `LOD renderer:` line at the worst case (the hot paths' protocol of `CLAUDE.md`), the jar of `main` against the branch's, back to back, without a fog mod, then in Elythia by day (one question, then none) and through a dusk (one per frame). The questions asked are counted in the log.
4. In a dev client, with captures: Elythia by day, by night and through a dusk; BCLib and Living Horizons, checked for ADR-181 and ADR-183, again; a constant fog (a mod to find, or a test mod in the scratchpad, never committed).
5. 1.21.11 and later: a study first. The game's setup there cannot be asked twice as it is: it eases the rain's fog at each call and builds the fog's color in the same call (read in the game's source, 26.1.2). To find: where mods change the fog on these versions (the loader's fog event, the end of the setup, the ambience's own setup, which is given the render distance), what Antarchy does on 26.1, and whether the part after the game's own can be asked alone. Its result decides whether these versions are done here.
6. An ADR that amends ADR-181 and ADR-183, the listing's compatibility section, the skill of the fog conflicts.

### Test level

Unit for the decision (`:core:test`). No test boots the game: the hand-off is checked in dev clients from the log's `Terrain fog` lines and captures, then by the user in his install.

### Risks

- A mod's fog that depends on the calls: the second ask above catches it. Asking it at all may already have moved its state once: to check on BCLib, Living Horizons and Antarchy.
- A mod that reads the render distance from the game's options, and not from what its fog setup is given, looks constant and is kept, as today. Antarchy does not.
- The look of BCLib's and Living Horizons' fog over the LODs changes if decision 1 below is the wide one: both were checked and liked as they are.
- The cost on a frame that asks: not measured yet (step 3). If it shows on the `LOD renderer:` line through a dusk, the answer is kept for several frames.
- 1.21.11 and later may stay not done (step 5).

### Decided (2026-12-11)

The recommended answer of each: the wide rule (1), a fog that follows the render distance hidden with `fog off` (2), 1.21.11 and later in this subject once step 5 says how (3). The points as they were put:

1. Which fogs are asked. Wide (recommended): every fog that is not the game's own, its answer taken as it is, start and end. Elythia stays one fog from day to night, and the limit at 90 % is gone; BCLib's and Living Horizons' fog, moved out today with Farfield's own shape, would start nearer than today, as they do in the game at a long render distance, and must be checked again. Narrow: only the fogs kept today (ending before the last tenth); BCLib and Living Horizons do not change, but a fog that crosses the limit changes shape at once, as today.
2. The fog hidden by the player (`fog off`). Recommended: a fog that follows the render distance is hidden too, as the game's is; a constant one stays.
3. 1.21.11 and later: in this subject once step 5 says how (recommended, if the study finds a way without asking the game's setup twice), or a subject of its own.

### Two open pull requests on the same code

Found on 2026-12-11, after the plan: two pull requests of other sessions change the fog hand-off, and none is merged.

- #30 (ADR-192): compatibility with Fog by IMB11, which sets its fog as shares of the render distance. While that mod is installed, a fog ending before the last tenth goes to the same shares of the LOD fog distance. It takes the hand-off's distances out of the renderer into a plain class of `core`, and adds a second hook at the return of the game's fog setup on 26.1.2 and later. Its ADR rules out the same scaling for every mod, for the reason this subject starts from: a storm at 30 blocks must stay one. It tells that mod by its id; asking the game tells any mod.
- #31 (ADR-193): a mod's edge fog where the game asked for thick fog (Nether Overworld). It moves the hand-off's reading of the fog into a plain enum of `core`.

What it changes here:

- This subject's code starts once both are merged, on top of them: the same method is rewritten by the three, and stacked pull requests are not the rule.
- On 1.20.1 and 1.21.1 the question asked of the game covers what #30 does by the mod's id. Whether #30's test of the id goes, or stays for the versions where the game cannot be asked, is decided with step 5.
- #30's second hook on 26.1.2 and later is where a mod's fog written at the end of the setup can be read: step 5 starts from it.

### Ruled out

- Telling the kind once per dimension: wrong as soon as a mod's fog changes with the biome or the hour, as Elythia's does.
- Always scaling a mod's fog by its share of the far plane: a constant swamp fog at 40 blocks would move out past 1,000 blocks.
- A list of mods: never finished.
- Asking on every frame, at twice the render distance, to work a rule out: paid by everyone, and wrong where a mod clamps its fog.

## Done

Started 2026-12-14, once #30 and #31 were merged; the branch was rebased on them with no conflict.

- Step 1: `ModFogQuestion` in `core` holds the decision. It tells the game's own fog by vanilla's formula, never asked. It says which fogs are asked: a mod's of kind `EDGE` or `MOD_THICK`, where the distance asked lies past the far plane, unless a fog was given up. It carries the question in flight (`ask`, `answer`, `settle`) and keeps the answer with the fog found, the far plane and the distance asked. `FogHandOff` gives the distance asked (the default fog distance when the fog is turned off) and the fog taken from an answer (none with the fog turned off). Eleven tests in `ModFogQuestionTest` and two more in `FogHandOffTest`. Each was seen failing, against stubs or a planted bug removed after.
- Step 2: on 1.20.1 and 1.21.1 the wrap of the game's call to its fog setup (`LevelRendererMixin`) runs the setup at the distance `TerrainFog.afterSetup` returns, then at the far plane again; `afterAnswer` hands the fog off from the answer. The first question of a session is logged with its fog and answer (`Terrain fog questions: ...`); with the performance logs on, a count follows every 10 s.
- A fog of Fog by IMB11 is not asked: it keeps ADR-192's rule on every version.
- ADR-196 records the rule.

Departure from the plan, to confirm with the user: a constant fog keeps ADR-181's rule, so one that ends in the last tenth still moves out, as before. The plan's wide rule took every answer as it is, which keeps such a fog at the edge. Two reasons. First, a mod that reads the render distance from the game's options rather than from its setup's argument answers the same at any distance, and would then stop moving out where it does today. Second, the case the plan named (a constant fog at 120 blocks under a far plane of 128) has met no mod so far. The question thus changes only the outcome of the fogs that follow the render distance.

What Antarchy 2.5.2 does on NeoForge 1.21.1, which the runs below check:

- Elythia's fog is computed from the distance the game gives its fog setup: by day from 32 blocks to 90 % of it, by night from 0 to 60 %. The question will read it as following the render distance, by day and by night.
- The thick fog the user met at noon is the fungal reserve biome's. On entering it, the biome's fog closes in over about 2 s, toward an end of at most 32 blocks whatever the render distance. Once closed it is constant, and kept as the user wants. While it closes in, it is a mix of the two and reads as following, once a frame.
- Its easing goes by the game's ticks, not by the calls, so asking again gives the same fog.

## Study of 1.21.11 and later (step 5)

Read in the game's source (26.1.2), and in Antarchy 2.5.2 for 26.3:

- The game's setup does two things at each call that a second call would repeat. It advances the rain's fog toward its target by the frame's time, and it computes the fog's color.
- Antarchy writes Elythia's fog at the setup's return, from the render distance in chunks, and records that fog for its sky there. It runs in the default order, after Farfield's hook at the return (order 950, ADR-192), so the hand-off never sees it. The other mods' hooks run in the same call.
- Asking the setup a second time would advance the rain twice in a frame and overwrite what Antarchy recorded. Asking only the part after the game's own (the loader's fog event, the hooks at the return) has no generic way on Fabric, where a mod's hook is a mixin anywhere in the setup.

The plan's decision 3 put these versions in this subject only if a way without a second call came out. None did, so they stay out. To propose: a subject of its own, which starts from where the mods write their fog at the return, and from Sodium reading the fog's data at the default order (ADR-170).
