# `LodRenderer.java` split by role (R-13)

## Plan

- Goal: `LodRenderer.java` (5,332 lines) and every class taken out of it under the ratchet's threshold of 600 lines, with no change of behavior.
- Approach: one role per class, one class per commit, the members moved as they are. A class gets its collaborators by its constructor, and they keep the same field name everywhere, so the moved code reads as before. The mixins and the commands keep calling the same static methods of `LodRenderer`.
- Test level: none new. No behavior changes, and no unit test reaches the renderer, which needs a game and a GPU. In their place: Error Prone and the compilers of the six Minecraft versions at each commit, a comparison of the old code lines with the new ones, a review, and a client run beside the version before.
- Risks: a call moved to another place of the frame, a counter or a list no longer emptied at a world switch, a field read before it is set, and a slower frame.

## Done

`LodRenderer` keeps the static entry points, the start, the order of a frame and the switch to another world. 32 classes came out:

| Part | Classes |
|---|---|
| On the GPU | `Resident`, `ResidentSections`, `QuadBuffer`, `SectionOcclusion`, `BiomeBlends`, `LookUploads`, `RememberedSizes` |
| Drawn | `SelectionThread`, `SelectionTrigger`, `SectionSelection`, `DrawnSections`, `RevealDisc`, `PreviewHandOver`, `FarCulling`, `DrawCommands`, `LodPasses`, `PackPrograms`, `CompiledSections`, `ViewFrustum`, `LodFog` |
| Meshes | `StaleSections`, `WantedMeshes`, `MeshRequests`, `MeshResult`, `SectionMesher`, `MeshSwaps`, `MeshUploads`, `SectionRewrites` |
| Logs | `FrameStats`, `GpuTimers`, `HoleDetector`, `ViewFill` |

- The biggest is `CompiledSections` (519 lines); `LodRenderer` is at 495 and off the ratchet's list, which goes from 18 files to 17.
- Taken out with the move: two sinks nothing read (`drawSink`, `wantSink`), and comments left above the wrong member.
- The constructors are long, up to 14 collaborators for `LodPasses` and `FrameStats`: they draw or report what all the others hold. Handing them `LodRenderer` itself would have hidden that and made its fields open.
- The skills, the shaders' comments and the mixins' comments name the new classes.

## Traps met

- The level lock is read from the selectors (`SelectionThread.locked`), not from the setting: they differ until the next selection.
- The fields of `LodRenderer` are in the order the classes need each other. The compiler catches a field read before its line in an initializer, not one read inside a constructor.
- A counter emptied with each stat line is emptied with the performance logs off too, or the first line after turning them on counts since the start.
- Stonecutter's replacements of 26.x write the simple name `GlCompat`: a file with a replaced call imports it, or 26.3 alone fails to compile.

## Review

Two agents without this session's context compared the old class with the new ones, one for the GPU and the draws, one for the meshes and the selection. Neither found a change of behavior. Fixed: comments naming a class the code had left, a javadoc on the wrong field, a test made again every 60 frames, two writes from outside into another class's state. Left as it was before the split: `RememberedSizes` ignores an error on its small file without a log line.

## Verified

- Each commit: `projectCheck` and the `common` sources of the six Minecraft versions compile (the first two commits were compiled on the six versions afterwards).
- `projectCheck build` on the last extraction: every loader and version, the unit tests, 12 jars.
- Every code line of the old class was looked for in the new ones by a script: what differs is a rename or a call to a collaborator.

## The frame, before and after

Fabric 1.21.1 dev client, `62e4fd05` against `7560b6ec`, four games in turn (before, after, before, after), no other game on the PC. The worst case, read back in the log: window height 2019 (3840x2019), draw distance 33,554,432, render distance 32, fov 0.0, no frame cap. Each game makes the same new world, fills its view for 45 s, holds a still view, then replays the `east` flight. Means weighted by the frames of each `LOD renderer:` line, over the six lines from 40 s after the first:

| | Before | After |
|---|---|---|
| Render thread | 2.01 and 1.90 ms | 1.90 and 1.68 ms |
| GPU | 3.20 and 3.25 ms | 3.21 and 3.25 ms |
| Frames in 60 s | 9,660 and 9,969 | 9,915 and 10,637 |
| Frames over 50 ms | 12 and 9 | 10 and 8 |
| Longest LOD frame | 62 and 62 ms | 58 and 51 ms |

No cost shows. The render thread's lower figures after are not claimed as a gain: the two games of one side differ as much. The first 40 s, while the view fills, are too uneven from one game to the next to compare.

The captures (pixels that differ by more than 16 of 255): in the still view 1.49 and 0.99 % between before and after, 2.45 and 2.01 % between two games of the same code; after the flight 0.15 and 0.04 %, against 0.18 and 0.12 %.

One error line, in the first game after the split, as the world closed: `LOD maintenance of minecraft:overworld failed`, a `RejectedExecutionException` from `LodWorld.buildAll`, whose executor was already shutting down. This branch changes nothing in `core` nor in the server's code, and the line did not come back in the second game. Not looked into further.

## Dimensions and a shader pack

Fabric 1.21.1, the test world, 854x480, `a44de2b4`; no error line from Farfield in either game.

- Overworld, Nether, End, back to the same spot of the overworld: 611 sections drawn and 1,925 resident before and after, no hole left, the two captures 0.22 % apart. The Nether and the End log open holes, as games before the split did (at most 2,920 columns).
- Complementary Reimagined 5.9.3 with Iris 1.8.8 and Sodium 0.6.13, on, off, on again, off again: the programs are built both times, the framebuffers complete, the two captures with the pack 0.08 % apart, the two without 0.00 %.
- The same scene on the code before the split: 611 sections drawn against 612, captures 1.20 to 1.65 % apart. The difference is in the ground the game generated: at its largest spot, old code and new code agree in one game (0.00 %) where two games of the new code differ (14 %).

Seen on the way, in the old code as in the new one: with Sodium and no pack, the game's frozen sea is darker than the LODs' and draws a stepped edge where they meet. Not looked into here.

## Not verified

- Leaving to the title and joining again: read by the reviews, not run (the test harness cannot leave a world).
- The other loaders and Minecraft versions in a game: compiled only.
- A client on a server.
- A pack through the Distant Horizons contract, and the other packs.
