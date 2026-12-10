package com.bangmod.network;

import com.bangmod.BangMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class ModNetwork {
    private static final String PROTOCOL = "2";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(BangMod.MODID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    public static void register() {
        CHANNEL.messageBuilder(BangPacket.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(BangPacket::encode)
                .decoder(BangPacket::new)
                .consumerMainThread(BangPacket::handle)
                .add();
        CHANNEL.messageBuilder(BangHitPacket.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BangHitPacket::encode)
                .decoder(BangHitPacket::new)
                .consumerMainThread(BangHitPacket::handle)
                .add();
    }
}
