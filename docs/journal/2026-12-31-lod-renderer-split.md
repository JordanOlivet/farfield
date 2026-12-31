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

- The biggest is `CompiledSections` (519 lines); `LodRenderer` is at 491 and off the ratchet's list, which goes from 18 files to 17.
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
