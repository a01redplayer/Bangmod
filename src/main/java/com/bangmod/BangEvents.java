package com.bangmod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/** Server side: finishes off mobs once their Bang timer runs out. */
@Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class BangEvents {

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide) return;

        CompoundTag tag = entity.getPersistentData();
        if (!tag.contains(BangAbility.DOOM_KEY)) return;
        if (!entity.isAlive()) return;

        ServerLevel level = (ServerLevel) entity.level();
        if (level.getGameTime() < tag.getLong(BangAbility.DOOM_KEY)) return;

        // Remove the marker first so this can only ever happen once (no duplicate drops)
        tag.remove(BangAbility.DOOM_KEY);
        UUID by = tag.hasUUID(BangAbility.DOOM_BY_KEY) ? tag.getUUID(BangAbility.DOOM_BY_KEY) : null;
        tag.remove(BangAbility.DOOM_BY_KEY);

        ServerPlayer player = by == null ? null : level.getServer().getPlayerList().getPlayer(by);
        DamageSource source = player != null
                ? player.damageSources().playerAttack(player)  // normal loot + XP, credited to the player
                : entity.damageSources().magic();               // player logged off: still dies, no XP

        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 1.0F, 0.5F);

        // A normal death: vanilla handles loot and XP exactly once
        entity.hurt(source, Float.MAX_VALUE);
        if (entity.isAlive()) {
            entity.kill();
        }
    }
}
