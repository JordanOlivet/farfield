# The LODs under Darkness and Blindness (R-36), about 1 min on a dev client: each effect with the
# LODs, then without. The two captures of an effect must be alike.
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/effect-fog.cmd <loader>:<mc>... \
#       --changed 2-darkness=3-darkness-no-lods --changed 4-blindness=5-blindness-no-lods
# Single player only: with --server, `farfield render` answers that the command is `farfieldclient`.
command gamemode spectator
command time set noon
command weather clear
tp 48 170 32 0 15
wait seconds 10
wait stable 40 3
state
screenshot 1-clear
command effect give @s minecraft:darkness 120 0 true
wait seconds 6
state
screenshot 2-darkness
command farfield render off
wait seconds 2
screenshot 3-darkness-no-lods
command farfield render on
command effect clear @s
wait seconds 4
command effect give @s minecraft:blindness 120 0 true
wait seconds 4
screenshot 4-blindness
command farfield render off
wait seconds 2
screenshot 5-blindness-no-lods
command farfield render on
command effect clear @s
wait seconds 8
screenshot 6-after
quit
