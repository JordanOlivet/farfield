package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.render.FollowedColors;
import io.lakio.farfield.lod.BlockKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block colors baked into the looks that a mod may move: those that ask no
 * biome resolver (birch and spruce leaves), which Ecliptic Seasons changes
 * with the season from inside the game's own block colors. Asked only while
 * a mod's tints are followed ({@link BiomeTints#following}, ADR-194); their
 * block states are looked at as the world brings them, then their colors read
 * again every second. Tint index 0, the one leaves use. Render thread only.
 */
final class ConstantTints {

    private static final long READ_AGAIN_NANOS = 1_000_000_000L;
    /** Block states looked at per frame: the first frames that follow have a whole world's. */
    private static final int LOOKED_AT_PER_FRAME = 256;
    /** Followed colors read per frame: a second's read is spread over frames. */
    private static final int READ_PER_FRAME = 128;
    private static final int NO_COLOR = -1;
    private static final int[] NONE = new int[0];

    private final FollowedColors followed = new FollowedColors(READ_AGAIN_NANOS, READ_PER_FRAME);
    private final TintProbe probe = new TintProbe();
    private final java.util.Set<String> failed = new java.util.HashSet<>();
    private int lookedAt;
    private boolean logged;

    /**
     * The ids whose block color changed since their look was baked, or was never
     * read: only built ones ({@code built}), the others are read once they are.
     */
    int[] changed(KeyRegistry registry, java.util.function.IntPredicate built, Biome probeBiome, long nowNanos) {
        BlockColors blockColors = Minecraft.getInstance().getBlockColors();
        int end = Math.min(registry.size(), lookedAt + LOOKED_AT_PER_FRAME);
        for (; lookedAt < end; lookedAt++) {
            if (color(blockColors, registry.key(lookedAt), probeBiome) != NO_COLOR) {
                followed.follow(lookedAt);
            }
        }
        if (!logged && followed.size() > 0) {
            logged = true;
            Farfield.LOG.info("LOD looks follow the block colors a mod may change without a biome (such as its"
                    + " season's leaves): read again every second");
        }
        if (!followed.due(nowNanos)) {
            return NONE;
        }
        int[] ids = followed.changed(id -> color(blockColors, registry.key(id), probeBiome), built, nowNanos);
        int moved = followed.takeMoved();
        if (moved > 0) {
            Farfield.LOG.info("LOD looks: {} block colors changed (a mod's, such as its season), baked again", moved);
        }
        return ids;
    }

    /** Another world or a resource reload: its block states are looked at again. */
    void reset() {
        followed.clear();
        lookedAt = 0;
    }

    /** A block color that asks no biome resolver, {@link #NO_COLOR} for none or a failure. */
    private int color(BlockColors blockColors, String key, Biome probeBiome) {
        BlockState state = BlockKeys.state(key);
        if (state == null) {
            return NO_COLOR;
        }
        state = BlockKeys.lookOf(state);
        try {
            probe.reset(state, probeBiome);
            //? if >=26.1 {
            /*net.minecraft.client.color.block.BlockTintSource source = blockColors.getTintSource(state, 0);
            int color = source == null ? NO_COLOR : source.colorInWorld(state, probe, BlockPos.ZERO);
            *///?} else {
            int color = blockColors.getColor(state, probe, BlockPos.ZERO, 0);
            //?}
            return probe.resolver() == null ? color : NO_COLOR;
        } catch (RuntimeException e) {
            if (failed.add(key)) {
                Farfield.LOG.warn("LOD looks: the block color of {} failed, not followed", key, e);
            }
            return NO_COLOR;
        }
    }
}
