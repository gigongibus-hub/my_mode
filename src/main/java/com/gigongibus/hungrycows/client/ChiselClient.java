package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.chop.Chiseling;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Зубило в грі гравця (Fij, 1.01): тонка рамка — що зніметься; один клац — один удар; ↑/↓ — повернути лезо */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class ChiselClient {
    private ChiselClient() {
    }

    private static boolean turned;       // лезо впоперек волокон

    /** Під прицілом: тіло (null — блок pos), куди ляже лезо */
    private record Aim(WoodBodyEntity body, BlockPos pos, WoodPiece piece, Chiseling.Cut cut) {}

    private static Aim aim(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.player.isSpectator() || mc.player.isShiftKeyDown()) return null;
        ChiselItem item = Chiseling.chisel(mc.player);
        if (item == null) return null;
        Vec3 eye = mc.player.getEyePosition(mc.getFrameTime()), look = mc.player.getViewVector(mc.getFrameTime());
        double limit = Chopping.REACH;
        BlockPos pos = null;
        if (mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            limit = Math.min(limit, bh.getLocation().distanceTo(eye));
            pos = bh.getBlockPos();
        } else if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY) return null;
        Aim best = null;
        for (WoodBodyEntity e : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Chopping.REACH))) {
            Vector3d o = e.body.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d()), d = e.body.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
            for (int i = 0; i < e.body.parts.size(); i++) {
                WoodPiece w = BodyChop.pieceOf(e.body.parts.get(i));
                if (w == null) continue;
                Vector3d c = BodyChop.cellOf(e.body.parts.get(i));
                double[] at = { (o.x - c.x) * 16, (o.y - c.y) * 16, (o.z - c.z) * 16 }, dir = { d.x, d.y, d.z };
                int[] hit = w.hit(at, dir, limit * 16);
                if (hit == null) continue;
                limit = hit[4] / 16000.0;
                best = new Aim(e, null, w, cut(w, i, hit, at, dir, item));
            }
        }
        if (best != null || pos == null) return best;
        WoodPiece tree = Chiseling.living(mc.level, pos);
        List<WoodPiece> pieces = tree != null ? List.of(tree) : Chiseling.targets(mc.level, pos);
        if (pieces == null) return null;
        double far = Chopping.REACH * 16;
        double[] at = { (eye.x - pos.getX()) * 16, (eye.y - pos.getY()) * 16, (eye.z - pos.getZ()) * 16 }, dir = { look.x, look.y, look.z };
        for (int i = 0; i < pieces.size(); i++) {
            int[] hit = pieces.get(i).hit(at, dir, far);
            if (hit == null) continue;
            far = hit[4] / 1000.0;
            best = new Aim(null, pos, pieces.get(i), cut(pieces.get(i), i, hit, at, dir, item));
        }
        return best;
    }

    /** Що зніме удар; порожньо — глибше не дістає (дерево, що стоїть) */
    private static List<int[]> cells(Minecraft mc, Aim a) {
        List<int[]> l = Chiseling.cells(a.piece, a.cut);
        if (a.pos == null || Chiseling.living(mc.level, a.pos) == null) return l;
        return Chiseling.reachable(mc.level, a.pos, a.piece, l).stream().map(c -> new int[]{ c[4], c[5], c[6] }).toList();
    }

    private static Chiseling.Cut cut(WoodPiece w, int i, int[] hit, double[] o, double[] d, ChiselItem item) {
        double t = hit[4] / 1000.0;
        return Chiseling.cut(w, i, hit, o[0] + d[0] * t - w.x, o[1] + d[1] * t - w.y, o[2] + d[2] * t - w.z, item, turned);
    }

    /** Зубилом дерево не ламається — і коли ЛКМ затиснута; першим — інакше той самий клац ще й штовхав стовбур (`TurnClient`) */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered e) {
        if (!e.isAttack() || aim(Minecraft.getInstance()) == null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
    }

    /** Треба клацати щоразу (Fij): удар — лише на саме натискання */
    @SubscribeEvent
    public static void onMouse(InputEvent.MouseButton.Post e) {
        if (e.getAction() == GLFW.GLFW_PRESS && Minecraft.getInstance().options.keyAttack.matchesMouse(e.getButton())) strike();
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != GLFW.GLFW_PRESS || mc.player == null || mc.screen != null) return;
        if (mc.options.keyAttack.isActiveAndMatches(InputConstants.getKey(e.getKey(), e.getScanCode()))) strike();
        else if ((e.getKey() == GLFW.GLFW_KEY_UP || e.getKey() == GLFW.GLFW_KEY_DOWN) && Chiseling.chisel(mc.player) != null) turned = !turned;
    }

    private static void strike() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        Aim a = aim(mc);
        if (a == null) return;
        if (cells(mc, a).isEmpty()) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.hungrycows.chisel.deep"), true);
            return;
        }
        ModNetwork.CHANNEL.sendToServer(new Chiseling.Hit(a.body == null ? -1 : a.body.getId(), a.pos == null ? BlockPos.ZERO : a.pos, a.cut));
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    /** Замість обводки цілого блока — рамка зубила */
    @SubscribeEvent
    public static void onOutline(RenderHighlightEvent.Block e) {
        Aim a = aim(Minecraft.getInstance());
        if (a != null) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null) return;
        Aim a = aim(mc);
        if (a == null) return;
        // рамка — навколо того, що справді зніметься
        double[] mn = { 99, 99, 99 }, mx = { -99, -99, -99 };
        int[] base = { a.piece.x, a.piece.y, a.piece.z };
        for (int[] c : cells(mc, a)) for (int i = 0; i < 3; i++) {
            mn[i] = Math.min(mn[i], base[i] + c[i]);
            mx[i] = Math.max(mx[i], base[i] + c[i] + 1);
        }
        if (mn[0] > mx[0]) return;
        int n = a.cut.face().getAxis().ordinal();
        if (a.cut.face().getAxisDirection() == Direction.AxisDirection.POSITIVE) mx[n] += OUT; else mn[n] -= OUT;
        Vec3 cam = e.getCamera().getPosition();
        PoseStack pose = e.getPoseStack();
        pose.pushPose();
        if (a.body != null) {
            Vector3d c = BodyChop.cellOf(a.body.body.parts.get(a.cut.index()));
            float pt = e.getPartialTick();
            Vec3 o = a.body.getPosition(pt);
            pose.translate(o.x - cam.x, o.y - cam.y, o.z - cam.z);
            pose.mulPose(new org.joml.Quaternionf(a.body.prevQ).slerp(a.body.curQ, pt));
            pose.translate(c.x, c.y, c.z);
        } else pose.translate(a.pos.getX() - cam.x, a.pos.getY() - cam.y, a.pos.getZ() - cam.z);
        var buf = mc.renderBuffers().bufferSource();
        LevelRenderer.renderLineBox(pose, buf.getBuffer(RenderType.lines()), new AABB(mn[0] / 16, mn[1] / 16, mn[2] / 16, mx[0] / 16, mx[1] / 16, mx[2] / 16),
                ChopClient.LINE_R, ChopClient.LINE_G, ChopClient.LINE_B, ChopClient.LINE_A);
        buf.endBatch(RenderType.lines());
        pose.popPose();
    }

    private static final double OUT = 0.1;       // рамка ледь над поверхнею (пікс.) — щоб не ховалась у ній

    /** Частину тіла вирізали (сервер сказав) */
    public static void onPiece(Chiseling.BodyPiece m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(m.entity()) instanceof WoodBodyEntity e) || m.index() < 0 || m.index() >= e.body.parts.size()) return;
        var p = e.body.parts.get(m.index());
        BodyChop.replace(e, m.index(), WoodPiece.load(m.piece()), BodyChop.cellOf(p), p.snow);
    }
}
