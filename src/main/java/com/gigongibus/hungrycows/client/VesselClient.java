package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Ponds;
import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.TurnPacket;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** ПКМ відром чи повною посудиною по видовбаному фізичному дереву (Fij, 2.01): гра сама бачить лише блоки за ним. Рахує сервер (`Vessel.body`) */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class VesselClient {
    private VesselClient() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!e.isUseItem() || e.isCanceled() || mc.player == null || mc.level == null || mc.player.isSpectator() || Carrying.busy(mc.player)) return;
        InteractionHand h = e.getHand();
        if (!Vessel.pours(mc.player.getItemInHand(h), mc.player.isShiftKeyDown()) || h == InteractionHand.OFF_HAND && !mc.player.getMainHandItem().isEmpty()) return;
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = mc.player.getBlockReach();
        if (mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS && !(mc.hitResult instanceof EntityHitResult x && x.getEntity() instanceof WoodBodyEntity))
            limit = Math.min(limit, mc.hitResult.getLocation().distanceTo(eye));
        WoodBodyEntity best = null;
        int[] at = null;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(limit + 1))) {
            if (b.left()) continue;
            int[] hole = Ponds.pick(b.body, eye, look, limit), wood = BodyChop.pick(b.body, eye, look, limit);
            int d = hole != null ? hole[2] : wood != null ? wood[2] : -1;
            if (d < 0) continue;
            limit = d / 1000.0;
            best = b;
            at = hole;
        }
        if (at == null || mc.player.getItemInHand(h).is(net.minecraft.world.item.Items.BUCKET) && best.pondsTag().isEmpty() || !Ponds.holds(best, at[0])) return;
        ModNetwork.CHANNEL.sendToServer(new TurnPacket(TurnPacket.POUR, best.getId(), Ponds.pack(at[0], at[1]), (byte) (h == InteractionHand.OFF_HAND ? 1 : 0)));
        mc.player.swing(h);
        e.setCanceled(true);
        e.setSwingHand(false);
    }
}
