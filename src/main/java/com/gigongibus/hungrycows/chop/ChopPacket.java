package com.gigongibus.hungrycows.chop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Гравець → сервер: удар сокирою — де, який шматок, як лягла лінія і з якою силою (шкала); (hx, hy, hz) — точка прицілу від кутка блока: сервер погляд
 *  гравця знає з запізненням, тож куди саме влучити, каже гра гравця */
public record ChopPacket(BlockPos pos, int index, int axis, int at, float power, float hx, float hy, float hz) {
    public static void encode(ChopPacket m, FriendlyByteBuf buf) {
        buf.writeBlockPos(m.pos);
        buf.writeVarInt(m.index);
        buf.writeVarInt(m.axis);
        buf.writeVarInt(m.at);
        buf.writeFloat(m.power);
        buf.writeFloat(m.hx);
        buf.writeFloat(m.hy);
        buf.writeFloat(m.hz);
    }

    public static ChopPacket decode(FriendlyByteBuf buf) {
        return new ChopPacket(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static void handle(ChopPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (p == null || m.axis < 0 || m.axis > 2) return;
            Chopping.chop((ServerLevel) p.level(), p, m.pos, m.index, Direction.Axis.values()[m.axis], m.at, m.power, aimed(m));
        });
        ctx.get().setPacketHandled(true);
    }

    /** null — нісенітниця (далі як завжди: за поглядом, який знає сервер) */
    private static net.minecraft.world.phys.Vec3 aimed(ChopPacket m) {
        for (float f : new float[]{ m.hx, m.hy, m.hz }) if (!(f >= -1.5F && f <= 2.5F)) return null;
        return new net.minecraft.world.phys.Vec3(m.pos.getX() + m.hx, m.pos.getY() + m.hy, m.pos.getZ() + m.hz);
    }
}
