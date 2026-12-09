package com.bangmod.client;

import com.bangmod.BangMod;
import com.bangmod.network.BangPacket;
import com.bangmod.network.ModNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

public class ClientEvents {

    /** The bang key. Defaults to B; can be changed in Options > Controls > Key Binds. */
    public static final KeyMapping BANG_KEY = new KeyMapping(
            "key.bangmod.bang",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_B,
            "key.categories.bangmod");

    @Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ModBusEvents {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(BANG_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = BangMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static class ForgeBusEvents {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            if (Minecraft.getInstance().player == null) return;
            while (BANG_KEY.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new BangPacket());
            }
        }
    }
}
