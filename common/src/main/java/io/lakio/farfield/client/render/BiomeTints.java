package io.lakio.farfield.client.render;

import io.lakio.farfield.compat.Mc;

import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.render.TintTable;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.List;

/**
 * Biome tints for the shader: per biome of an LOD world and per tint kind
 * (one kind per {@link ColorResolver} a block color asks for: grass, foliage
 * and water first, then those of mods), the tint in ABGR8. Slot
 * {@code biome id + 1}, slot 0 being the fallback biome for unknown ids,
 * as quads store them ({@code Quad#biome}). Render thread only.
 */
final class BiomeTints {

    static final int KINDS = 8;

    private final List<ColorResolver> resolvers = new ArrayList<>(List.of(
            BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER));
    private final TintTable table = new TintTable(KINDS);
    private final SlotTints source = new SlotTints();

    /** The kind of a resolver, added if new; -1 when all kinds are taken (the caller bakes the color). */
    int kindOf(ColorResolver resolver) {
        int kind = resolvers.indexOf(resolver);
        if (kind < 0 && resolvers.size() < KINDS) {
            kind = resolvers.size();
            resolvers.add(resolver);
            table.reset();
        }
        return kind;
    }

    /** Forgets the table (new level or resource reload); kinds stay, as materials refer to them. */
    void reset() {
        table.reset();
    }

    /**
     * Rebuilds the table when biomes or kinds were added.
     *
     * @return true if the table changed and must be uploaded
     */
    boolean update(KeyRegistry biomes, Registry<Biome> registry, Biome fallback) {
        source.begin(biomes, registry, fallback);
        return table.update(biomes.size() + 1, resolvers.size(), source);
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
            return BiomeTints.tint(resolvers.get(kind), biome);
        }
    }

    private static Biome lookup(Registry<Biome> registry, String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        return id == null ? null : Mc.value(registry, id);
    }

    private static int tint(ColorResolver resolver, Biome biome) {
        int rgb;
        try {
            rgb = resolver.getColor(biome, 0, 0);
        } catch (RuntimeException e) {
            rgb = 0xFFFFFF;
        }
        return MaterialColors.abgr(rgb, 0xFF);
    }
}
