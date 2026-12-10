package com.bangmod.client;

import com.bangmod.BangMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Small textures for the effects, generated in code (no image files needed). */
public final class BangTextures {

    /** Manga-style ink burst for the impact (shape comes from InkShapes). */
    public static final ResourceLocation INK = new ResourceLocation(BangMod.MODID, "dynamic/ink_burst");
    public static final ResourceLocation VIGNETTE = new ResourceLocation(BangMod.MODID, "dynamic/vignette");

    private static boolean created;

    private BangTextures() {}

    private interface PixelFn {
        /** x and y go from -1 to 1. Returns {r, g, b, a} from 0 to 1. */
        float[] color(float x, float y);
    }

    /** Must be called on the render thread (any render event is fine). */
    public static void ensureCreated() {
        if (created) return;
        created = true;
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        tm.register(INK, makeInk(128));
        tm.register(VIGNETTE, make(128, BangTextures::vignettePixel));
    }

    /** Black edges, clear middle. */
    private static float[] vignettePixel(float x, float y) {
        float r = Mth.sqrt(x * x + y * y);
        return new float[]{0.0F, 0.0F, 0.0F, smooth(0.55F, 1.3F, r)};
    }

    private static DynamicTexture makeInk(int size) {
        float[][] coverage = InkShapes.burst(size, 1337L);
        NativeImage img = new NativeImage(size, size, true);
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                img.setPixelRGBA(px, py, abgr(0.03F, 0.03F, 0.035F, coverage[py][px]));
            }
        }
        DynamicTexture tex = new DynamicTexture(img);
        tex.setFilter(true, false);
        return tex;
    }

    private static DynamicTexture make(int size, PixelFn fn) {
        NativeImage img = new NativeImage(size, size, true);
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                float fx = (px + 0.5F) / size * 2.0F - 1.0F;
                float fy = (py + 0.5F) / size * 2.0F - 1.0F;
                float[] c = fn.color(fx, fy);
                img.setPixelRGBA(px, py, abgr(c[0], c[1], c[2], c[3]));
            }
        }
        DynamicTexture tex = new DynamicTexture(img);
        tex.setFilter(true, false);
        return tex;
    }

    /** NativeImage stores pixels as ABGR. */
    private static int abgr(float r, float g, float b, float a) {
        int ir = (int) (Mth.clamp(r, 0.0F, 1.0F) * 255.0F);
        int ig = (int) (Mth.clamp(g, 0.0F, 1.0F) * 255.0F);
        int ib = (int) (Mth.clamp(b, 0.0F, 1.0F) * 255.0F);
        int ia = (int) (Mth.clamp(a, 0.0F, 1.0F) * 255.0F);
        return (ia << 24) | (ib << 16) | (ig << 8) | ir;
    }

    private static float smooth(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
