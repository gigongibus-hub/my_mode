package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Tether;
import com.gigongibus.hungrycows.phys.TurnPacket;
import com.gigongibus.hungrycows.phys.Turning;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

/**
 * Повернути дерево руками — гра гравця (Fij, 24.12): присів + ПКМ порожньою рукою чи сокирою — узяв (світла рамка); поки тримає Shift,
 * WASD і стрілки повертають дерево, а не ведуть гравця; відпустив Shift — поклав. Рахує сервер (`Turning`).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class TurnClient {
    private TurnClient() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int WAIT_TICKS = 10;        // клацнув — стільки тіків чекає відповіді сервера (і не ходить)
    public static final int RESEND_TICKS = 10;      // натиснуті клавіші нагадує серверу раз на стільки

    private static WoodBodyEntity held;
    private static int waiting, sinceSent;
    private static byte sent;

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (held != null || waiting > 0) {                            // руки зайняті
            e.setCanceled(true);
            e.setSwingHand(false);
            return;
        }
        if (!e.isUseItem() || !Turning.ready(mc.player)) return;
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = Turning.REACH;
        BlockPos pos = null;
        if (mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            limit = Math.min(limit, bh.getLocation().distanceTo(eye));
            pos = bh.getBlockPos();
        }
        WoodBodyEntity best = null;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Turning.REACH))) {
            int[] h = BodyChop.pick(b.body, eye, look, limit);
            if (h == null) continue;
            limit = h[2] / 1000.0;
            best = b;
        }
        if (best != null) {
            // на мотузці чи нитці — цим рухом відв'язують (`RopeClient`)
            if (best.ropeHorseClient(new Vector3d()) >= 0 || Tether.clientTied(mc.level, best)) return;
            send(TurnPacket.BODY, best.getId(), BlockPos.ZERO, (byte) 0);
        } else if (pos != null && mc.level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            if (pile.strings() > 0) return;                           // перев'язану — розв'язують
            send(TurnPacket.BLOCK, -1, pos, (byte) 0);
        } else if (pos != null && Turning.freeLog(mc.level, pos)) {
            send(TurnPacket.BLOCK, -1, pos, (byte) 0);
        } else {
            // колода під листям чи іншою: чи вона з поваленого дерева, знає лише сервер
            if (pos != null && mc.player.getMainHandItem().isEmpty() && mc.level.getBlockState(pos).is(BlockTags.LOGS)
                    && Chopping.woodOf(mc.level.getBlockState(pos)) != null) send(TurnPacket.BLOCK, -1, pos, (byte) 0);
            return;
        }
        waiting = WAIT_TICKS;
        e.setCanceled(true);
        e.setSwingHand(false);
    }

    private static void send(byte what, int entity, BlockPos pos, byte keys) {
        ModNetwork.CHANNEL.sendToServer(new TurnPacket(what, entity, pos, keys));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        held = null;
        if (mc.player == null || mc.level == null) { waiting = 0; return; }
        if (waiting > 0) waiting--;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Turning.REACH + 2)))
            if (b.holderId() == mc.player.getId()) held = b;
        if (held == null) { sent = 0; return; }
        waiting = 0;
        if (!Turning.ready(mc.player) || mc.screen != null) { send(TurnPacket.STOP, -1, BlockPos.ZERO, (byte) 0); held = null; return; }
        byte k = 0;
        if (mc.options.keyLeft.isDown() || key(mc, GLFW.GLFW_KEY_LEFT)) k |= Turning.LEFT;
        if (mc.options.keyRight.isDown() || key(mc, GLFW.GLFW_KEY_RIGHT)) k |= Turning.RIGHT;
        if (mc.options.keyUp.isDown() || key(mc, GLFW.GLFW_KEY_UP)) k |= Turning.AWAY;
        if (mc.options.keyDown.isDown() || key(mc, GLFW.GLFW_KEY_DOWN)) k |= Turning.BACK;
        if (k == sent && ++sinceSent < RESEND_TICKS) return;
        sinceSent = 0;
        sent = k;
        send(TurnPacket.KEYS, -1, BlockPos.ZERO, k);
    }

    private static boolean key(Minecraft mc, int code) {
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), code);
    }

    /** Поки тримає дерево — клавіші ходіння повертають його, а не ведуть гравця */
    @SubscribeEvent
    public static void onMove(MovementInputUpdateEvent e) {
        if (held == null && waiting == 0) return;
        var in = e.getInput();
        in.forwardImpulse = in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = in.jumping = false;
    }

    /** Світла рамка довкола того, що тримає */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        WoodBodyEntity b = held;
        if (b == null || b.isRemoved() || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Vec3 cam = e.getCamera().getPosition(), o = b.getPosition(e.getPartialTick());
        PoseStack pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(o.x - cam.x, o.y - cam.y, o.z - cam.z);
        pose.mulPose(new org.joml.Quaternionf(b.prevQ).slerp(b.curQ, e.getPartialTick()));
        MultiBufferSource.BufferSource buf = Minecraft.getInstance().renderBuffers().bufferSource();
        for (Part p : b.body.parts) {
            if (p.gone || p.leaf) continue;
            LevelRenderer.renderLineBox(pose, buf.getBuffer(RenderType.lines()), new AABB(p.c.x - p.hx, p.c.y - p.hy, p.c.z - p.hz,
                    p.c.x + p.hx, p.c.y + p.hy, p.c.z + p.hz).inflate(0.005), ChopClient.LINE_R, ChopClient.LINE_G, ChopClient.LINE_B, ChopClient.LINE_A);
        }
        buf.endBatch(RenderType.lines());
        pose.popPose();
    }
}
