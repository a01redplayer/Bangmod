package com.bangmod;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The "bang" ability. Runs on the server when the player presses the bang key.
 *
 * Easy settings to tweak are right below.
 */
public class BangAbility {

    // ===== SETTINGS =====
    /** How far away (in blocks) you can bang something. */
    public static final double RANGE = 64.0;
    /** How much damage it does. 100 kills almost anything except bosses. */
    public static final float DAMAGE = 100.0F;
    /** Cooldown between uses, in ticks (20 ticks = 1 second). */
    public static final int COOLDOWN_TICKS = 40;
    /** How hard the target gets slammed downward (0 = not at all). */
    public static final double SLAM_FORCE = 1.0;
    // ====================

    private static final String COOLDOWN_KEY = "bangmod_last_use";

    public static void use(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();

        // Cooldown check
        CompoundTag data = player.getPersistentData();
        long now = level.getGameTime();
        long lastUse = data.getLong(COOLDOWN_KEY);
        if (now - lastUse < COOLDOWN_TICKS && now >= lastUse) {
            return;
        }
        data.putLong(COOLDOWN_KEY, now);

        // Point the "finger gun"
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(Component.literal("Bang."), true);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 1.0F, 0.6F);

        // Figure out what you're looking at
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(RANGE));

        // Stop at walls so you can't bang through them
        BlockHitResult blockHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (blockHit.getType() != HitResult.Type.MISS) {
            end = blockHit.getLocation();
        }

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(RANGE)).inflate(1.0);
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                level, player, eye, end, searchBox,
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable());

        if (entityHit == null) {
            return; // missed
        }

        Entity target = entityHit.getEntity();
        double x = target.getX();
        double y = target.getY() + target.getBbHeight() / 2.0;
        double z = target.getZ();

        // Crush it
        target.hurt(player.damageSources().playerAttack(player), DAMAGE);
        if (SLAM_FORCE > 0) {
            target.setDeltaMovement(target.getDeltaMovement().add(0, -SLAM_FORCE, 0));
            target.hurtMarked = true;
        }

        // Effects at the target
        level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CRIT, x, y, z, 30, 0.4, 0.6, 0.4, 0.3);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, x, y, z, 10, 0.3, 0.5, 0.3, 0.1);
        level.playSound(null, x, y, z,
                SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.0F, 1.2F);
    }
}
