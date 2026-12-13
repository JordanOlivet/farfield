package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc;

import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.render.TintTable;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Biome tints for the shader: per biome of an LOD world and per tint kind
 * (one kind per {@link ColorResolver} a block color asks for: grass, foliage
 * and water first, then those of mods), the tint in ABGR8. Slot
 * {@code biome id + 1}, slot 0 being the fallback biome for unknown ids,
 * as quads store them ({@code Quad#biome}). Render thread only.
 */
final class BiomeTints {

    static final int KINDS = 8;

    /**
     * Ecliptic Seasons moves its colors in steps of a tenth of a game day, about two
     * minutes: a second shows a change soon enough, and a read costs one resolver call
     * per biome and kind.
     */
    private static final long READ_AGAIN_NANOS = 1_000_000_000L;

    private final List<ColorResolver> resolvers = new ArrayList<>(List.of(
            BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER));
    private final TintTable table = new TintTable(KINDS, READ_AGAIN_NANOS);
    private boolean following;
    private final SlotTints source = new SlotTints();
    private final Set<ColorResolver> failed = new HashSet<>();

    BiomeTints() {
        resolvers.forEach(this::follow);
    }

    /** The kind of a resolver, added if new; -1 when all kinds are taken (the caller bakes the color). */
    int kindOf(ColorResolver resolver) {
        int kind = resolvers.indexOf(resolver);
        if (kind < 0 && resolvers.size() < KINDS) {
            kind = resolvers.size();
            resolvers.add(resolver);
            follow(resolver);
            table.reset();
        }
        return kind;
    }

    /** Forgets the table (new level or resource reload); kinds stay, as materials refer to them. */
    void reset() {
        table.reset();
    }

    /**
     * Rebuilds the table when biomes or kinds were added, and, once a resolver
     * is not the game's own, reads the tints again every {@link #READ_AGAIN_NANOS}:
     * a seasons mod changes them with the same biomes.
     *
     * @return true if the table changed and must be uploaded
     */
    boolean update(KeyRegistry biomes, Registry<Biome> registry, Biome fallback) {
        source.begin(biomes, registry, fallback);
        long start = following ? System.nanoTime() : 0L;
        int size = biomes.size() + 1;
        TintTable.Change change = table.update(size, resolvers.size(), source, start);
        if (change == TintTable.Change.CHANGED) {
            Farfield.LOG.info("Biome tints changed with the same biomes (a mod's colors, such as its season): "
                    + "{} biome slots read again in {} us", size, (System.nanoTime() - start) / 1000);
        }
        return change != TintTable.Change.NONE;
    }

    /**
     * Follows the tints' changes once a resolver is not the game's own: the game's
     * give a biome the same color for good, a mod's may change it (Ecliptic Seasons
     * replaces the grass and foliage ones). Decided once per resolver, so without
     * such a mod the frame reads nothing again (ADR-194).
     */
    private void follow(ColorResolver resolver) {
        if (!following && !TintTable.isGameClass(resolver.getClass().getName())) {
            following = true;
            table.followChanges();
            Farfield.LOG.info("Biome tints follow a mod's colors ({}): read again every second",
                    resolver.getClass().getName());
        }
    }

    /** A mod's tints are followed: its other colors may change too ({@link ConstantTints}). */
    boolean following() {
        return following;
    }

    /** Kinds in use: the first ones of each slot in {@link #table()}. */
    int kinds() {
        return resolvers.size();
    }

    int[] table() {
        return table.table();
    }

    /** Valid entries of {@link #table()}. */
    int length() {
        return table.length();
    }

    /** The tints of a slot's biome; the table asks for a slot's kinds in a row, so its biome is looked up once. */
    private final class SlotTints implements TintTable.Source {

        private KeyRegistry biomes;
        private Registry<Biome> registry;
        private Biome fallback;
        private int slot;
        private Biome biome;

        void begin(KeyRegistry biomes, Registry<Biome> registry, Biome fallback) {
            this.biomes = biomes;
            this.registry = registry;
            this.fallback = fallback;
            slot = -1;
        }

        @Override
        public int tint(int slot, int kind) {
            if (slot != this.slot) {
                this.slot = slot;
                biome = slot == 0 ? null : lookup(registry, biomes.key(slot - 1));
                if (biome == null) {
                    biome = fallback;
                }
            }
            return BiomeTints.this.tint(resolvers.get(kind), biome);
        }
    }

    private static Biome lookup(Registry<Biome> registry, String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        return id == null ? null : Mc.value(registry, id);
    }

    /** White when the resolver fails; warned once per resolver, as a followed table is read again every second. */
    private int tint(ColorResolver resolver, Biome biome) {
        int rgb;
        try {
            rgb = resolver.getColor(biome, 0, 0);
        } catch (RuntimeException e) {
            if (failed.add(resolver)) {
                Farfield.LOG.warn("Biome tint of {} failed, the LODs use white for it", resolver, e);
            }
            rgb = 0xFFFFFF;
        }
        return MaterialColors.abgr(rgb, 0xFF);
    }
}
