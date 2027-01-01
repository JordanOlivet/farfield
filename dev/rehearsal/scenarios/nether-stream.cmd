# The Nether streamed by a dev server (ADR-204), about 5 min:
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/nether-stream.cmd fabric:1.21.1 --server --new-world 20261231
# Check, in the server's log: `under a ceiling, sections in solid rock are kept back`, and
# no `caves from block` line before the client's thick fog distance is raised; in the
# client's: preview tiles held, `LOD holes` at 0 at the end; the captures against
# nether-caves.cmd's, in single player at the same places.
wait seconds 20
command gamemode spectator
command execute in minecraft:the_nether run tp @s 1616 84 800 270 5
wait seconds 30
state
screenshot stream-vanilla
command farfieldclient fog thick 4096
wait seconds 50
wait stable 60 3
state
screenshot stream-1
command execute in minecraft:the_nether run tp @s 272 52 1064 135 0
wait seconds 30
wait stable 60 3
state
screenshot stream-2
# The tiles are asked for again at each arrival: one whose file was deleted meanwhile
# from the server's world goes away here too (`preview tiles removed`).
command execute in minecraft:overworld run tp @s 0 150 0
wait seconds 12
command execute in minecraft:the_nether run tp @s 272 52 1064 135 0
wait seconds 25
wait stable 60 3
state
screenshot stream-3
quit
