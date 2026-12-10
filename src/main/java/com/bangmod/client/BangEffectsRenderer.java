package com.bangmod.client;

import com.bangmod.BangMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client side of Bang's impact: the void opening, the shockwave ring, the creeping corruption,
 * the dissolve, and the particles as the mob fades into nothing.
 */
@Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BangEffectsRenderer {

    private static final class Mark {
        final float ox, oy, oz;
        final long start;
        final int duration;
        final boolean doom;

        Mark(float ox, float oy, float oz, long start, int duration, boolean doom) {
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.start = start;
            this.duration = duration;
            this.doom = doom;
        }

        float age(long now, float pt) {
            return (now - start) + pt;
        }

        float progress(long now, float pt) {
            return age(now, pt) / duration;
        }
    }

    private static final Map<Integer, Mark> MARKS = new HashMap<>();
    private static ClientLevel lastLevel;
    private static boolean innerRender;
    private static MultiBufferSource realBuffers;

    private static final DustParticleOptions ASH_BLACK = new DustParticleOptions(new Vector3f(0.05F, 0.0F, 0.02F), 0.9F);
    private static final DustParticleOptions ASH_RED = new DustParticleOptions(new Vector3f(0.5F, 0.02F, 0.06F), 0.6F);

    private BangEffectsRenderer() {}

    /** Called when the server says Bang hit something. */
    public static void addMark(int entityId, float ox, float oy, float oz, int duration, boolean doom) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        MARKS.put(entityId, new Mark(ox, oy, oz, mc.level.getGameTime(), Math.max(1, duration), doom));
    }

    public static void clientTick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            MARKS.clear();
            lastLevel = level;
        }
        if (level == null || MARKS.isEmpty()) return;

        long now = level.getGameTime();
        RandomSource rand = level.random;
        Iterator<Map.Entry<Integer, Mark>> it = MARKS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Mark> entry = it.next();
            Mark mark = entry.getValue();
            Entity entity = level.getEntity(entry.getKey());
            float t = mark.progress(now, 0.0F);

            if (entity == null || t > (mark.doom ? 1.6F : 1.0F)) {
                it.remove();
                continue;
            }
            if (!mark.doom) continue;

            // While corrupting: a rare red wisp from the opening
            if (t < 0.55F && rand.nextInt(4) == 0) {
                level.addParticle(ASH_RED,
                        entity.getX() + mark.ox + (rand.nextFloat() - 0.5F) * 0.2F,
                        entity.getY() + mark.oy + (rand.nextFloat() - 0.5F) * 0.2F,
                        entity.getZ() + mark.oz + (rand.nextFloat() - 0.5F) * 0.2F,
                        0.0, 0.02, 0.0);
            }
            // While dissolving: specks drifting off the body, building up toward the end
            if (t >= 0.5F && t <= 1.0F) {
                int count = 1 + (int) ((t - 0.5F) * 8.0F);
                float w = entity.getBbWidth();
                float h = entity.getBbHeight();
                for (int i = 0; i < count; i++) {
                    level.addParticle(rand.nextInt(3) == 0 ? ASH_RED : ASH_BLACK,
                            entity.getX() + (rand.nextFloat() - 0.5F) * w,
                            entity.getY() + rand.nextFloat() * h,
                            entity.getZ() + (rand.nextFloat() - 0.5F) * w,
                            0.0, 0.04, 0.0);
                }
            }
        }
    }

    /** Doomed mobs are re-drawn through the dissolve wrapper. */
    @SubscribeEvent
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        if (innerRender) return;
        LivingEntity entity = event.getEntity();
        Mark mark = MARKS.get(entity.getId());
        if (mark == null || !mark.doom) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        float pt = event.getPartialTick();
        float t = mark.progress(mc.level.getGameTime(), pt);

        float w = entity.getBbWidth();
        float h = entity.getBbHeight();
        float maxR = Mth.sqrt(2.0F * w * w + h * h);
        float spread = Mth.clamp(t / 0.5F, 0.0F, 1.0F) * 1.3F;
        float dissolve = smoothstep(0.5F, 1.0F, t);
        DissolveVertexConsumer.Params params = new DissolveVertexConsumer.Params(
                mark.ox, mark.oy, mark.oz, maxR, spread,
                -0.25F + dissolve * 1.5F + smoothstep(0.85F, 1.0F, t) * 1.5F, // last stretch also eats far-out parts (wings, tails)
                t >= 0.5F);

        PoseStack ps = event.getPoseStack();
        Matrix4f toLocal = new Matrix4f(ps.last().pose()).invert();
        MultiBufferSource real = event.getMultiBufferSource();
        MultiBufferSource wrapped = type -> new DissolveVertexConsumer(real.getBuffer(type), toLocal, params);

        event.setCanceled(true);
        LivingEntityRenderer renderer = event.getRenderer();
        float yaw = Mth.lerp(pt, entity.yRotO, entity.getYRot());
        innerRender = true;
        realBuffers = real;
        try {
            renderer.render(entity, yaw, pt, ps, wrapped, event.getPackedLight());
        } finally {
            innerRender = false;
            realBuffers = null;
        }
    }

    /** The void opening and shockwave ring, drawn on any marked entity. */
    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity entity = event.getEntity();
        Mark mark = MARKS.get(entity.getId());
        if (mark == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        BangTextures.ensureCreated();
        MultiBufferSource buffers = innerRender && realBuffers != null ? realBuffers : event.getMultiBufferSource();
        float pt = event.getPartialTick();
        float age = mark.age(mc.level.getGameTime(), pt);
        float t = age / mark.duration;
        float holeSize = 0.2F * Mth.clamp(Math.max(entity.getBbWidth(), entity.getBbHeight() * 0.5F), 0.6F, 2.5F);

        // Void opening: snaps open, then slowly widens and pulses until it swallows the mob
        float open = smoothstep(0.0F, 5.0F, age);
        float voidScale;
        if (mark.doom) {
            float grow = 1.0F + 0.8F * Mth.clamp(t / 0.95F, 0.0F, 1.0F);
            float pulse = 1.0F + 0.06F * Mth.sin(age * 0.35F);
            float close = 1.0F - smoothstep(0.93F, 1.0F, t);
            voidScale = holeSize * open * grow * pulse * close;
        } else {
            voidScale = holeSize * open * (1.0F - smoothstep(0.5F, 1.0F, t));
        }

        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(mark.ox, mark.oy, mark.oz);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());

        if (voidScale > 0.001F) {
            VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(BangTextures.VOID));
            quad(vc, ps, voidScale, 1.0F, 1.0F, 1.0F, 1.0F);
        }

        // Shockwave ring: one fast pulse right at impact (stands in for a distortion wave)
        float ringT = age / 9.0F;
        if (ringT < 1.0F) {
            float fade = (1.0F - ringT) * (1.0F - ringT);
            float size = holeSize * (1.2F + 5.0F * (1.0F - (1.0F - ringT) * (1.0F - ringT)));
            VertexConsumer vc = buffers.getBuffer(RenderType.eyes(BangTextures.RING));
            quad(vc, ps, size, fade, fade * 0.9F, fade * 0.9F, 1.0F);
        }
        ps.popPose();
    }

    /** Camera-facing square, drawn from both sides. */
    private static void quad(VertexConsumer vc, PoseStack ps, float half, float r, float g, float b, float a) {
        Matrix4f m = ps.last().pose();
        Matrix3f n = ps.last().normal();
        // front
        vertex(vc, m, n, -half, -half, 0.0F, 1.0F, r, g, b, a);
        vertex(vc, m, n, half, -half, 1.0F, 1.0F, r, g, b, a);
        vertex(vc, m, n, half, half, 1.0F, 0.0F, r, g, b, a);
        vertex(vc, m, n, -half, half, 0.0F, 0.0F, r, g, b, a);
        // back
        vertex(vc, m, n, -half, half, 0.0F, 0.0F, r, g, b, a);
        vertex(vc, m, n, half, half, 1.0F, 0.0F, r, g, b, a);
        vertex(vc, m, n, half, -half, 1.0F, 1.0F, r, g, b, a);
        vertex(vc, m, n, -half, -half, 0.0F, 1.0F, r, g, b, a);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v,
                               float r, float g, float b, float a) {
        vc.vertex(m, x, y, 0.0F)
                .color(r, g, b, a)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(n, 0.0F, 0.0F, 1.0F)
                .endVertex();
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
