package com.gigongibus.hungrycows.carry;

import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Дерево в руках (Fij, 24.12): гравець → сервер (Do: взяти, поставити, кинути); сервер → гравцям (State: хто що несе) */
public final class CarryPacket {
    private CarryPacket() {}

    public static final byte TAKE_BODY = 0, TAKE_BLOCK = 1, PLACE = 2, TOSS = 3;

    public record Do(byte what, int entity, BlockHitResult hit) {
        private static final BlockHitResult NONE = new BlockHitResult(Vec3.ZERO, Direction.UP, BlockPos.ZERO, false);

        public static Do of(byte what) { return new Do(what, -1, NONE); }
        public static Do body(int id) { return new Do(TAKE_BODY, id, NONE); }

        public static void encode(Do m, FriendlyByteBuf b) {
            b.writeByte(m.what);
            b.writeVarInt(m.entity);
            b.writeBlockHitResult(m.hit);
        }

        public static Do decode(FriendlyByteBuf b) {
            return new Do(b.readByte(), b.readVarInt(), b.readBlockHitResult());
        }

        public static void handle(Do m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (p == null) return;
                switch (m.what) {
                    case TAKE_BODY -> { if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) Carrying.take(p, e); }
                    case TAKE_BLOCK -> Carrying.take(p, m.hit.getBlockPos());
                    case PLACE -> { if (m.entity >= 0) Carrying.placeOnBody(p); else Carrying.place(p, m.hit); }
                    case TOSS -> Carrying.toss(p);
                    default -> { }
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    public record State(int player, ItemStack stack) {
        public static void encode(State m, FriendlyByteBuf b) {
            b.writeVarInt(m.player);
            b.writeItem(m.stack);
        }

        public static State decode(FriendlyByteBuf b) {
            return new State(b.readVarInt(), b.readItem());
        }

        public static void handle(State m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> Carrying.clientState(m.player, m.stack));
            ctx.get().setPacketHandled(true);
        }
    }
}
