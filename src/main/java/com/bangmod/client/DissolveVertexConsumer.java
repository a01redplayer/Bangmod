package com.bangmod.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Wraps the buffers a mob draws into and changes each vertex's color and alpha:
 *  - darkness spreads outward from the impact point ("corruption")
 *  - then a ragged edge eats the model away from the impact point, with a red rim at the edge.
 * Most mob models use a cutout shader that throws away pixels with alpha under 0.1, so lowering
 * alpha per vertex makes the model genuinely dissolve, for any model shape.
 */
public class DissolveVertexConsumer implements VertexConsumer {

    /** Per-frame settings shared by every buffer of one mob. */
    public static final class Params {
        final float hx, hy, hz;      // impact point, relative to the mob's position
        final float invMaxR;         // 1 / size of the mob, so distances go 0..1
        final float spread;          // how far the darkness has spread (0..1.3)
        final float front;           // how far the dissolve edge has eaten (-0.25..1.25)
        final boolean dissolving;

        public Params(float hx, float hy, float hz, float maxR, float spread, float front, boolean dissolving) {
            this.hx = hx;
            this.hy = hy;
            this.hz = hz;
            this.invMaxR = 1.0F / Math.max(0.1F, maxR);
            this.spread = spread;
            this.front = front;
            this.dissolving = dissolving;
        }
    }

    private final VertexConsumer delegate;
    private final Matrix4f toLocal;
    private final Params p;
    private final Vector3f tmp = new Vector3f();
    private float lx, ly, lz;

    public DissolveVertexConsumer(VertexConsumer delegate, Matrix4f toLocal, Params params) {
        this.delegate = delegate;
        this.toLocal = toLocal;
        this.p = params;
    }

    private void setPos(float x, float y, float z) {
        toLocal.transformPosition(tmp.set(x, y, z));
        lx = tmp.x;
        ly = tmp.y;
        lz = tmp.z;
    }

    /** Returns {r, g, b, a} multipliers for the last vertex position. */
    private float[] mods() {
        float dx = lx - p.hx, dy = ly - p.hy, dz = lz - p.hz;
        float d = Mth.sqrt(dx * dx + dy * dy + dz * dz) * p.invMaxR;
        float n = noise(lx, ly, lz);

        float dark = Mth.clamp((p.spread - d - n * 0.5F) * 3.0F, 0.0F, 1.0F) * 0.88F;
        float r = 1.0F - dark * 0.70F;
        float g = 1.0F - dark * 0.95F;
        float b = 1.0F - dark * 0.91F;
        float a = 1.0F;

        if (p.dissolving) {
            float v = d + n - p.front;
            a = Mth.clamp(v * 6.0F + 0.1F, 0.0F, 1.0F);
            float rim = Mth.clamp(1.0F - Math.abs(v) * 6.0F, 0.0F, 1.0F);
            r += (0.95F - r) * rim;
            g += (0.06F - g) * rim;
            b += (0.10F - b) * rim;
        }
        return new float[]{r, g, b, a};
    }

    private static float noise(float x, float y, float z) {
        return 0.09F * Mth.sin(x * 9.1F + y * 3.7F) * Mth.sin(y * 7.3F - z * 5.9F)
                + 0.06F * Mth.sin(z * 11.7F + x * 4.3F + y * 2.1F);
    }

    // Fast path used by entity models
    @Override
    public void vertex(float x, float y, float z, float red, float green, float blue, float alpha,
                       float texU, float texV, int overlayUV, int lightmapUV, float normalX, float normalY, float normalZ) {
        setPos(x, y, z);
        float[] m = mods();
        delegate.vertex(x, y, z, red * m[0], green * m[1], blue * m[2], alpha * m[3],
                texU, texV, overlayUV, lightmapUV, normalX, normalY, normalZ);
    }

    // Step-by-step path used by some layers
    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        setPos((float) x, (float) y, (float) z);
        delegate.vertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer color(int red, int green, int blue, int alpha) {
        float[] m = mods();
        delegate.color((int) (red * m[0]), (int) (green * m[1]), (int) (blue * m[2]), (int) (alpha * m[3]));
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        delegate.uv(u, v);
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        delegate.overlayCoords(u, v);
        return this;
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        delegate.uv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        delegate.normal(x, y, z);
        return this;
    }

    @Override
    public void endVertex() {
        delegate.endVertex();
    }

    @Override
    public void defaultColor(int red, int green, int blue, int alpha) {
        delegate.defaultColor(red, green, blue, alpha);
    }

    @Override
    public void unsetDefaultColor() {
        delegate.unsetDefaultColor();
    }
}
