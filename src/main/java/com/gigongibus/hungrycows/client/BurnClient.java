package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.Burning;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Trunk;
import com.gigongibus.hungrycows.phys.TurnPacket;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** ПКМ кресалом, вогняним зарядом чи відром води по фізичному дереву (Fij, 1.01): гра сама бачить лише блоки за ним. Рахує сервер (`Burning.use`) */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class BurnClient {
    private BurnClient() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!e.isUseItem() || e.isCanceled() || mc.player == null || mc.level == null || mc.player.isSpectator()) return;
        InteractionHand h = Burning.hand(mc.player);
        if (h == null || h == InteractionHand.OFF_HAND && !mc.player.getMainHandItem().isEmpty()) return;
        boolean water = mc.player.getItemInHand(h).is(Items.WATER_BUCKET);
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = Burning.REACH;
        if (mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS)
            limit = Math.min(limit, mc.hitResult.getLocation().distanceTo(eye) + (mc.hitResult instanceof EntityHitResult x && x.getEntity() instanceof WoodBodyEntity ? 1 : 0));
        WoodBodyEntity best = null;
        int part = -1;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Burning.REACH))) {
            double[] at = Trunk.pick(b.body, eye, look, limit);
            if (at == null) continue;
            limit = at[1];
            best = b;
            part = (int) at[0];
        }
        if (best == null) return;
        if (water) {
            boolean lit = false;
            for (Part p : best.body.parts) lit |= !p.gone && p.lit();
            if (!lit) return;
        }
        ModNetwork.CHANNEL.sendToServer(new TurnPacket(TurnPacket.FIRE, best.getId(), new BlockPos(part, 0, 0), (byte) 0));
        mc.player.swing(h);
        e.setCanceled(true);
        e.setSwingHand(false);
    }
}
