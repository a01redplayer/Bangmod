package com.bangmod;

import com.bangmod.network.BangHitPacket;
import com.bangmod.network.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.function.Predicate;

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
    /** Bang sound volume for the person using it. */
    public static final float SHOOTER_VOLUME = 0.9F;
    /** Bang sound volume for everyone else. Above 1 makes it carry further (1.5 = about 24 blocks). */
    public static final float OTHERS_VOLUME = 1.5F;
    // ====================

    private static final String COOLDOWN_KEY = "bangmod_last_use";
    /** Game time when a hit mob will die. Stored on the mob so it survives saving and reloading. */
    public static final String DOOM_KEY = "bangmod_doom_at";
    /** Who banged the mob, so the kill (loot and XP) is credited to them. */
    public static final String DOOM_BY_KEY = "bangmod_doom_by";

    /** Result of aiming: what was hit and exactly where. Used by the server and, for instant visuals, the shooter's client. */
    public record Shot(@Nullable Entity target, @Nullable Vec3 impact, Vec3 direction) {}

    /** Works out what the player's finger is pointing at. Same logic on both sides. */
    public static Shot trace(Player player, Level level, Predicate<Entity> allowed) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(RANGE));

        // Stop at walls so you can't bang through them
        BlockHitResult blockHit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        boolean hitBlock = blockHit.getType() != HitResult.Type.MISS;
        if (hitBlock) {
            end = blockHit.getLocation();
        }

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(RANGE)).inflate(1.0);
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                level, player, eye, end, searchBox,
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e.isPickable() && allowed.test(e));

        if (entityHit == null) {
            return new Shot(null, hitBlock ? blockHit.getLocation() : null, look);
        }

        // Where exactly the invisible force landed, kept on the surface of the target's hitbox
        Entity target = entityHit.getEntity();
        AABB box = target.getBoundingBox();
        Optional<Vec3> clip = box.inflate(0.3).clip(eye, end);
        Vec3 raw = clip.orElse(box.getCenter());
        Vec3 impact = new Vec3(
                Mth.clamp(raw.x, box.minX, box.maxX),
                Mth.clamp(raw.y, box.minY, box.maxY),
                Mth.clamp(raw.z, box.minZ, box.maxZ));
        return new Shot(target, impact, look);
    }

    /** Whether a hit on this entity starts the delayed consume (vs. the instant crush). */
    public static boolean dooms(Entity target) {
        return target instanceof Mob && DOOM_TICKS > 0;
    }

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

        // Release. The shooter's own game already played the sound in sync with the flick,
        // so the server plays it for everyone else (passing `player` excludes them).
        player.swing(InteractionHand.MAIN_HAND, true);
        player.displayClientMessage(Component.literal("BANG."), true);
        level.playSound(player, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.BANG.get(), SoundSource.PLAYERS, OTHERS_VOLUME, 1.0F);

        Shot shot = trace(player, level, e -> !e.getPersistentData().contains(DOOM_KEY));
        if (shot.impact() == null) {
            return; // hit nothing at all
        }
        Vec3 impact = shot.impact();
        Vec3 dir = shot.direction();

        if (shot.target() == null) {
            // Hit a wall: everyone near it sees the crater
            BlockPos pos = BlockPos.containing(impact);
            ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> level.getChunkAt(pos)),
                    new BangHitPacket(-1, impact, dir, 0, false));
            return;
        }

        Entity target = shot.target();
        boolean doom = dooms(target);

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

        // Everyone who can see the target draws the impact (ink burst, missing chunk, crater behind it)
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> target),
                new BangHitPacket(target.getId(), impact, dir, doom ? DOOM_TICKS : 20, doom));
    }
}
