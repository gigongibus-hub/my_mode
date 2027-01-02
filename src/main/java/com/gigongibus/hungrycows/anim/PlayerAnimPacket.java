package com.gigongibus.hungrycows.anim;

import com.gigongibus.hungrycows.CowMilking;
import com.gigongibus.hungrycows.ModNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/** Анімація гравця: сервер → усі, хто бачить гравця (Play); гравець → сервер (Request: рубання, «досить доїти») */
public final class PlayerAnimPacket {
    private PlayerAnimPacket() {}

    /** Сервер → гра гравця: гравець playerId тепер робить kind (для доїння — корова, місце біля вимені й куди дивиться) */
    public record Play(int playerId, PlayerAnim kind, int cowId, double x, double y, double z, float yaw) {
        public static Play of(int playerId, PlayerAnim kind) { return new Play(playerId, kind, -1, 0, 0, 0, 0); }

        public static void encode(Play m, FriendlyByteBuf b) {
            b.writeVarInt(m.playerId); b.writeEnum(m.kind); b.writeVarInt(m.cowId);
            b.writeDouble(m.x); b.writeDouble(m.y); b.writeDouble(m.z); b.writeFloat(m.yaw);
        }
        public static Play decode(FriendlyByteBuf b) {
            return new Play(b.readVarInt(), b.readEnum(PlayerAnim.class), b.readVarInt(), b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat());
        }
        public static void handle(Play m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.gigongibus.hungrycows.client.PlayerAnims.play(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** Гравець → сервер: я почав замах / вдарив / перестав (рубання) або «досить доїти» */
    public record Request(PlayerAnim kind) {
        public static void encode(Request m, FriendlyByteBuf b) { b.writeEnum(m.kind); }
        public static Request decode(FriendlyByteBuf b) { return new Request(b.readEnum(PlayerAnim.class)); }
        public static void handle(Request m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p == null) return;
                if (m.kind == PlayerAnim.MILK_CANCEL) { CowMilking.cancel(p); return; }
                if (CowMilking.busy(p)) return;                        // доїть — рубання не показуємо
                if (m.kind.chop() || m.kind == PlayerAnim.NONE) sendOthers(p, Play.of(p.getId(), m.kind));
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** Усім, хто бачить гравця, і йому самому */
    public static void sendAll(ServerPlayer p, Play m) {
        if (p instanceof net.minecraftforge.common.util.FakePlayer || p.connection == null) return;   // тести
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), m);
    }

    /** Лише іншим (свій замах гравець уже показує сам) */
    public static void sendOthers(ServerPlayer p, Play m) {
        if (p instanceof net.minecraftforge.common.util.FakePlayer || p.connection == null) return;
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> p), m);
    }
}
