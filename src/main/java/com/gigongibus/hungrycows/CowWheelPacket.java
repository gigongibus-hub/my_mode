package com.gigongibus.hungrycows;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Колесо дій (Fij, 09.12): сервер → гравець «відкрий колесо», гравець → сервер «вибрав» */
public final class CowWheelPacket {
    private CowWheelPacket() {}

    /** Сервер → гравець: відкрити колесо для корови й частини тіла */
    public record Open(int cowId, CowWheel.Part part, boolean milkable) {
        public static void encode(Open m, FriendlyByteBuf b) { b.writeVarInt(m.cowId); b.writeEnum(m.part); b.writeBoolean(m.milkable); }
        public static Open decode(FriendlyByteBuf b) { return new Open(b.readVarInt(), b.readEnum(CowWheel.Part.class), b.readBoolean()); }
        public static void handle(Open m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> com.gigongibus.hungrycows.client.CowWheelScreen.open(m.cowId, m.part, m.milkable)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** Гравець → сервер: вибрав у колі mode: місце / огляд (ordinal), клітинку інвентаря (slot) і відсоток (pct) */
    public record Choose(int cowId, CowWheel.Mode mode, int ordinal, int slot, int pct) {
        public static void encode(Choose m, FriendlyByteBuf b) {
            b.writeVarInt(m.cowId); b.writeEnum(m.mode); b.writeVarInt(m.ordinal); b.writeVarInt(m.slot); b.writeVarInt(m.pct);
        }
        public static Choose decode(FriendlyByteBuf b) {
            return new Choose(b.readVarInt(), b.readEnum(CowWheel.Mode.class), b.readVarInt(), b.readVarInt(), b.readVarInt());
        }
        public static void handle(Choose m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                if (ctx.get().getSender() != null) CowWheel.choose(ctx.get().getSender(), m.cowId, m.mode, m.ordinal, m.slot, m.pct);
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
