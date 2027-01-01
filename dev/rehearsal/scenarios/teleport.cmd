# The LODs after a teleport over ground explored first (R-52, ADR-207), about 3 min on a dev client:
#   uv run dev/rehearsal/mod-check.py run dev/rehearsal/scenarios/teleport.cmd fabric:1.21.1 --option renderDistance:12 --setting detail_pixels_per_voxel=1.5
# with --setting noise_preview=false, or with --server. The fault showed on a server without Farfield only, which
# mod-check.py does not start: `runVanillaServer`, a client that joins it as Dev, then run-commands.sh.
# From the snowy village (-192, 160) east by steps of 300 blocks, back to the village, then jumps of 2,000
# and 1,000 blocks, looking back at the village. Look for: the explored strip drawn up to the village in the
# shots taken 1 to 20 s after each jump, and "LOD disc after a teleport" in the log: its radius past 1,500 at 1 s.
wait seconds 10
command gamemode spectator
command time set noon
command weather clear
tp -192 200 160 90 15
wait seconds 7
tp 108 200 160 90 15
wait seconds 7
tp 408 200 160 90 15
wait seconds 7
tp 708 200 160 90 15
wait seconds 7
tp 1008 200 160 90 15
wait seconds 7
tp 1308 200 160 90 15
wait seconds 7
tp 1608 200 160 90 15
wait seconds 7
tp 1908 200 160 90 15
wait seconds 7
tp 2208 200 160 90 15
wait seconds 7
screenshot 0-explored
tp -192 200 160 -90 10
wait seconds 20
wait stable 40 3
state
screenshot 1-village
tp 1808 200 160 90 10
wait seconds 1
screenshot 2-jump2000-01s
wait seconds 1
screenshot 2-jump2000-02s
wait seconds 3
screenshot 2-jump2000-05s
wait seconds 5
screenshot 2-jump2000-10s
wait seconds 10
screenshot 2-jump2000-20s
state
tp -192 200 160 -90 10
wait seconds 1
screenshot 3-back-01s
wait seconds 1
screenshot 3-back-02s
wait seconds 3
screenshot 3-back-05s
wait seconds 5
screenshot 3-back-10s
wait seconds 10
screenshot 3-back-20s
state
tp 808 200 160 90 10
wait seconds 1
screenshot 4-jump1000-01s
wait seconds 1
screenshot 4-jump1000-02s
wait seconds 3
screenshot 4-jump1000-05s
wait seconds 5
screenshot 4-jump1000-10s
wait seconds 10
screenshot 4-jump1000-20s
state
quit
