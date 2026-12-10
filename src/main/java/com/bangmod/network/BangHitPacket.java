package com.bangmod.network;

import com.bangmod.client.BangEffectsRenderer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Sent from the server to nearby players when Bang hits something, so they can draw the effect. */
public class BangHitPacket {
    private final int entityId;
    private final float offsetX, offsetY, offsetZ;
    private final int durationTicks;
    private final boolean doom;

    public BangHitPacket(int entityId, float offsetX, float offsetY, float offsetZ, int durationTicks, boolean doom) {
        this.entityId = entityId;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.offsetZ = offsetZ;
        this.durationTicks = durationTicks;
        this.doom = doom;
    }

    public BangHitPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeFloat(offsetX);
        buf.writeFloat(offsetY);
        buf.writeFloat(offsetZ);
        buf.writeVarInt(durationTicks);
        buf.writeBoolean(doom);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                BangEffectsRenderer.addMark(entityId, offsetX, offsetY, offsetZ, durationTicks, doom));
        ctx.get().setPacketHandled(true);
    }
}
