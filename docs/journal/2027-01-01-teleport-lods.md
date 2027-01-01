# The LODs hidden after a teleport (R-52)

A player's report (CurseForge, 2026-12-31): after a teleport within the area already loaded, the LODs of the place left are gone and have to load again. The player did not say whether it was in single player or on a server. The decision is ADR-207; this file holds what was ruled out, the checks and the measure.

## What it was

Scene `dev/rehearsal/scenarios/teleport.cmd` and variants of it, Fabric 1.21.1, render distance 12, the detail of a 4K screen (1.5 pixels per voxel in a window of 854x480). The radius of the disc one second after the jump, from the `LOD disc after a teleport` lines:

| Case | Jump | Before | After |
|---|---|---|---|
| Single player, distance 16,384 | 1,000, 4,000 and 8,000 blocks | 16,263 or more | the code path is the same |
| Single player, preview off | 2,000 and 1,000 blocks | 2,079 and 1,651 | the code path is the same |
| Server with Farfield | 2,000 and 1,000 blocks | 4,096 and 4,078 | 4,099 and 4,078 |
| Server without Farfield | 2,000 blocks, back, 1,000 blocks | 160 until the next jump 20 s later, 2,924 to 3,845 ready sections hidden | 2,079, 2,505 and 1,512 |
| The Nether, single player, dimension fog pushed back | 900 blocks | 192, 2,010 sections hidden | 1,048 |
| The Nether, server with Farfield, dimension fog pushed back | 900 blocks | 160, 1,824 sections hidden | 1,041 |

Ruled out on the way, both first read in the code as likely causes:

- The disc that starts again although the LODs are in memory: with a preview it takes in the whole distance within a second, at every distance of jump tried.
- The eviction of a mesh unused for 10 s: the view back after 20 s or more elsewhere was whole at one second.

On a server with Farfield the Nether keeps its disc at the first entry, for the 15 s in which a first tile may still come; the jumps after that show everything at once.

With the dimension fog left as the game has it, the Nether draws no LOD past the game's own terrain, so nothing was hidden there by default.

A new world in single player (seed 4242) still starts its disc at the game's view distance and grows it as before: 192 blocks at 2 s, the whole distance between 10 and 20 s, on both sides.

## Frame time

Fabric 1.21.1 dev client at the worst case: 3840x2019, `fov:0.0`, render distance 32, fog at 33,554,432 blocks, a new world, then a jump of 4,000 blocks; before, after, after, before, in one session. The code measured is the first version of the fix; the later change touches only a client joined to a server. Mean time a frame of the `LOD renderer:` lines of 10 s:

| Three lines | Side | Render thread, LODs (us) | GPU, LODs (us) |
|---|---|---|---|
| At the village, 22,400 to 22,650 sections, the view still filling | before | 2,245 and 1,963 | 3,188 and 3,256 |
| | after | 2,085 and 2,031 | 3,166 and 3,245 |
| From about 10 s after the jump, 22,100 to 22,680 sections | before | 1,611 and 1,590 | 3,210 and 3,233 |
| | after | 1,679 and 1,607 | 3,238 and 3,257 |

No difference past the spread of the runs.

The added code runs only while the disc does, once a selection: two reads in memory in single player. The longest frames, 4 to 39 ms before and 18 to 52 ms after, fall on a different step each time on both sides (commands, draw, selection, blends), which looks like pauses of the JVM; this was not proven.

## Not run

Another loader or Minecraft version: the change calls nothing that differs between them. A LAN guest. The player's own case was not confirmed by the player.
