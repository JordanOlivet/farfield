# A shader pack over the LODs, switched off and on again, about 3 min on a dev client.
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/shader-pack.cmd <loader>:26.3 --kit <dir>
# The kit holds Iris and Sodium in mods/, the pack in shaderpacks/ and config/iris.properties, which
# names it (shaderPack=<file>, enableShaders=true). Put the pack's file name in the `shader` line below.
# Single player only: with --server, `farfield render` answers that the command is `farfieldclient`.
wait stable 40 3
command gamemode spectator
command execute in minecraft:overworld run tp @s 48 170 32 0 25
command time set 6000
command weather clear
wait stable 40 3
state
screenshot pack
command farfield render off
wait seconds 4
state
screenshot pack-lods-off
command farfield render on
shader off
wait stable 40 3
state
screenshot nopack
shader ComplementaryReimagined_r5.10.1.zip
wait seconds 8
state
screenshot pack-again
shader off
wait seconds 6
state
screenshot nopack-again
quit
