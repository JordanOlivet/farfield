# The Nether's caves past the generated terrain (ADR-204), about 5 min on a dev client:
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/nether-caves.cmd fabric:1.21.1 --new-world 20261231
# The places see 620 to 700 blocks of cave on that seed, past the 8 chunks of the run.
# Check, in the game log: `Noise preview of minecraft:the_nether: caves from block` comes
# only after `fog thick 4096`, since under the game's own thick fog nothing is built;
# in the captures: no hole and no doubled wall where the real chunks end, against
# nether-1-real, which has the preview off.
command gamemode spectator
wait seconds 5
command execute in minecraft:the_nether run tp @s 1616 84 800 270 5
wait seconds 35
state
screenshot nether-1-vanilla
command farfield fog thick 4096
wait seconds 50
wait stable 90 3
state
screenshot nether-1
command farfield debug levels on
wait seconds 3
screenshot nether-1-levels
command farfield debug levels off
command farfield preview off
wait seconds 8
screenshot nether-1-real
command farfield preview on
wait seconds 15
tp 272 52 1064 135 0
wait seconds 20
wait stable 60 3
state
screenshot nether-2
tp 1040 84 1472 0 10
wait seconds 20
wait stable 60 3
state
screenshot nether-3
tp 1448 60 392 135 0
wait seconds 20
wait stable 60 3
state
screenshot nether-4
quit
