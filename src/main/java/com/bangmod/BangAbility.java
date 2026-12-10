package com.bangmod;

import com.bangmod.network.BangHitPacket;
import com.bangmod.network.ModNetwork;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.Optional;

/**
 * The "bang" ability. Runs on the server when the player releases the bang key.
 *
 * Easy settings to tweak are right below.
 */
public class BangAbility {

    // ===== SETTINGS =====
    /** How far away (in blocks) you can bang something. */
    public static final double RANGE = 64.0;
    /** Damage for targets that are not mobs (other players, armor stands). 100 kills almost anything. */
    public static final float DAMAGE = 100.0F;
    /** Cooldown between uses, in ticks (20 ticks = 1 second). */
    public static final int COOLDOWN_TICKS = 40;
    /** How hard non-mob targets get slammed downward (0 = not at all). */
    public static final double SLAM_FORCE = 1.0;
    /**
     * How long a mob takes to be consumed after being hit, in ticks (200 = 10 seconds).
     * Set to 0 to go back to the old behavior (instant kill).
     */
    public static final int DOOM_TICKS = 200;
    // ====================

    private static final String COOLDOWN_KEY = "bangmod_last_use";
    /** Game time when a hit mob will die. Stored on the mob so it survives saving and reloading. */
    public static final String DOOM_KEY = "bangmod_doom_at";
    /** Who banged the mob, so the kill (loot and XP) is credited to them. */
    public static final String DOOM_BY_KEY = "bangmod_doom_by";

    private static final DustParticleOptions DARK_RED = new DustParticleOptions(new Vector3f(0.55F, 0.02F, 0.05F), 0.7F);
    private static final DustParticleOptions NEAR_BLACK = new DustParticleOptions(new Vector3f(0.06F, 0.0F, 0.02F), 1.0F);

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

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);

        // Release: a quiet "Bang." and a tiny burst at the fingertip, nothing more
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(Component.literal("Bang."), true);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 1.0F, 0.6F);
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 fingertip = eye.add(look.scale(0.9)).add(right.scale(0.25)).add(0, -0.2, 0);
        level.sendParticles(DARK_RED, fingertip.x, fingertip.y, fingertip.z, 5, 0.04, 0.04, 0.04, 0.0);

        // Figure out what you're looking at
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
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable()
                        && !e.getPersistentData().contains(DOOM_KEY));

        if (entityHit == null) {
            return; // missed
        }

        Entity target = entityHit.getEntity();

        // Where exactly the invisible force landed, kept on the surface of the target's hitbox
        AABB box = target.getBoundingBox();
        Optional<Vec3> clip = box.inflate(0.3).clip(eye, end);
        Vec3 raw = clip.orElse(box.getCenter());
        Vec3 impact = new Vec3(
                Mth.clamp(raw.x, box.minX, box.maxX),
                Mth.clamp(raw.y, box.minY, box.maxY),
                Mth.clamp(raw.z, box.minZ, box.maxZ));
        Vec3 offset = impact.subtract(target.position());

        boolean doom = target instanceof Mob && DOOM_TICKS > 0;

        if (doom) {
            // The mob is condemned: it freezes and is consumed over DOOM_TICKS (see BangEvents)
            Mob mob = (Mob) target;
            CompoundTag tag = mob.getPersistentData();
            tag.putLong(DOOM_KEY, now + DOOM_TICKS);
            tag.putUUID(DOOM_BY_KEY, player.getUUID());
            mob.setTarget(null);
            mob.getNavigation().stop();
            mob.setDeltaMovement(Vec3.ZERO);
            mob.setNoAi(true);
        } else {
            // Other players, armor stands, etc.: the original instant crush
            target.hurt(player.damageSources().playerAttack(player), DAMAGE);
            if (SLAM_FORCE > 0) {
                target.setDeltaMovement(target.getDeltaMovement().add(0, -SLAM_FORCE, 0));
                target.hurtMarked = true;
            }
        }

        // Tell nearby players to draw the void/dissolve effect on this target
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> target),
                new BangHitPacket(target.getId(), (float) offset.x, (float) offset.y, (float) offset.z,
                        doom ? DOOM_TICKS : 20, doom));

        // Impact: dark and quiet, not a fireworks show
        level.sendParticles(NEAR_BLACK, impact.x, impact.y, impact.z, 8, 0.15, 0.15, 0.15, 0.0);
        level.sendParticles(DARK_RED, impact.x, impact.y, impact.z, 10, 0.25, 0.25, 0.25, 0.0);
        level.sendParticles(ParticleTypes.SQUID_INK, impact.x, impact.y, impact.z, 4, 0.1, 0.1, 0.1, 0.02);
        level.playSound(null, impact.x, impact.y, impact.z,
                SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.7F, 0.5F);
        level.playSound(null, impact.x, impact.y, impact.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 0.5F);
    }
}
