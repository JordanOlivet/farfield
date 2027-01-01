package io.lakio.farfield.core.preview;

/** Moves a preview tile from one store's material and biome ids to another's (ADR-068). */
final class PreviewTileIds {

    private PreviewTileIds() {
    }

    /** See {@link PreviewTile#remapIds}. */
    static void remap(PreviewTile t, int[] materials, int[] biomes) {
        t.below = mapId(materials, t.below);
        t.water = mapId(materials, t.water);
        t.ice = mapId(materials, t.ice);
        t.iceberg = mapId(materials, t.iceberg);
        if (t.cave != null) {
            t.cave.remapIds(materials, biomes);
            return;
        }
        t.plantGround = mapId(materials, t.plantGround);
        t.canopySnow = mapId(materials, t.canopySnow);
        for (int i = 0; i < t.top.length; i++) {
            t.top[i] = mapId(materials, t.top[i]);
            t.filler[i] = mapId(materials, t.filler[i]);
            if (t.canopy[i] != 0) {
                int w = t.canopy[i];
                t.canopy[i] = PreviewTile.canopyWord(mapId(materials, PreviewTile.canopyMaterial(w)), PreviewTile.canopyTop(w), PreviewTile.canopyThickness(w),
                        PreviewTile.canopySnowy(w));
            }
        }
        for (int i = 0; i < t.biomes.length; i++) {
            t.biomes[i] = mapId(biomes, t.biomes[i]);
        }
        t.kinds.replaceAll(k -> new PreviewTile.TreeKind(mapId(materials, k.trunk()), mapId(materials, k.leaves()), k.height(),
                k.radius(), k.crownHeight(), k.shape(), mapId(materials, k.snow())));
        t.buildings.replaceAll(b -> new PreviewTile.Building(b.x(), b.z(), b.width(), b.depth(), b.floor(), b.top(),
                mapId(materials, b.wall()), mapId(materials, b.roof())));
        t.plantKinds.replaceAll(m -> mapId(materials, m));
        for (int[] runs : t.features) {
            if (runs != null) {
                for (int j = 1; j < runs.length; j += 2) {
                    runs[j] = mapId(materials, runs[j]);
                }
            }
        }
        for (int i = 3; i < t.pits.length; i += PreviewTile.PIT_INTS) {
            t.pits[i] = mapId(materials, t.pits[i]);
        }
    }

    static int mapId(int[] map, int id) {
        if (id < 0) {
            return id;
        }
        if (id >= map.length) {
            throw new IllegalArgumentException("no mapping for id " + id);
        }
        return map[id];
    }
}
