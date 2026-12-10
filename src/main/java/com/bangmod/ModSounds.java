package com.bangmod;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Custom sounds. The audio file lives at assets/bangmod/sounds/bang.ogg (listed in assets/bangmod/sounds.json). */
public class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, BangMod.MODID);

    public static final RegistryObject<SoundEvent> BANG = SOUNDS.register("bang",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(BangMod.MODID, "bang")));
}
