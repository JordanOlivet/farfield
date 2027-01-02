# The animated textures on the LODs (R-55)

The user's request, after the lava's color (R-18) and the dark textures (R-54): the animated blocks move on the LODs too. The decision is ADR-208.

## Counted first

The game has 49 animated block textures, 572 frames in all, 32 at most in one; 23 fade from a frame to the next. The user's NeoForge pack has 716, 17,108 frames, 400 at most in one.

## Checks

A scene of seven strips of one block each, high in the air, the game drawing their near end and the LODs the rest; 16 captures 7 ticks apart. For each side, the mean color of the strip over time (its spread, in levels of 255, on the channel that moves most) and the correlation between the two sides:

| Block | Fabric 1.21.1, game / LODs | Follows | Forge 1.20.1 | NeoForge 1.21.11 | Fabric 26.3 |
|---|---|---|---|---|---|
| Lava | 7.39 / 7.71 | 0.99 | 0.99 | 1.00 | 1.00 |
| Prismarine | 2.15 / 2.21 | 0.99 | 1.00 | 0.97 | 0.96 |
| Magma | 0.71 / 0.62 | 0.99 | 0.99 | 0.80 | 0.94 |
| Sea lantern | 0.37 / 0.55 | 0.98 | 0.99 | 0.97 | 0.94 |
| Water | 1.31 / 0.51 | 0.75 | 0.67 | 0.80 | 0.76 |

Stone, still, moves on neither side. No error naming Farfield in any run. Water follows less closely: its mean color hardly changes, and the LODs draw it from smaller levels of its texture. The log says what ran: `LOD animations: 34 tiles move, 580 KB of frames, baked in 90 ms`, spread over the frames at 1 ms each at most.

`AnimationTimelineTest` counts the steps as the game does, tick by tick. Seen failing with a step one tick too long.

## Found by the review, corrected before the merge

- The materials were noted by the mesher's threads: an old world's job could note an id after the change of world, and that block then never moved. They are now noted on the render thread, when a mesh arrives.
- A look whose turn came before it was built could read past the end of the looks' array. It now waits.
- A look baked again for a mod's color could be animated twice, and its frames mix two colors. It stays still instead.
- The pixels of every sprite met were kept a second time. Only the looks that move read pixels now, and do not keep them.

## Frame time

Fabric 1.21.1, worst case (window 3840x2019, field of view 70, render distance 32, maximum draw distance), 29 tiles moving, in the order main, animations, animations, main, last line of each run: 844, 792, 782 and 815 us a frame on the render thread, 4,535, 3,650, 3,443 and 3,795 us on the GPU. The step that bakes and uploads takes 4 us a frame, 0 before. The GPU's figures drift between runs of the same code by more than any difference between the two.

## Not verified

- The user's pack, whose animated blocks are many more: each 128 tiles that move add a row of the atlas to upload at each tick.
- A shader pack; Sodium; 26.1.2 and 26.2, compiled only.
- A texture with holes in some of its frames only: it keeps the rule of its typical frame (ADR-208).
