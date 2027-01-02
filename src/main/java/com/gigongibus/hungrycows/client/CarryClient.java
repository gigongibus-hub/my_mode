package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carry.CarryPacket;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

/** Дерево в руках — гра гравця (Fij, 24.12): присів + R — узяти, ПКМ — поставити, R — кинути; вигляд від першої й третьої особи */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class CarryClient {
    private CarryClient() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int WAIT_TICKS = 5;                          // натиснув — стільки тіків не питає сервер ще раз
    // третя особа (у системі тулуба моделі: y донизу від шиї, z назад; пікс.)
    public static final float TP_SIZE = 0.8F, TP_Y = 9F, TP_Z = -9F;
    public static final float ARM_X = -0.95F, ARM_OUT = 0.3F;        // руки: уперед (рад), назовні — з боків колоди
    // перша особа (бл.; z — від очей)
    public static final float FP_SIZE = 0.8F, FP_Y = -0.80F, FP_Z = -1.15F;
    public static final float FP_FIST_X = 0.47F, FP_FIST_Y = -0.50F, FP_FIST_Z = -1.10F;   // кулаки — з боків колоди
    public static final float FP_SHOULDER_X = 0.55F, FP_SHOULDER_Y = -0.62F, FP_SHOULDER_Z = 0.1F;
    public static final float FP_BOB = 0.02F;                        // ледь хитається від ходи

    public static final KeyMapping KEY = new KeyMapping("key.hungrycows.carry", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_R, "key.categories.gameplay");

    // швидко складати (Fij, 24.12): присів, тримає ПКМ зі шматком, дивиться на шматок
    public static final int HOLD_DELAY = 7;                          // тримає ПКМ зі шматком: один шматок раз на стільки тіків (звичайні блоки — 4; Fij: «десятки за секунду — дивно»)

    private static int waiting, lastDelay;
    private static java.lang.reflect.Field delay;

    /** Тримає ПКМ зі шматком дерева — кладе спокійно, по одному раз на `HOLD_DELAY` (гра щойно поставила свою паузу 4 — довша) */
    private static void calmStack(Minecraft mc) {
        if (!(mc.player.getMainHandItem().getItem() instanceof com.gigongibus.hungrycows.chop.WoodPieceItem)) { lastDelay = 0; return; }
        try {
            if (delay == null) delay = net.minecraftforge.fml.util.ObfuscationReflectionHelper.findField(Minecraft.class, "f_91011_");
            int d = delay.getInt(mc);
            if (d == 4 && lastDelay != 5) delay.setInt(mc, d = HOLD_DELAY);
            lastDelay = d;
        } catch (ReflectiveOperationException ex) {
            lastDelay = 0;                                           // не вийшло — зі звичайною швидкістю гри
        }
    }

    @Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent e) {
            e.register(KEY);
        }

        @SubscribeEvent
        public static void layers(EntityRenderersEvent.AddLayers e) {
            for (String skin : e.getSkins())
                if (e.getSkin(skin) instanceof PlayerRenderer r) {
                    r.addLayer(new Layer(r));
                    r.addLayer(new SandingScreen.Layer(r));
                }
        }
    }

    private static void send(CarryPacket.Do m) {
        ModNetwork.CHANNEL.sendToServer(m);
        waiting = WAIT_TICKS;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) { Carrying.clientClear(); waiting = 0; return; }
        if (waiting > 0) waiting--;
        calmStack(mc);
        boolean click = false;
        while (KEY.consumeClick()) click = true;
        if (!click || waiting > 0 || mc.player.isSpectator()) return;
        if (TurnClient.letGo()) { waiting = WAIT_TICKS; return; }
        if (Carrying.busy(mc.player)) { send(CarryPacket.Do.of(CarryPacket.TOSS)); return; }
        if (!mc.player.isShiftKeyDown()) return;
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = Carrying.REACH;
        BlockHitResult block = null;
        if (mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            limit = Math.min(limit, bh.getLocation().distanceTo(eye));
            block = bh;
        }
        WoodBodyEntity best = null;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Carrying.REACH))) {
            int[] h = BodyChop.pick(b.body, eye, look, limit);
            if (h == null) continue;
            limit = h[2] / 1000.0;
            best = b;
        }
        if (best != null) send(CarryPacket.Do.body(best.getId()));
        else if (block != null && Carrying.isWood(mc.level.getBlockState(block.getBlockPos()))) send(new CarryPacket.Do(CarryPacket.TAKE_BLOCK, -1, block));
    }

    /** Несе — руки зайняті: ЛКМ нічого, ПКМ — поставити (двері й хвіртки відчиняються) */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !Carrying.busy(mc.player)) return;
        boolean onBlock = mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK;
        if (e.isUseItem() && onBlock && !mc.player.isShiftKeyDown()
                && Carrying.opens(mc.level.getBlockState(((BlockHitResult) mc.hitResult).getBlockPos()))) {
            if (e.getHand() == InteractionHand.MAIN_HAND) return;
        } else if (e.isUseItem() && onBlock && e.getHand() == InteractionHand.MAIN_HAND && waiting == 0)
            send(new CarryPacket.Do(CarryPacket.PLACE, -1, (BlockHitResult) mc.hitResult));
        else if (e.isUseItem() && e.getHand() == InteractionHand.MAIN_HAND && waiting == 0
                && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh && eh.getEntity() instanceof WoodBodyEntity b)
            send(new CarryPacket.Do(CarryPacket.PLACE, b.getId(), new BlockHitResult(Vec3.ZERO, net.minecraft.core.Direction.UP, b.blockPosition(), false)));
        e.setCanceled(true);
        e.setSwingHand(false);
    }

    // ---------- вигляд ----------

    /** Колода серединою в точці, волокнами впоперек погляду; посудина — отвором догори (Fij, 2.01: «горщики беруться боком»). flip — у моделі гравця «вгору» донизу */
    private static void draw(ItemStack s, PoseStack pose, MultiBufferSource buf, int light, LivingEntity who, float size, boolean flip) {
        pose.scale(size, size, size);
        var big = com.gigongibus.hungrycows.carry.Armful.ware(s);
        boolean ware = big != null || Carrying.ware(s);
        if (!ware) pose.mulPose(Axis.ZP.rotationDegrees(90));
        else if (flip) pose.mulPose(Axis.ZP.rotationDegrees(180));
        if (com.gigongibus.hungrycows.carry.Armful.is(s)) {                     // довша за блок: усі частини на своїх місцях
            if (big != null) pose.mulPose(Axis.YP.rotationDegrees(90));                            // довшим боком упоперек
            pose.mulPose(new org.joml.Quaternionf(big != null ? big.turn() : com.gigongibus.hungrycows.carry.Armful.upright(s)));
            for (var p : com.gigongibus.hungrycows.carry.Armful.parts(s, who.level())) {
                pose.pushPose();
                if (p.piece == null) {
                    pose.translate(p.c.x - 0.5, p.c.y - 0.5, p.c.z - 0.5);
                    Minecraft.getInstance().getBlockRenderer().renderSingleBlock(p.state, pose, buf, light, OverlayTexture.NO_OVERLAY);
                } else {
                    pose.translate(p.c.x - (p.piece.x + p.piece.sx / 2.0) / 16, p.c.y - (p.piece.y + p.piece.sy / 2.0) / 16, p.c.z - (p.piece.z + p.piece.sz / 2.0) / 16);
                    WoodPileRenderer.drawPile(java.util.List.of(p.piece), 0, pose, buf, light, false, false);
                }
                pose.popPose();
            }
            if (big != null) VesselRenderer.drawHeld(s, big, pose, buf, light);
            return;
        }
        Minecraft.getInstance().getItemRenderer().renderStatic(who, s, ItemDisplayContext.NONE, false, pose, buf, who.level(), light,
                OverlayTexture.NO_OVERLAY, 0);
    }

    static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> r) {
            super(r);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buf, int light, AbstractClientPlayer p, float a, float b, float c, float d, float f, float g) {
            ItemStack s = Carrying.held(p);
            if (s.isEmpty()) return;
            pose.pushPose();
            getParentModel().body.translateAndRotate(pose);
            pose.translate(0, TP_Y / 16F, TP_Z / 16F);
            draw(s, pose, buf, light, p, TP_SIZE, true);
            pose.popPose();
        }
    }

    /** З `PlayerModelMixin`: обидві руки обіймають колоду знизу; true — поза поставлена */
    public static boolean pose(PlayerModel<?> m, LivingEntity e) {
        if (!(e instanceof Player p) || !Carrying.busy(p)) return false;
        m.rightArm.xRot = m.leftArm.xRot = ARM_X + m.body.xRot;
        m.rightArm.yRot = ARM_OUT;
        m.leftArm.yRot = -ARM_OUT;
        m.rightArm.zRot = m.leftArm.zRot = 0;
        copy(m.rightSleeve, m.rightArm);
        copy(m.leftSleeve, m.leftArm);
        return true;
    }

    private static void copy(ModelPart to, ModelPart from) {
        to.copyFrom(from);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHand(RenderHandEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack s = Carrying.held(mc.player);
        if (s.isEmpty()) return;
        e.setCanceled(true);
        if (e.getHand() != InteractionHand.MAIN_HAND) return;
        PoseStack pose = e.getPoseStack();
        float walk = mc.player.walkDist * (float) Math.PI;
        pose.pushPose();
        pose.translate(0, Math.abs(net.minecraft.util.Mth.cos(walk)) * FP_BOB, 0);
        pose.pushPose();
        pose.translate(0, FP_Y, FP_Z);
        draw(s, pose, e.getMultiBufferSource(), e.getPackedLight(), mc.player, FP_SIZE, false);
        pose.popPose();
        if (!mc.player.isInvisible()) for (int side = -1; side <= 1; side += 2)
            PlayerAnims.arm(pose, e.getMultiBufferSource(), e.getPackedLight(), side > 0, new Vector3f(side * FP_FIST_X, FP_FIST_Y, FP_FIST_Z),
                    new Vector3f(side * FP_SHOULDER_X, FP_SHOULDER_Y, FP_SHOULDER_Z), new Vector3f(1, 0, 0));
        pose.popPose();
    }
}
