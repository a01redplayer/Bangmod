package com.bangmod.client;

import com.bangmod.BangAbility;
import com.bangmod.BangMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Client side of Bang's impact, modelled on the manga panel:
 *  - no projectile, no glow: the force is invisible
 *  - the instant it lands, a band of the target is simply gone, and black ink bursts out
 *    away from the shooter
 *  - the force carries on into the wall behind, which cracks in a crater
 *  - then (kept from before) the rest of the mob is slowly consumed over 10 seconds.
 */
@Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BangEffectsRenderer {

    private static final class Mark {
        final float ox, oy, oz;    // impact point relative to the entity
        final float dx, dy, dz;    // shot direction
        final long start;
        final int duration;
        final boolean doom;
        final float rx, ry;        // size of the erased band
        final float spin;          // random rotation so every ink burst looks different

        Mark(float ox, float oy, float oz, Vec3 dir, long start, int duration, boolean doom, Entity e) {
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.dx = (float) dir.x;
            this.dy = (float) dir.y;
            this.dz = (float) dir.z;
            this.start = start;
            this.duration = Math.max(1, duration);
            this.doom = doom;
            this.rx = Math.max(0.25F, e.getBbWidth() * 0.9F);
            this.ry = Mth.clamp(e.getBbHeight() * 0.18F, 0.2F, 0.9F);
            this.spin = (e.getId() * 137 + (int) start * 31) % 360;
        }

        Mark withDoom(boolean newDoom, int newDuration, Entity e) {
            return new Mark(ox, oy, oz, new Vec3(dx, dy, dz), start, newDuration, newDoom, e);
        }

        float age(long now, float pt) {
            return (now - start) + pt;
        }

        float progress(long now, float pt) {
            return age(now, pt) / duration;
        }
    }

    /** A cracked block in a crater, fading out over time. */
    private static final class Crack {
        final int id;
        final BlockPos pos;
        final int stage;
        final long start;
        int shown = -2;

        Crack(int id, BlockPos pos, int stage, long start) {
            this.id = id;
            this.pos = pos;
            this.stage = stage;
            this.start = start;
        }
    }

    private static final int CRACK_HOLD_TICKS = 50;
    private static final int CRACK_FADE_STEP = 4;

    private static final Map<Integer, Mark> MARKS = new HashMap<>();
    private static final List<Crack> CRACKS = new ArrayList<>();
    private static int nextCrackId = -100000;
    private static ClientLevel lastLevel;
    private static boolean innerRender;
    private static MultiBufferSource realBuffers;

    // The shooter draws their own hit instantly; this lets us skip the server's copy of it
    private static int predictedId = Integer.MIN_VALUE;
    private static long predictedAt;

    private static final DustParticleOptions INK_SPECK = new DustParticleOptions(new Vector3f(0.02F, 0.02F, 0.025F), 1.0F);

    private BangEffectsRenderer() {}

    // ===== Starting effects =====

    /** Called by the shooter's own game on release, so the impact lands in the same frame as the sound. */
    public static void predictShot(LocalPlayer player) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        BangAbility.Shot shot = BangAbility.trace(player, level, e -> !isDoomed(e.getId()));
        if (shot.impact() == null) return;
        Entity target = shot.target();
        boolean doom = target != null && BangAbility.dooms(target);
        int id = target == null ? -1 : target.getId();
        predictedId = id;
        predictedAt = level.getGameTime();
        startImpact(level, id, shot.impact(), shot.direction(), doom ? BangAbility.DOOM_TICKS : 20, doom);
    }

    /** Called when the server confirms a hit (for everyone who can see it). */
    public static void onServerHit(int id, Vec3 impact, Vec3 dir, int duration, boolean doom) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (id == predictedId && level.getGameTime() - predictedAt <= 20) {
            // Already drawn when we released; just make sure we agree with the server
            predictedId = Integer.MIN_VALUE;
            Mark mark = MARKS.get(id);
            Entity e = level.getEntity(id);
            if (mark != null && e != null && mark.doom != doom) {
                MARKS.put(id, mark.withDoom(doom, duration, e));
            }
            return;
        }
        startImpact(level, id, impact, dir, duration, doom);
    }

    public static boolean isDoomed(int entityId) {
        Mark m = MARKS.get(entityId);
        return m != null && m.doom;
    }

    private static void startImpact(ClientLevel level, int id, Vec3 impact, Vec3 dir, int duration, boolean doom) {
        long now = level.getGameTime();
        Entity entity = id == -1 ? null : level.getEntity(id);
        if (entity != null) {
            Vec3 off = impact.subtract(entity.position());
            MARKS.put(id, new Mark((float) off.x, (float) off.y, (float) off.z, dir, now, duration, doom, entity));
        }

        // Ink flung out the far side, away from the shooter
        RandomSource rand = level.random;
        Vec3 burstAt = entity != null ? new Vec3(entity.getX(), impact.y, entity.getZ()) : impact.subtract(dir.scale(0.1));
        for (int i = 0; i < 14; i++) {
            Vec3 v = dir.scale(0.12 + rand.nextDouble() * 0.22)
                    .add((rand.nextDouble() - 0.5) * 0.16, (rand.nextDouble() - 0.5) * 0.16, (rand.nextDouble() - 0.5) * 0.16);
            level.addParticle(ParticleTypes.SQUID_INK, burstAt.x, burstAt.y, burstAt.z, v.x, v.y, v.z);
        }
        for (int i = 0; i < 8; i++) {
            level.addParticle(INK_SPECK,
                    burstAt.x + (rand.nextDouble() - 0.5) * 0.5,
                    burstAt.y + (rand.nextDouble() - 0.5) * 0.5,
                    burstAt.z + (rand.nextDouble() - 0.5) * 0.5, 0.0, 0.0, 0.0);
        }

        // The force keeps going: crater in whatever is behind
        Vec3 from = entity != null ? impact : impact.subtract(dir.scale(0.2));
        Vec3 to = impact.add(dir.scale(8.0));
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        BlockHitResult wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (wall.getType() == HitResult.Type.BLOCK) {
            crater(level, wall, dir, now);
        }
    }

    /** Cracks spread out from the centre block on the face that was hit, plus an ink splash on the wall. */
    private static void crater(ClientLevel level, BlockHitResult hit, Vec3 dir, long now) {
        BlockPos center = hit.getBlockPos();
        Direction face = hit.getDirection();
        Direction.Axis axis = face.getAxis();
        BlockPos u = axis == Direction.Axis.X ? new BlockPos(0, 1, 0) : new BlockPos(1, 0, 0);
        BlockPos w = axis == Direction.Axis.Z ? new BlockPos(0, 1, 0) : new BlockPos(0, 0, 1);

        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                int d2 = a * a + b * b;
                if (d2 > 5) continue;
                BlockPos pos = center.offset(u.getX() * a + w.getX() * b, u.getY() * a + w.getY() * b, u.getZ() * a + w.getZ() * b);
                if (level.getBlockState(pos).isAir()) continue;
                int stage = d2 == 0 ? 9 : d2 <= 2 ? 7 : 4;
                CRACKS.add(new Crack(nextCrackId--, pos, stage, now));
            }
        }

        Vec3 p = hit.getLocation();
        Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        RandomSource rand = level.random;
        for (int i = 0; i < 16; i++) {
            Vec3 spread = new Vec3(rand.nextDouble() - 0.5, rand.nextDouble() - 0.5, rand.nextDouble() - 0.5);
            spread = spread.subtract(n.scale(spread.dot(n))).normalize().scale(0.08 + rand.nextDouble() * 0.15);
            level.addParticle(ParticleTypes.SQUID_INK, p.x + n.x * 0.05, p.y + n.y * 0.05, p.z + n.z * 0.05,
                    spread.x + n.x * 0.02, spread.y + n.y * 0.02, spread.z + n.z * 0.02);
        }
    }

    // ===== Per tick =====

    public static void clientTick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            MARKS.clear();
            CRACKS.clear();
            lastLevel = level;
        }
        if (level == null) return;
        long now = level.getGameTime();
        tickCracks(level, now);
        if (MARKS.isEmpty()) return;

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

            // Ink slowly bleeding from the wound
            if (t < 0.5F && rand.nextInt(5) == 0) {
                level.addParticle(INK_SPECK,
                        entity.getX() + (rand.nextFloat() - 0.5F) * mark.rx,
                        entity.getY() + mark.oy + (rand.nextFloat() - 0.5F) * mark.ry,
                        entity.getZ() + (rand.nextFloat() - 0.5F) * mark.rx,
                        0.0, -0.02, 0.0);
            }
            // While dissolving: specks drifting off what's left, building up toward the end
            if (t >= 0.5F && t <= 1.0F) {
                int count = 1 + (int) ((t - 0.5F) * 6.0F);
                float w = entity.getBbWidth();
                float h = entity.getBbHeight();
                for (int i = 0; i < count; i++) {
                    level.addParticle(INK_SPECK,
                            entity.getX() + (rand.nextFloat() - 0.5F) * w,
                            entity.getY() + rand.nextFloat() * h,
                            entity.getZ() + (rand.nextFloat() - 0.5F) * w,
                            0.0, 0.04, 0.0);
                }
            }
        }
    }

    private static void tickCracks(ClientLevel level, long now) {
        Iterator<Crack> it = CRACKS.iterator();
        while (it.hasNext()) {
            Crack c = it.next();
            long age = now - c.start;
            int stage = age < CRACK_HOLD_TICKS ? c.stage : c.stage - (int) ((age - CRACK_HOLD_TICKS) / CRACK_FADE_STEP);
            if (stage < 0) {
                level.destroyBlockProgress(c.id, c.pos, -1);
                it.remove();
            } else if (stage != c.shown) {
                level.destroyBlockProgress(c.id, c.pos, stage);
                c.shown = stage;
            }
        }
    }

    // ===== Rendering =====

    /** Doomed mobs are re-drawn through the dissolve wrapper (erased band, ink, slow consume). */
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
                mark.ox, mark.oy, mark.oz, mark.oy, mark.rx, mark.ry, maxR, spread,
                -0.25F + dissolve * 1.5F + smoothstep(0.85F, 1.0F, t) * 1.5F, // last stretch also eats far-out parts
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

    /** The ink burst at the moment of impact. */
    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity entity = event.getEntity();
        Mark mark = MARKS.get(entity.getId());
        if (mark == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        float age = mark.age(mc.level.getGameTime(), event.getPartialTick());
        // Snaps in at full size, holds for a beat, then fades
        float alpha = 1.0F - smoothstep(12.0F, 26.0F, age);
        if (alpha <= 0.01F) return;
        float scale = (0.85F + 0.15F * smoothstep(0.0F, 1.5F, age)) * (1.0F + 0.08F * smoothstep(12.0F, 26.0F, age));
        float half = (mark.doom ? Math.max(0.6F, mark.rx * 2.0F) : 0.6F) * scale;

        BangTextures.ensureCreated();
        MultiBufferSource buffers = innerRender && realBuffers != null ? realBuffers : event.getMultiBufferSource();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        // Centred in the wound, a little past it along the shot, so what's left of the body sits in front
        float cx = mark.doom ? 0.0F : mark.ox;
        float cz = mark.doom ? 0.0F : mark.oz;
        ps.translate(cx + mark.dx * 0.15F, mark.oy + mark.dy * 0.15F, cz + mark.dz * 0.15F);
        ps.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        ps.mulPose(Axis.ZP.rotationDegrees(mark.spin));
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(BangTextures.INK));
        quad(vc, ps, half, alpha);
        ps.popPose();
    }

    /** Camera-facing square, drawn from both sides. */
    private static void quad(VertexConsumer vc, PoseStack ps, float half, float a) {
        Matrix4f m = ps.last().pose();
        Matrix3f n = ps.last().normal();
        vertex(vc, m, n, -half, -half, 0.0F, 1.0F, a);
        vertex(vc, m, n, half, -half, 1.0F, 1.0F, a);
        vertex(vc, m, n, half, half, 1.0F, 0.0F, a);
        vertex(vc, m, n, -half, half, 0.0F, 0.0F, a);
        vertex(vc, m, n, -half, half, 0.0F, 0.0F, a);
        vertex(vc, m, n, half, half, 1.0F, 0.0F, a);
        vertex(vc, m, n, half, -half, 1.0F, 1.0F, a);
        vertex(vc, m, n, -half, -half, 0.0F, 1.0F, a);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v, float a) {
        vc.vertex(m, x, y, 0.0F)
                .color(1.0F, 1.0F, 1.0F, a)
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
