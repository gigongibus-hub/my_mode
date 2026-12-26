package com.gigongibus.hungrycows.pumice;

import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import com.gigongibus.hungrycows.axe.HandAxe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

/** Шматок пемзи: у правій руці, а в лівій — держак; ПКМ по будь-якому блоку — шліфувати (Fij, 26.12) */
public class PumicePieceItem extends Item {
    public PumicePieceItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player p = ctx.getPlayer();
        if (p == null || ctx.getHand() != InteractionHand.MAIN_HAND || !HandAxe.canSand(p)) return InteractionResult.PASS;
        if (ctx.getLevel().isClientSide)
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.gigongibus.hungrycows.client.SandingScreen::open);
        else {
            HandAxe.start(p);
            if (p instanceof ServerPlayer sp) PlayerAnimPacket.sendOthers(sp, PlayerAnimPacket.Play.of(p.getId(), PlayerAnim.SAND));
        }
        return InteractionResult.CONSUME;
    }
}
