# Dark textures lighter on the LODs than in the game (R-54)

Found by the user in the Nether: after the lava's fix (R-18), the line between the game's terrain and the LODs still showed on netherrack, whose texture never changes.

## What it was

The face atlas is an sRGB texture, so the GPU decodes its bytes by the sRGB standard's curve. Its bytes were encoded by a plain 2.2 power, the one used everywhere else in the LODs' colors, and the shader encodes the result by that power again. The two curves agree in the middle and part in the dark: 99 came out as 99, 41 as 45, 20 as 27. Every dark texture was drawn too light in every dimension, since the atlas exists.

The bytes of the atlas are now written for the curve the GPU decodes by (`AtlasCurve`, in `core`). The looks cache keeps the bytes it always had, so nothing is baked again.

Ruled out: the 2.2 power replaced by the standard's curve everywhere. The biome tint multiplies in linear space, and only a plain power gives there what the game gets by multiplying the encoded values.

## Checks

`AtlasCurveTest` takes the 256 values through the GPU's decoding and the shader's power. Seen failing with the bytes written as before.

Seven blocks read out of eleven strips of one block each, high in the air, the game drawing their near end and the LODs the rest; the difference between the two sides (LOD less game, levels of 255, red, green, blue), Fabric 1.21.1, mean of 8 captures:

| Block | Before | After |
|---|---|---|
| Blackstone | 4.7, 5.1, 4.6 | 1.4, 1.6, 0.9 |
| Black concrete | 10.2, 9.2, 8.2 | 1.2, 1.2, 1.1 |
| Coal block | 7.0, 7.1, 7.1 | 0.9, 0.6, 0.6 |
| Obsidian | 7.1, 7.8, 5.7 | 1.4, 1.2, 1.4 |
| Deepslate | 1.4, 1.4, 1.2 | 0.7, 0.7, 0.7 |
| Stone | 0, 0, 0 | 1.0, 1.0, 1.0 |
| Dark oak planks | 3.1, 4.8, 7.6 | 1.1, 1.2, 0.6 |

In the Nether, LOD over game: netherrack from 1.01, 1.15, 1.16 to 1.01, 1.03, 1.06; lava from 1.00, 1.03, 1.50 to 1.00, 1.02, 1.17. In the strips, lava, netherrack, grass and white concrete fell outside the part the script reads.

Under a shader pack with the Voxy contract, the test that tells a wholly tinted texel from a mixed one compares a linear value with a threshold; the threshold moved with the curve, so the same texels pass as before.

## The light since 1.21.11

The same strips showed a second difference on 1.21.11 and 26.3, there before this change: stone 6 levels darker on the LODs. Up to 1.21.1 the game reads its lightmap at level / 16, between a level and the one below; since 1.21.11 it adds half a level and reads the level itself. Sodium made the same change. The LODs kept the old reading everywhere; they now follow the version (`GlCompat.lightmapOffset`).

LOD less game, red, green, blue:

| Block | 1.21.11 NeoForge, before | after | 26.3 Fabric, before | after |
|---|---|---|---|---|
| Stone | -6.2, -6.2, -6.2 | 0.1, 0.1, 0.1 | -5.9, -5.9, -5.9 | 0.1, 0.1, 0.1 |
| Deepslate | -4.5, -4.5, -4.5 | 0.2, 0.2, 0.3 | -3.9, -3.9, -4.0 | 0.2, 0.2, 0.3 |
| Dark oak planks | -2.7, -1.2, -0.2 | 0.9, 1.5, 0.8 | -2.2, -1.0, 0.6 | 0.8, 1.0, 1.6 |
| Blackstone | -0.3, 0.0, -0.8 | 1.9, 1.8, 1.9 | -0.3, 0.2, -0.6 | 1.7, 2.2, 1.9 |
| Coal block | 1.1, 1.0, 1.0 | 2.1, 2.2, 2.2 | 1.0, 1.1, 1.1 | 2.0, 2.1, 2.1 |
| Black concrete | 2.0, 0.0, 1.8 | 3.0, 0.0, 1.9 | 2.0, 0.0, 1.8 | 3.0, 1.0, 2.7 |
| Obsidian | 3.7, 4.3, 2.0 | 4.9, 5.2, 3.7 | 3.9, 4.6, 2.0 | 5.0, 5.5, 3.7 |

"Before" has the dark textures' fix already. Fabric 1.21.1 and Forge 1.20.1 read their light as before, and give the figures of the first table.

## Frame time

Fabric 1.21.1, worst case (window 3840x2019, field of view 70, render distance 32, maximum draw distance), in the order main, fix, fix, main, last line of each run: 3,351, 3,362, 3,414 and 3,657 us a frame on the GPU, 773, 787, 778 and 805 us on the render thread. No difference beyond that of two runs of the same code. Measured before the light's commit, which leaves 1.21.1's shader as it was; 1.21.11 and later add one constant to a coordinate and were not measured. Converting the tiles costs 25 ms for 45,000 of them, once, as they enter the atlas.

## What remains

- A step or two of rounding, and the texture's grain, which the LODs lose a little nearer than the game.
- On 1.21.11 and later, high-contrast dark textures stay up to 5 levels lighter (obsidian). Not looked into; the game may average its smaller textures another way there.
- No shader pack was run.
