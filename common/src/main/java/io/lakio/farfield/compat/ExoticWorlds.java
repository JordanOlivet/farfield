package io.lakio.farfield.compat;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.world.WorldWrap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * The shape the mod Exotic Worlds gives a level: a world that wraps around
 * on X, on Z or both (roadmap R-23, plan exotic-worlds). Read through its
 * public API by reflection, so nothing of it loads when it is absent: the
 * server's answer for a server level, the shape the server declared for a
 * client level (synced before the level's first chunk).
 */
public final class ExoticWorlds {

    private static final String PACKAGE = "com.exoticworlds.api.v1.";
    private static final boolean PRESENT =
            ExoticWorlds.class.getClassLoader().getResource("com/exoticworlds/api/v1/ExoticWorldsApi.class") != null;

    private ExoticWorlds() {
    }

    /** The level's wrap, or null when the mod is absent or the level does not loop. */
    public static WorldWrap wrapOf(Level level) {
        if (!PRESENT) {
            return null;
        }
        try {
            Optional<?> shape = level.isClientSide()
                    ? (Optional<?>) api("ExoticWorldsClientApi").getMethod("shapeOf", ResourceKey.class)
                            .invoke(null, level.dimension())
                    : (Optional<?>) api("ExoticWorldsApi").getMethod("shapeOf", Level.class).invoke(null, level);
            return shape.isPresent() ? wrap(shape.get(), level) : null;
        } catch (ReflectiveOperationException | ClassCastException e) {
            Farfield.LOG.warn("Exotic Worlds: its API did not answer as expected for {}; Farfield draws it as an"
                    + " endless world", level.dimension().location(), e);
            return null;
        }
    }

    private static WorldWrap wrap(Object shape, Level level) throws ReflectiveOperationException {
        Class<?> type = api("ToroidalShape");
        Method loops = type.getMethod("loops", Direction.Axis.class);
        Method minBlock = type.getMethod("minBlock", Direction.Axis.class);
        Method widthBlocks = type.getMethod("widthBlocks", Direction.Axis.class);
        boolean loopsX = (Boolean) loops.invoke(shape, Direction.Axis.X);
        boolean loopsZ = (Boolean) loops.invoke(shape, Direction.Axis.Z);
        int minX = (Integer) minBlock.invoke(shape, Direction.Axis.X);
        int widthX = (Integer) widthBlocks.invoke(shape, Direction.Axis.X);
        int minZ = (Integer) minBlock.invoke(shape, Direction.Axis.Z);
        int widthZ = (Integer) widthBlocks.invoke(shape, Direction.Axis.Z);
        if (!loopsX && !loopsZ) {
            return null;
        }
        Method foldOriented = type.getMethod("foldOriented", BlockPos.class);
        Method isIdentity = api("ToroidalShape$Oriented").getMethod("isIdentity");
        BlockPos pastX = new BlockPos(loopsX ? minX + widthX : 0, 0, loopsZ ? minZ : 0);
        BlockPos pastZ = new BlockPos(loopsX ? minX : 0, 0, loopsZ ? minZ + widthZ : 0);
        for (BlockPos probe : new BlockPos[] {pastX, pastZ}) {
            if (!(Boolean) isIdentity.invoke(foldOriented.invoke(shape, probe))) {
                Farfield.LOG.warn("Exotic Worlds: {} mirrors the world at an edge, which Farfield does not draw;"
                        + " it draws it as an endless world", level.dimension().location());
                return null;
            }
        }
        int lapShiftX = 0;
        if (loopsZ) {
            // The fold of a block one lap past Z tells how far X moved: the mod's shift option.
            BlockPos folded = (BlockPos) type.getMethod("fold", BlockPos.class).invoke(shape, pastZ);
            lapShiftX = folded.getX() - pastZ.getX();
        }
        return WorldWrap.of(loopsX, minX, widthX, loopsZ, minZ, widthZ, lapShiftX);
    }

    private static Class<?> api(String name) throws ClassNotFoundException {
        return Class.forName(PACKAGE + name, false, ExoticWorlds.class.getClassLoader());
    }
}
