package com.gigongibus.hungrycows;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

// Мережа мода: повідомлення між сервером і грою гравця
public final class ModNetwork {
    private static final String VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(HungryCowsMod.MODID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);

    private ModNetwork() {
    }

    static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, OpenCowBookPacket.class,
                OpenCowBookPacket::encode, OpenCowBookPacket::decode, OpenCowBookPacket::handle);
        // ремесло (Fij): вікно різьблення
        // розрубка дерева (Fij): удар сокирою
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.chop.ChopPacket.class, com.gigongibus.hungrycows.chop.ChopPacket::encode,
                com.gigongibus.hungrycows.chop.ChopPacket::decode, com.gigongibus.hungrycows.chop.ChopPacket::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.phys.ChopBodyPacket.class, com.gigongibus.hungrycows.phys.ChopBodyPacket::encode,
                com.gigongibus.hungrycows.phys.ChopBodyPacket::decode, com.gigongibus.hungrycows.phys.ChopBodyPacket::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.phys.RopeUntiePacket.class, com.gigongibus.hungrycows.phys.RopeUntiePacket::encode,
                com.gigongibus.hungrycows.phys.RopeUntiePacket::decode, com.gigongibus.hungrycows.phys.RopeUntiePacket::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.fell.AxeStuck.Packet.class, com.gigongibus.hungrycows.fell.AxeStuck.Packet::encode,
                com.gigongibus.hungrycows.fell.AxeStuck.Packet::decode, com.gigongibus.hungrycows.fell.AxeStuck.Packet::handle);   // сокира застрягла (Fij, 25.12)
        // повернути шматок руками (Fij, 24.12)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.phys.TurnPacket.class, com.gigongibus.hungrycows.phys.TurnPacket::encode,
                com.gigongibus.hungrycows.phys.TurnPacket::decode, com.gigongibus.hungrycows.phys.TurnPacket::handle);
        // дерево в руках (Fij, 24.12)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.carry.CarryPacket.Do.class, com.gigongibus.hungrycows.carry.CarryPacket.Do::encode,
                com.gigongibus.hungrycows.carry.CarryPacket.Do::decode, com.gigongibus.hungrycows.carry.CarryPacket.Do::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.carry.CarryPacket.State.class, com.gigongibus.hungrycows.carry.CarryPacket.State::encode,
                com.gigongibus.hungrycows.carry.CarryPacket.State::decode, com.gigongibus.hungrycows.carry.CarryPacket.State::handle);
        // колесо дій (Fij, 09.12)
        CHANNEL.registerMessage(id++, CowWheelPacket.Open.class, CowWheelPacket.Open::encode, CowWheelPacket.Open::decode, CowWheelPacket.Open::handle);
        CHANNEL.registerMessage(id++, CowWheelPacket.Choose.class, CowWheelPacket.Choose::encode, CowWheelPacket.Choose::decode, CowWheelPacket.Choose::handle);
        // анімації гравця (Fij, 21.12): доїння й рубання
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Play.class, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Play::encode,
                com.gigongibus.hungrycows.anim.PlayerAnimPacket.Play::decode, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Play::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Request.class, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Request::encode,
                com.gigongibus.hungrycows.anim.PlayerAnimPacket.Request::decode, com.gigongibus.hungrycows.anim.PlayerAnimPacket.Request::handle);
        // вага деревини числами (Fij, 28.12; тестове)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.weight.WoodInfo.Packet.class, com.gigongibus.hungrycows.weight.WoodInfo.Packet::encode,
                com.gigongibus.hungrycows.weight.WoodInfo.Packet::decode, com.gigongibus.hungrycows.weight.WoodInfo.Packet::handle);
        // шліфування держака (Fij, 26.12)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.axe.HandAxe.Packet.class, com.gigongibus.hungrycows.axe.HandAxe.Packet::encode,
                com.gigongibus.hungrycows.axe.HandAxe.Packet::decode, com.gigongibus.hungrycows.axe.HandAxe.Packet::handle);
        // зубило (Fij, 1.01)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.chop.Chiseling.Hit.class, com.gigongibus.hungrycows.chop.Chiseling.Hit::encode,
                com.gigongibus.hungrycows.chop.Chiseling.Hit::decode, com.gigongibus.hungrycows.chop.Chiseling.Hit::handle);
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.chop.Chiseling.BodyPiece.class, com.gigongibus.hungrycows.chop.Chiseling.BodyPiece::encode,
                com.gigongibus.hungrycows.chop.Chiseling.BodyPiece::decode, com.gigongibus.hungrycows.chop.Chiseling.BodyPiece::handle);
        // скалка в пальці (Fij, 27.12)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.axe.Splinter.Packet.class, com.gigongibus.hungrycows.axe.Splinter.Packet::encode,
                com.gigongibus.hungrycows.axe.Splinter.Packet::decode, com.gigongibus.hungrycows.axe.Splinter.Packet::handle);
        // котрі блоки — одне дерево, для рамки зубила (Fij, 1.01)
        CHANNEL.registerMessage(id++, com.gigongibus.hungrycows.chop.Hollow.Shown.class, com.gigongibus.hungrycows.chop.Hollow.Shown::encode,
                com.gigongibus.hungrycows.chop.Hollow.Shown::decode, com.gigongibus.hungrycows.chop.Hollow.Shown::handle);
    }
}
