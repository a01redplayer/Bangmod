package com.bangmod.client;

import com.bangmod.BangAbility;
import com.bangmod.network.BangPacket;
import com.bangmod.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Hold-and-release logic for Bang, plus the animation timers the hand renderer reads.
 *
 * NONE -> (B pressed) -> CHARGING -> (B released, pose finished) -> FIRING -> LOWERING -> NONE
 */
public final class BangClientState {

    public enum Phase { NONE, CHARGING, FIRING, LOWERING }

    /** Ticks for the hand to rise into the finger gun (20 ticks = 1 second). */
    public static final int RAISE_TICKS = 6;
    /** Ticks the firing flick lasts. */
    public static final int FIRE_TICKS = 8;
    /** Ticks for the hand to lower back down. */
    public static final int LOWER_TICKS = 6;

    private static final DustParticleOptions HAND_DUST = new DustParticleOptions(new Vector3f(0.45F, 0.0F, 0.04F), 0.35F);

    private static Phase phase = Phase.NONE;
    private static float raise, raisePrev;   // 0 = hand down, 1 = finger gun fully up
    private static int fireTicks;
    private static int chargeTicks;
    private static boolean firePending;      // released before the pose finished: fire as soon as it does
    private static boolean wasDown;
    private static long lastFireTime = Long.MIN_VALUE / 2;
    private static float flash, flashPrev;   // short screen pulse when firing

    private BangClientState() {}

    public static void tick(Minecraft mc) {
        raisePrev = raise;
        flashPrev = flash;
        flash *= 0.6F;

        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            reset();
            return;
        }

        boolean down = ClientEvents.BANG_KEY.isDown() && mc.screen == null && player.isAlive() && !player.isSpectator();
        // Throw away queued presses: firing is decided by press/release only, so it can never double-fire
        while (ClientEvents.BANG_KEY.consumeClick()) { }

        long now = mc.level.getGameTime();

        switch (phase) {
            case NONE -> {
                // Must be a fresh press (holding B through the cooldown won't auto-fire)
                if (down && !wasDown && now - lastFireTime >= BangAbility.COOLDOWN_TICKS) {
                    phase = Phase.CHARGING;
                    chargeTicks = 0;
                    firePending = false;
                }
            }
            case CHARGING -> {
                chargeTicks++;
                raise = Math.min(1.0F, raise + 1.0F / RAISE_TICKS);
                if (mc.screen != null || !player.isAlive()) {
                    phase = Phase.LOWERING; // opened a menu or died: cancel, don't fire
                } else {
                    if (!down) firePending = true;
                    if (firePending && raise >= 1.0F) {
                        fire(now);
                    } else if (raise >= 1.0F && chargeTicks % 5 == 0 && mc.options.getCameraType().isFirstPerson()) {
                        spawnHandParticle(mc, player);
                    }
                }
            }
            case FIRING -> {
                fireTicks++;
                if (fireTicks >= FIRE_TICKS) phase = Phase.LOWERING;
            }
            case LOWERING -> {
                raise = Math.max(0.0F, raise - 1.0F / LOWER_TICKS);
                if (raise <= 0.0F) {
                    phase = Phase.NONE;
                    // Let whatever you were holding slide back up smoothly
                    mc.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
                }
            }
        }
        wasDown = down;
    }

    private static void fire(long now) {
        ModNetwork.CHANNEL.sendToServer(new BangPacket());
        phase = Phase.FIRING;
        fireTicks = 0;
        lastFireTime = now;
        flash = 1.0F;
    }

    private static void reset() {
        phase = Phase.NONE;
        raise = raisePrev = 0.0F;
        flash = flashPrev = 0.0F;
        firePending = false;
        wasDown = false;
    }

    private static void spawnHandParticle(Minecraft mc, LocalPlayer player) {
        Vec3 eye = player.getEyePosition(1.0F);
        Vec3 look = player.getViewVector(1.0F);
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) return;
        right = right.normalize();
        float side = player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        Vec3 p = eye.add(look.scale(0.85)).add(right.scale(0.22 * side)).add(0, -0.18, 0);
        mc.level.addParticle(HAND_DUST, p.x, p.y, p.z, 0.0, 0.01, 0.0);
    }

    // ===== Values read by the renderers =====

    public static boolean isAnimating() {
        return phase != Phase.NONE;
    }

    public static Phase phase() {
        return phase;
    }

    /** Smoothed 0..1 for how far the finger gun is raised. */
    public static float raise(float partialTick) {
        float x = Mth.clamp(Mth.lerp(partialTick, raisePrev, raise), 0.0F, 1.0F);
        return 1.0F - (1.0F - x) * (1.0F - x) * (1.0F - x); // ease-out
    }

    /** 0..1 strength of the firing flick (quick kick, slower settle). */
    public static float recoil(float partialTick) {
        if (phase != Phase.FIRING) return 0.0F;
        float p = Mth.clamp((fireTicks + partialTick) / FIRE_TICKS, 0.0F, 1.0F);
        float k = p < 0.15F ? p / 0.15F : 1.0F - (p - 0.15F) / 0.85F;
        return k * k * (3.0F - 2.0F * k);
    }

    /** 0..1 how "held" the pose is (for idle breathing while preparing). */
    public static float holding(float partialTick) {
        return phase == Phase.CHARGING ? raise(partialTick) : 0.0F;
    }

    public static float flash(float partialTick) {
        return Mth.lerp(partialTick, flashPrev, flash);
    }
}
