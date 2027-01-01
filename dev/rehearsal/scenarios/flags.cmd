# The flags of Supplementaries (ADR-206), about 2 min on a dev client:
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/flags.cmd <loader>:<mc> --kit <dir> --option renderDistance:12 --option fov:-1.0 --setting detail_pixels_per_voxel=2
# The kit holds Supplementaries and Moonlight in mods/. Look for: the same flags, place, side and color,
# 150 blocks away (the mod's own, past its 128) and 215 blocks away (LODs).
# On NeoForge 26.1.2 the kit also holds config/neoforge-client.toml with showLoadWarnings = false.
command gamemode spectator
command time set noon
command weather clear
tp 52 153 14 180 5
wait seconds 8
command fill 36 149 -6 68 149 6 minecraft:smooth_stone
command setblock 40 150 0 supplementaries:flag_red[facing=east]
command setblock 46 150 0 supplementaries:flag_yellow[facing=west]
command setblock 50 150 0 supplementaries:flag_blue[facing=north]
command setblock 54 150 0 supplementaries:flag_lime[facing=south]
command fill 58 150 0 58 152 0 minecraft:oak_fence
command setblock 58 153 0 supplementaries:flag_white[facing=east]
command setblock 64 150 0 supplementaries:flag_light_blue[facing=west]
command setblock 64 151 0 minecraft:stone
command setblock 67 150 0 minecraft:magenta_banner[rotation=0]
wait seconds 8
screenshot 1-near
tp 52 153 150 180 2
wait seconds 4
wait stable 20 3
state
screenshot 2-game-150
tp 52 153 215 180 2
wait seconds 4
wait stable 30 3
state
screenshot 3-lod-215
quit
