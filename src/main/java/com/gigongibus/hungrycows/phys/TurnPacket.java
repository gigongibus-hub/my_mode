package com.gigongibus.hungrycows.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Гравець → сервер (Fij, 24.12): взяти тіло (entity) чи блок (pos), натиснуті клавіші повороту, випустити — `Turning` */
public record TurnPacket(byte what, int entity, BlockPos pos, byte keys) {
    public static final byte BODY = 0, BLOCK = 1, KEYS = 2, STOP = 3, HIT = 4, SWEEP = 5, FIRE = 6, DIG = 7, POUR = 8;

    public static void encode(TurnPacket m, FriendlyByteBuf buf) {
        buf.writeByte(m.what);
        buf.writeVarInt(m.entity);
        buf.writeBlockPos(m.pos);
        buf.writeByte(m.keys);
    }

    public static TurnPacket decode(FriendlyByteBuf buf) {
        return new TurnPacket(buf.readByte(), buf.readVarInt(), buf.readBlockPos(), buf.readByte());
    }

    public static void handle(TurnPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (p == null) return;
            switch (m.what) {
                case BODY -> { if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) Turning.hold(p, e); }
                case BLOCK -> Turning.hold(p, m.pos);
                case HIT -> { if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) Trunk.hit(p, e); }
                case SWEEP -> SnowOnWood.sweep(p, m.pos);
                case DIG -> com.gigongibus.hungrycows.chop.Garden.dig(p, m.pos, m.entity, m.keys);
                case FIRE -> { if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) Burning.use(p, e, m.pos.getX()); }
                case POUR -> { if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) com.gigongibus.hungrycows.chop.Vessel.body(p, e, m.pos.getX(), m.pos.getY() < 0 ? -1 : com.gigongibus.hungrycows.chop.Ponds.unpack(m.pos),
                        (m.keys & 1) == 0 ? net.minecraft.world.InteractionHand.MAIN_HAND : net.minecraft.world.InteractionHand.OFF_HAND); }
                case KEYS -> Turning.keys(p, m.keys);
                default -> Turning.release(p);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
