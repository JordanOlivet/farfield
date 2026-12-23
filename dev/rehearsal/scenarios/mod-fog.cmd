# Another mod's fog and sky over the LODs, about 4 min on a dev client: the forest at noon, dusk and
# night, the End, the Nether.
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/mod-fog.cmd <loader>:<mc>... --kit <dir>
# Read the `Terrain fog` lines and the sections drawn of each view in the report, and the sheet.
# 26.x refuses `gamerule doDaylightCycle false`: the time is set again before each view.
wait stable 60 3
command gamemode spectator
command execute in minecraft:overworld run tp @s -925 150 1390 0 10
command weather clear
command time set 6000
wait stable 60 3
command time set 6000
wait seconds 2
state
screenshot noon
command time set 12300
wait seconds 4
state
screenshot low
command time set 18000
wait seconds 12
state
screenshot night
command time set 6000
command execute in minecraft:the_end run tp @s 420 110 0 90 10
wait stable 25 3
wait seconds 10
state
screenshot end
command execute in minecraft:the_nether run tp @s 48 80 32 0 10
wait stable 25 3
state
screenshot nether
quit
