# 2026-12-06: dimensions where Farfield does nothing (R-20)

Branch `feat/dimension-exclude`. A user asked in a comment for a list of dimensions where Farfield generates and draws nothing: they saw generation they did not want in one. The user asked them which dimension, and whether it comes from a mod that could be made compatible instead; the list is useful either way, in the meantime. Roadmap R-20, version 1.3.2.

## Plan

Validated by the user ("vas-y", with R-20 in 1.3.2).

**Goal**: a dimension listed in a setting gets no LOD store, no import, no preview, nothing streamed, and the client builds and draws nothing there.

**Approach**: a `dimension_exclude` key on each side, read as `preview_feature_exclude` is (ids separated by commas or spaces, `*` matching anything). Server (`farfield-server.properties`, which single player reads too): the LOD pipeline's storage answers none for the dimension, the noise preview does not open there, `/farfield pregen` refuses it and the spawn's task is not added when the Overworld is listed. Client (`farfield-client.properties`): no stream session there, no client-mode store, nothing drawn.

**Test level**: unit (`core`: the keys' default, round trip and matching), then a dev server with `minecraft:the_nether` listed, read from its log.

**Risks**: the renderer asks every frame whether its dimension is left out (answered from a map, one lookup); a level object kept by the pipeline's memory of refused dimensions (it keeps the dimension's key instead).

## Found

- Farfield never generates real chunks: the preview samples the world's noise on its own copy. What the user saw is the preview's tiles, the LOD store on disk, or the CPU both take.
- Before this, nothing filtered dimensions: the server pipeline took every `ServerLevel`, the client's every `ClientLevel`, the import at start every dimension with region files, and the preview every dimension with a noise generator and no ceiling.
- `LodPipeline`'s storage function already meant "null leaves the level alone", and no storage answered null: the exclusion goes there, and the pipeline remembers the refused dimension so the setting is not matched again at each chunk.

## Done

- `IdPatterns` (`core`): the pattern list matching of `ServerConfig.excludesFeature`, extracted in a commit of its own that changes no behavior.
- `ServerConfig.dimensionExclude` and `RenderConfig.dimensionExclude`, with `excludesDimension`, read, written with a comment, and the previous constructors kept.
- Server: `LodServer.excluded` feeds the pipeline's storage, `PreviewDimension.open`, `/farfield pregen start|spawn` and the spawn's pregeneration task. The pipeline logs `LODs of <dimension> (server): none, its dimension is left alone (dimension_exclude)` once per dimension.
- Client: `RenderSettings.excludesDimension` (answers kept per dimension, cleared when the settings load, a log line on the first refusal) gates `LodWorldProvider.current`, the stream session of `StreamSessions.tick` and the client-mode storage of `LodClient`.
- The Modrinth listing names the key in its server settings.
- `NoisePreview` and `StreamClient` are above the ratchet's threshold: the part each change touches was extracted first, in a commit of its own that changes no behavior, at the user's request ("tant qu'à y être"). `NoisePreview`'s inner `Dimension` and its `open` became `PreviewDimension` (2,076 lines to 1,801); `StreamClient`'s static session holder (`tick`, `streaming`, `world`, `of`, `pending`, `receive`, `onClientStopping`) became `StreamSessions`, which the loaders call (1,122 to 1,025). Both stay above 600: splitting them below it was left out, as a subject of its own.
- The user's reply named the dimension: Zoni's Void Dimension, whose noise fills with air. Its preview showed islands the world never has; that fix is R-21, on its own branch.

### After the review

The diff was reviewed by an agent without this session's context. What it found, and what changed:

- A server-excluded dimension left the client's hello unanswered: the client asked six times, a minute, then logged "another version?" and built its own LODs from the chunks it receives. The server now answers that hello at once (`StreamDeclines`, extracted first from `StreamServer` in a commit that changes no behavior, since `StreamServer` is above the threshold).
- A plain refusal still let the client build its own LODs there. The user: "il faut aussi que le client cesse de générer de son côté aussi, sinon le fix n'a pas d'intérêt. Le serveur dicte ce qui doit et ne doit pas être généré/rendu". Plan, validated by the user ("go"): the refusal names the dimension (`Welcome.excluded`, a session of -1 with the dimension filled, the same shape in every protocol version, so no version bump); the client remembers it for the connection in `StreamSessions`, opens no session there and stays in streaming mode, so client mode never starts and nothing is drawn; the server sends it before the version check and while streaming is off. Test level: unit (`StreamProtocolTest`), then a dev client on a dev server with the Nether listed. Risk: a 1.3.1 client reads a plain refusal and builds its own LODs there. ADR-190.
- `/farfield import` in a listed dimension said "already running, or no region files": it now names `dimension_exclude`, as `/farfield pregen` does.
- Pregen tasks created before their dimension was listed (the spawn's task when the Overworld is listed later) kept the pregen threads busy and stayed "0 of N" for good. They now wait without running, say so at start (`Noise preview pregen <id>: left alone, ...`) and in `/farfield pregen list`, and run again once the dimension leaves the list.
- The preview's refusal names its cause (`not built (listed in dimension_exclude)`) apart from "no noise generator, or a ceiling".
- A pattern with a typo matched nothing and said nothing: the server logs the list it read at start (`Dimensions left alone (dimension_exclude): ...`).

## Verified

- Unit: `ServerConfigTest` and `RenderConfigTest` `dimensionExclusionsMatchIdsWithStarsAndRoundTrip`, and `StreamProtocolTest.anExclusionNamesItsDimensionAndAPlainRefusalNamesNone`. Each was seen failing on a planted bug (`excludesDimension` answering false in both configs: 2 tests of 2 failed; `Welcome.excluded()` answering false: 1 of 11 failed), then passing once it was removed.
- `projectCheck` on each commit of the branch; `build` of every loader and Minecraft version on the code tip.
- NeoForge 1.21.1 dev server, `dimension_exclude=minecraft:the_nether`: `Dimensions left alone (dimension_exclude): minecraft:the_nether` at start; `farfield pregen start 0 0 256 minecraft:the_nether` answered `minecraft:the_nether is listed in dimension_exclude (farfield-server.properties): Farfield does nothing there.`; a `forceload` there logged `LODs of minecraft:the_nether (server): none, its dimension is left alone (dimension_exclude)`.
- The same server with a Fabric 1.21.1 dev client (`-PquickPlayServer`, minimized window): the Overworld streamed (`LOD streaming to Dev: minecraft:overworld (session 1, new store)`, 409 sections drawn). Teleported to the Nether, the server logged `Noise preview of minecraft:the_nether: not built (listed in dimension_exclude)` and `LOD streaming: Dev is in minecraft:the_nether, listed in dimension_exclude: nothing built or drawn there`; the client `LOD streaming: the server leaves minecraft:the_nether alone (its dimension_exclude): no LODs built or drawn there`, and in the minute there no `Client mode` line, no client LOD store, no `sections drawn` line. Back in the Overworld, `session 2, same store` and 391 sections drawn again.

## Not verified

- The client's own `dimension_exclude` (in `farfield-client.properties`) on a server: not run; its gates are the ones the server's exclusion now uses (`StreamSessions.tick`), plus `LodClient`'s storage and `LodWorldProvider.current`.
- Single player with the Nether listed: not run; the integrated server goes through the same `LodServer` and `PreviewDimension` paths as the dedicated one.
- A 1.3.1 client on a server that lists a dimension: by design it reads a plain refusal and builds its own LODs there (ADR-190).
- A server with `streaming=false` and a listed dimension: not run. A second review found that client mode, still running from the dimension left, can store the chunks that arrive before the server's answer, on the first entry only; client mode now asks the remembered list before it opens a store or draws, and the residue is written in ADR-190's limits with the alternative rejected (waiting for the answer drops chunks and leaves holes).
- The hot path: `LodWorldProvider.current` asks the per-dimension cache once a frame; not measured.
- The player's own install: their answer is awaited.
