package com.gigongibus.hungrycows.axe;

import com.gigongibus.hungrycows.ModNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/**
 * Скалка в пальці (Fij, 27.12): шорсткий держак загнав скалку (`HandAxe.splinter`) → −½ серця і перед очима палець — витягнути її
 * мишкою (`client/SplinterScreen`). Закрив, не витягнувши, — скалка лишилась: палець знову перед очима від наступного удару сокирою.
 * Зберігається з гравцем; після смерті її немає.
 */
public final class Splinter {
    private Splinter() {
    }

    private static final String TAG = "HcSplinter";

    public static boolean has(Player p) {
        return p.getPersistentData().getBoolean(TAG);
    }

    /** Загнав скалку (чи знову дістав палець зі старою) */
    public static void show(Player p) {
        p.getPersistentData().putBoolean(TAG, true);
        if (p instanceof ServerPlayer sp && !(p instanceof FakePlayer))
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sp), new Packet());
    }

    public static void pulled(Player p) {
        p.getPersistentData().remove(TAG);
    }

    /** Сервер → гравець: покажи палець; гравець → сервер: витягнув */
    public record Packet() {
        public static void encode(Packet m, FriendlyByteBuf b) { }
        public static Packet decode(FriendlyByteBuf b) { return new Packet(); }
        public static void handle(Packet m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p != null) pulled(p);
                else DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.gigongibus.hungrycows.client.SplinterScreen.soon());
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
