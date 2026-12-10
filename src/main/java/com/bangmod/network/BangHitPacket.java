package com.bangmod.network;

import com.bangmod.client.BangEffectsRenderer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Sent from the server to nearby players when Bang hits something, so they can draw the effect. */
public class BangHitPacket {
    private final int entityId;            // -1 when only a wall was hit
    private final double x, y, z;          // impact point
    private final float dirX, dirY, dirZ;  // direction of the shot
    private final int durationTicks;
    private final boolean doom;

    public BangHitPacket(int entityId, Vec3 impact, Vec3 dir, int durationTicks, boolean doom) {
        this(entityId, impact.x, impact.y, impact.z, (float) dir.x, (float) dir.y, (float) dir.z, durationTicks, doom);
    }

    private BangHitPacket(int entityId, double x, double y, double z, float dirX, float dirY, float dirZ,
                          int durationTicks, boolean doom) {
        this.entityId = entityId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.dirX = dirX;
        this.dirY = dirY;
        this.dirZ = dirZ;
        this.durationTicks = durationTicks;
        this.doom = doom;
    }

    public BangHitPacket(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(dirX);
        buf.writeFloat(dirY);
        buf.writeFloat(dirZ);
        buf.writeVarInt(durationTicks);
        buf.writeBoolean(doom);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                BangEffectsRenderer.onServerHit(entityId, new Vec3(x, y, z), new Vec3(dirX, dirY, dirZ), durationTicks, doom));
        ctx.get().setPacketHandled(true);
    }
}
