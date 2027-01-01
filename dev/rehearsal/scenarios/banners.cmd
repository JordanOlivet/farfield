# Banners in the LODs (R-51, ADR-205), about 1 min on a dev client: a row of banners seen near, as
# the game draws them, then from 70 blocks as LODs, from the front, the back and the side.
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/banners.cmd <loader>:<mc>... \
#       --option renderDistance:2 --option fov:-1.0
# With renderDistance:12 and another --out, the game draws them from the same 70 blocks: past the 64
# where it stops by itself.
# From the left in 1 and 2: a fence, standing banners facing south, west, north, east and between
# south and west, one between west and north a little in front, two wall banners, then a pillar with one on its west and one on its east side.
command gamemode spectator
command time set noon
command weather clear
tp 52 153 14 180 5
wait seconds 8
command fill 38 149 -4 66 149 4 minecraft:smooth_stone
command setblock 40 150 0 minecraft:oak_fence
command setblock 42 150 0 minecraft:red_banner[rotation=0]
command setblock 45 150 0 minecraft:blue_banner[rotation=4]
command setblock 48 150 0 minecraft:yellow_banner[rotation=8]
command setblock 51 150 0 minecraft:lime_banner[rotation=12]
command setblock 54 150 0 minecraft:white_banner[rotation=2]
command setblock 56 150 2 minecraft:black_banner[rotation=6]
command fill 57 150 -1 61 153 -1 minecraft:stone_bricks
command setblock 58 152 0 minecraft:magenta_wall_banner[facing=south]
command setblock 60 152 0 minecraft:orange_wall_banner[facing=south]
command fill 64 150 0 64 153 0 minecraft:stone_bricks
command setblock 63 152 0 minecraft:cyan_wall_banner[facing=west]
command setblock 65 152 0 minecraft:purple_wall_banner[facing=east]
wait seconds 9
screenshot 1-near
tp 52 153 70 180 2
wait seconds 4
wait stable 30 3
state
screenshot 2-lod-front
tp 52 153 -70 0 2
wait seconds 4
wait stable 30 3
screenshot 3-lod-back
tp -20 153 0 -90 2
wait seconds 4
wait stable 30 3
screenshot 4-lod-side
quit
