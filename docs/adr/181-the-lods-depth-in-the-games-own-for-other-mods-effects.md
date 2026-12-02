# ADR-181 — The LODs' depth in the game's own, for other mods' effects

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
