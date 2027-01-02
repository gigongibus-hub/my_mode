package com.gigongibus.hungrycows.phys;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Гравець → сервер: присів + ПКМ порожньою рукою по колоді на мотузці — відв'язати (Fij, 21.11) */
public record RopeUntiePacket(int entity) {
    public static void encode(RopeUntiePacket m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.entity);
    }

    public static RopeUntiePacket decode(FriendlyByteBuf buf) {
        return new RopeUntiePacket(buf.readVarInt());
    }

    public static void handle(RopeUntiePacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (p == null || !p.isShiftKeyDown() || !p.getMainHandItem().isEmpty()) return;
            if (!(p.level().getEntity(m.entity) instanceof WoodBodyEntity e)
                    || e.body.comWorld(new org.joml.Vector3d()).distance(p.getX(), p.getY(), p.getZ()) > Rope.REACH + e.body.radius) return;
            if (e.ropeHorse != null) Rope.untie(e, p);
            else {                                                             // нитка — та, чий вузол ближче до місця, куди дивишся
                var eye = p.getEyePosition();
                var look = p.getLookAngle();
                int[] h = BodyChop.pick(e.body, eye, look, Rope.REACH + 1);
                double d = h == null ? 0 : h[2] / 1000.0;
                org.joml.Vector3d at = h == null ? e.body.comWorld(new org.joml.Vector3d())
                        : new org.joml.Vector3d(eye.x + look.x * d, eye.y + look.y * d, eye.z + look.z * d);
                if (!Tether.untieAny((net.minecraft.server.level.ServerLevel) p.level(), e, at, p)) return;
            }
            p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        });
        ctx.get().setPacketHandled(true);
    }
}
