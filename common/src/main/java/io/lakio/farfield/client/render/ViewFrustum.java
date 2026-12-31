package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.FaceDirections;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** The frame's culling frustum, and where a section lies from the camera. Render thread. */
final class ViewFrustum {

    /** The farthest LODs drawn (E.3b): the fog distance's maximum, the preview's coarsest tiles. */
    static final double MAX_DISTANCE = RenderConfig.MAX_FOG_DISTANCE;
    /**
     * The culling frustum's planes but its near one, which lies at
     * far / 4e6 to keep the far plane's row in float: 33.5 blocks at the
     * largest distance, so a section wholly nearer than that along the view
     * was culled, at the screen's corners first. With a small game view the
     * game's terrain does not cover such sections. The four side planes
     * alone leave out what lies behind the camera.
     */
    private static final int NO_NEAR_PLANE = 0x3F & ~FrustumIntersection.PLANE_MASK_NZ;

    private final FrustumIntersection frustum = new FrustumIntersection();
    /** The matrix of the culling frustum: the GPU culls by its planes too. */
    final Matrix4f cullMatrix = new Matrix4f();

    /**
     * Follows the frame's view.
     *
     * @param selected how far sections are selected, in blocks
     * @param drawn    the farthest drawn geometry, in blocks
     */
    void update(Matrix4f viewRotation, Matrix4f projection, double selected, double drawn) {
        float m11 = Math.abs(projection.m11());
        float m00 = Math.abs(projection.m00());
        float fovY = (float) (2 * Math.atan(1 / m11)) * 1.1f;
        // Far plane past the farthest selected section; near plane no closer than far / 4e6, or the
        // far plane's row is lost in float (at the border's 67 M blocks every section was culled, E.3d).
        float far = (float) Math.min(MAX_DISTANCE * 4, Math.max(Math.max(1024, selected * 2 + (32 << 15) * 2.0),
                drawn * 1.25)); // the ground seen from far above too (ADR-141)
        cullMatrix.setPerspective(fovY, m11 / m00, Math.max(1f, far / 4_000_000f), far).mul(viewRotation);
        frustum.set(cullMatrix);
    }

    static boolean inFrustum(FrustumIntersection f, float x, float y, float z, float size) {
        int r = f.intersectAab(x, y, z, x + size, y + size, z + size, NO_NEAR_PLANE);
        return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
    }

    /** Whether a section overlaps the frustum of the last frame. */
    boolean inView(long key, Vec3 cam) {
        int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        float x = (float) (LodKey.x(key) * (double) size - cam.x);
        float y = (float) (LodKey.y(key) * (double) size - cam.y);
        float z = (float) (LodKey.z(key) * (double) size - cam.z);
        return inFrustum(frustum, x, y, z, size);
    }

    /** The face directions of a section that can face the camera ({@link FaceDirections}), 0 outside the frustum. */
    int visibleFaces(long key, Vec3 cam) {
        int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        float x = (float) (LodKey.x(key) * (double) size - cam.x);
        float y = (float) (LodKey.y(key) * (double) size - cam.y);
        float z = (float) (LodKey.z(key) * (double) size - cam.z);
        if (!inFrustum(frustum, x, y, z, size)) {
            return 0;
        }
        return FaceDirections.front(x, y, z, size);
    }

    /** Squared distance from the camera to a section's center, in blocks. */
    static float centerDistanceSq(long key, Vec3 cam) {
        int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        float x = (float) (LodKey.x(key) * (double) size + size * 0.5 - cam.x);
        float y = (float) (LodKey.y(key) * (double) size + size * 0.5 - cam.y);
        float z = (float) (LodKey.z(key) * (double) size + size * 0.5 - cam.z);
        return x * x + y * y + z * z;
    }

    /** Distance from the camera to the nearest point of a section, in blocks. */
    static double nearestDistance(long key, Vec3 cam) {
        int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        double x = LodKey.x(key) * (double) size;
        double y = LodKey.y(key) * (double) size;
        double z = LodKey.z(key) * (double) size;
        double dx = Math.max(0, Math.max(x - cam.x, cam.x - (x + size)));
        double dy = Math.max(0, Math.max(y - cam.y, cam.y - (y + size)));
        double dz = Math.max(0, Math.max(z - cam.z, cam.z - (z + size)));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Whether the camera is below the middle of a section's height. */
    static boolean cameraBelowMiddle(long key, Vec3 cam) {
        double size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        return cam.y < (LodKey.y(key) + 0.5) * size;
    }
}
