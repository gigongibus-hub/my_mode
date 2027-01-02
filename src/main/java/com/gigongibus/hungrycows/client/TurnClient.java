package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.Tether;
import com.gigongibus.hungrycows.phys.Trunk;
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

    public static final float LOOK_SIDE = 40;       // тягне задом: убік від стовбура голову повертає не далі (градусів)
    public static final float LOOK_EASE = 6;        // … і довертає плавно (що більше, то швидше)
    // руки від першої особи, поки тягне (бл. від очей), і від третьої (рад)
    public static final float FIST_X = 0.24F, FIST_Y = -0.46F, FIST_Z = -0.95F, SHOULDER_X = 0.55F, SHOULDER_Y = -0.62F, SHOULDER_Z = 0.1F;
    public static final float ARM_X = -0.75F, ARM_IN = 0.18F, LEAN = -0.14F;

    private static WoodBodyEntity held, dragged;
    private static int waiting, sinceSent;
    private static byte sent;

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (dragged != null) {                                        // тягне: ще раз ПКМ — відпустити
            if (e.isUseItem() && waiting == 0) { send(TurnPacket.STOP, -1, BlockPos.ZERO, (byte) 0); waiting = WAIT_TICKS / 2; }
            e.setCanceled(true);
            e.setSwingHand(false);
            return;
        }
        if (e.isAttack() && !e.isCanceled() && held == null && hit(mc)) {
            e.setCanceled(true);
            e.setSwingHand(true);
            return;
        }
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
            double[] h = Trunk.grip(b, eye, look, limit);
            if (h == null) continue;
            limit = h[1];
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

    /** Удар без сокири (або в листок) по фізичному дереву, якщо воно ближче за блок чи істоту під прицілом */
    private static boolean hit(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS ? Math.min(Trunk.REACH, mc.hitResult.getLocation().distanceTo(eye)) : Trunk.REACH;
        boolean axe = Chopping.holdsAxe(mc.player) && !mc.player.isShiftKeyDown();
        WoodBodyEntity best = null;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Trunk.REACH))) {
            if (axe && BodyChop.pick(b.body, eye, look, limit) != null) return false;      // сокирою — рубати (`ChopClient`), і крізь листя
            double[] h = Trunk.pick(b.body, eye, look, limit);
            if (h == null) continue;
            limit = h[1];
            best = b;
        }
        if (best == null || best.isPiece()) return false;
        send(TurnPacket.HIT, best.getId(), BlockPos.ZERO, (byte) 0);
        return true;
    }

    /** R, поки волочить, — теж відпустити */
    public static boolean letGo() {
        if (dragged == null) return false;
        send(TurnPacket.STOP, -1, BlockPos.ZERO, (byte) 0);
        return true;
    }

    private static void send(byte what, int entity, BlockPos pos, byte keys) {
        ModNetwork.CHANNEL.sendToServer(new TurnPacket(what, entity, pos, keys));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        held = dragged = null;
        if (mc.player == null || mc.level == null) { waiting = 0; return; }
        if (waiting > 0) waiting--;
        for (WoodBodyEntity b : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Turning.REACH + 2)))
            if (b.holderId() == mc.player.getId()) held = b;
            else if (b.gripOf(mc.player.getId(), null)) dragged = b;
        if (dragged != null) { mc.player.setSprinting(false); stayClose(mc.player, dragged); return; }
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

    /** Руки не гумові (Fij, 27.12): від стовбура, який тягне, гравець не відходить далі, ніж дістає, — іде разом із ним */
    private static void stayClose(net.minecraft.world.entity.player.Player p, WoodBodyEntity b) {
        Vector3d local = new Vector3d();
        if (!b.gripOf(p.getId(), local)) return;
        Vector3d k = b.body.toWorld(local.x, local.y, local.z, new Vector3d());
        double dx = p.getX() - k.x, dz = p.getZ() - k.z, dist = Math.hypot(dx, dz);
        if (dist < 1e-3) return;
        double far = dist - Trunk.near(b.body, local, p.position());
        Vec3 v = p.getDeltaMovement();
        double out = (v.x * dx + v.z * dz) / dist;
        // штовхає перед собою (Fij, 28.12: «дерево скаче»): не врізається в стовбур раз у раз, а йде рівно з ним
        Vector3d was = new org.joml.Quaterniond(b.prevQ).transform(new Vector3d(local)).add(b.xo, b.yo, b.zo);
        double least = ((k.x - was.x) * dx + (k.z - was.z) * dz) / dist - Math.max(-0.2, (far + Trunk.PRESS) * Trunk.PRESS_EASE);
        if (out < least) {
            p.setDeltaMovement(v.x + dx / dist * (least - out), v.y, v.z + dz / dist * (least - out));
            return;
        }
        double most = Math.max(Trunk.STRETCH_WALK, Math.min(0.2, (Trunk.STRETCH * 2 - far) * 0.3));
        if (far <= Trunk.STRETCH || out <= most) return;
        p.setDeltaMovement(v.x - dx / dist * (out - most), v.y, v.z - dz / dist * (out - most));
    }

    private static long faceNanos;

    /**
     * Тягне — обличчям до стовбура: іде задом. Щокадру й плавно (Fij, 27.12: «камера сильно трясеться») — раніше голову довертало стрибками, раз на
     * тік, за місцем стовбура, що й саме їхало ривками.
     */
    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - faceNanos) / 1e9);
        faceNanos = now;
        WoodBodyEntity b = dragged;
        if (b == null || b.isRemoved() || mc.player == null || mc.isPaused()) return;
        float part = e.renderTickTime;
        Vector3d k = new Vector3d();
        if (!b.gripOf(mc.player.getId(), k)) return;
        Vec3 at = b.getPosition(part), me = mc.player.getPosition(part);
        new org.joml.Quaterniond(new org.joml.Quaternionf(b.prevQ).slerp(b.curQ, part)).transform(k);
        float to = (float) Math.toDegrees(Math.atan2(at.z + k.z - me.z, at.x + k.x - me.x)) - 90;
        float off = net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - to), over = Math.abs(off) - LOOK_SIDE;
        if (over <= 0) return;
        float turn = -Math.signum(off) * over * (float) (1 - Math.exp(-LOOK_EASE * dt));
        mc.player.setYRot(mc.player.getYRot() + turn);
        mc.player.yRotO += turn;
    }

    /** Гра звужує поле зору, коли гравець повільніший, — поки тягне, воно не міняється (і не тремтить разом зі швидкістю) */
    @SubscribeEvent
    public static void onFov(net.minecraftforge.client.event.ComputeFovModifierEvent e) {
        if (dragged != null && e.getPlayer() == Minecraft.getInstance().player) e.setNewFovModifier(1);
    }

    /** Чи тягне цей гравець стовбур (для пози — і чужих) */
    private static boolean drags(net.minecraft.world.entity.Entity p) {
        for (WoodBodyEntity b : BodyCollision.near(p.level(), p.getBoundingBox().inflate(Trunk.HOLD_MAX + Trunk.SLIP))) if (b.gripOf(p.getId(), null)) return true;
        return false;
    }

    /** З `PlayerModelMixin`: обидві руки тримають стовбур перед собою, тулуб відхилений назад */
    public static void pose(net.minecraft.client.model.PlayerModel<?> m, net.minecraft.world.entity.LivingEntity e) {
        if (!(e instanceof net.minecraft.world.entity.player.Player) || !drags(e)) return;
        m.body.xRot += LEAN;
        m.rightArm.xRot = m.leftArm.xRot = ARM_X;
        m.rightArm.yRot = -ARM_IN;
        m.leftArm.yRot = ARM_IN;
        m.rightArm.zRot = m.leftArm.zRot = 0;
        m.rightSleeve.copyFrom(m.rightArm);
        m.leftSleeve.copyFrom(m.leftArm);
        m.jacket.copyFrom(m.body);
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onHand(net.minecraftforge.client.event.RenderHandEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || dragged == null) return;
        e.setCanceled(true);
        if (e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND || mc.player.isInvisible()) return;
        PoseStack pose = e.getPoseStack();
        float bob = Math.abs(net.minecraft.util.Mth.cos(mc.player.walkDist * (float) Math.PI)) * CarryClient.FP_BOB;
        for (int side = -1; side <= 1; side += 2)
            PlayerAnims.arm(pose, e.getMultiBufferSource(), e.getPackedLight(), side > 0, new org.joml.Vector3f(side * FIST_X, FIST_Y + bob, FIST_Z),
                    new org.joml.Vector3f(side * SHOULDER_X, SHOULDER_Y + bob, SHOULDER_Z), new org.joml.Vector3f(1, 0, 0));
    }

    private static boolean key(Minecraft mc, int code) {
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), code);
    }

    /** Поки тримає дерево — клавіші ходіння повертають його, а не ведуть гравця */
    @SubscribeEvent
    public static void onMove(MovementInputUpdateEvent e) {
        var in = e.getInput();
        if (dragged != null) { in.jumping = false; return; }
        if (held == null && waiting == 0) return;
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
