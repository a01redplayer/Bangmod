package com.bangmod.network;

import com.bangmod.BangAbility;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Sent from your game to the server when you press the bang key. */
public class BangPacket {
    public BangPacket() {}

    public BangPacket(FriendlyByteBuf buf) {}

    public void encode(FriendlyByteBuf buf) {}

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            BangAbility.use(player);
        }
        ctx.get().setPacketHandled(true);
    }
}
