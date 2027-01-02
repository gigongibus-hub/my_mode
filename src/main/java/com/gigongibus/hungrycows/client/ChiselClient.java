package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.chop.Chiseling;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.Hollow;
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

/** Зубило в грі гравця (Fij, 1.01): тонка рамка — що зніметься; один клац — один удар; ↑/↓ — повернути лезо. Мале: присів + ПКМ — навскіс і назад, стрілки — котрий бік зрізати */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class ChiselClient {
    private ChiselClient() {
    }

    private static boolean turned;       // лезо впоперек волокон
    private static boolean slant;        // мале ріже навскіс
    private static int arrow = GLFW.GLFW_KEY_UP;      // котрий бік пікселя зрізати — як його бачить гравець

    private static boolean slanting(ChiselItem c) { return slant && Chiseling.slants(c); }

    /** Бік пікселя на грані face, який гравець бачить угорі / внизу / ліворуч / праворуч; up, left — куди це на екрані (у системі шматка) */
    static Direction sideOf(Direction face, int key, Vec3 up, Vec3 left) {
        Direction l = null, u = null;    // спершу «ліворуч» — одна з двох осей грані, «вгору» — друга
        for (Direction d : Direction.values()) if (d.getAxis() != face.getAxis() && (l == null || dot(d, left) > dot(l, left))) l = d;
        for (Direction d : Direction.values()) if (d.getAxis() != face.getAxis() && d.getAxis() != l.getAxis() && (u == null || dot(d, up) > dot(u, up))) u = d;
        return switch (key) { case GLFW.GLFW_KEY_LEFT -> l; case GLFW.GLFW_KEY_RIGHT -> l.getOpposite(); case GLFW.GLFW_KEY_DOWN -> u.getOpposite(); default -> u; };
    }

    private static double dot(Direction d, Vec3 v) { return d.getStepX() * v.x + d.getStepY() * v.y + d.getStepZ() * v.z; }

    /** Під прицілом: тіло (null — блок pos), куди ляже лезо */
    private record Aim(WoodBodyEntity body, BlockPos pos, WoodPiece piece, Chiseling.Cut cut) {}

    private static Aim aim(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return null;
        ChiselItem item = Chiseling.chisel(mc.player);
        if (item == null || mc.player.isShiftKeyDown() && !Chiseling.slants(item)) return null;      // присівши, видно, як перемкнулось мале
        Vec3 up = mc.player.getUpVector(mc.getFrameTime()), left = Vec3.directionFromRotation(0, mc.player.getViewYRot(mc.getFrameTime()) - 90);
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
                best = new Aim(e, null, w, cut(w, i, hit, at, dir, item, local(e, up), local(e, left)));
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
            best = new Aim(null, pos, pieces.get(i), cut(pieces.get(i), i, hit, at, dir, item, up, left));
        }
        return best;
    }

    /** Що зніме удар; порожньо — глибше не дістає (дерево, що стоїть) */
    private static List<int[]> cells(Minecraft mc, Aim a) {
        if (a.pos == null || Chiseling.living(mc.level, a.pos) == null) {
            int wall = Hollow.wall(mc.player.getMainHandItem(), a.piece);
            return wall > 0 ? middle(mc, a, wall) : Chiseling.cells(a.piece, a.cut);
        }
        List<int[]> l = Chiseling.cells(a.piece, a.cut);
        return Chiseling.reachable(mc.level, a.pos, a.piece, l).stream().map(c -> new int[]{ c[4], c[5], c[6] }).toList();
    }

    private static List<Object> middleOf = List.of();    // для чого пораховано `middle`: рамка малюється щокадру, а ціле дерево рахувати довго
    private static List<int[]> middle = List.of();

    /** Середина всього дерева (`/hungrycows hollow`) — два протилежні кути того, що зніметься, від кута шматка під прицілом */
    private static List<int[]> middle(Minecraft mc, Aim a, int wall) {
        List<Hollow.Member> all = a.body != null ? Hollow.of(a.body.body, a.cut.index()) : Hollow.seen(mc.level, a.pos, a.cut.index(), a.piece);
        Direction open = Hollow.open(all, a.cut);
        List<Object> key = new java.util.ArrayList<>(List.of(wall, open == null ? 0 : open));
        for (Hollow.Member m : all) key.addAll(List.of(m.x(), m.y(), m.z(), m.w().sx, m.w().sy, m.w().sz, m.w().garden == null, m.w().dug == null ? 0 : m.w().dug));
        if (key.equals(middleOf)) return middle;
        int[] mn = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE }, mx = { Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE };
        for (Hollow.Member m : all) for (int[] c : Hollow.cells(all, m, wall, open)) {
            int[] at = { m.x() + c[0], m.y() + c[1], m.z() + c[2] };
            for (int i = 0; i < 3; i++) { mn[i] = Math.min(mn[i], at[i]); mx[i] = Math.max(mx[i], at[i]); }
        }
        middleOf = key;
        return middle = mn[0] > mx[0] ? List.of() : List.of(mn, mx);
    }

    private static Vec3 local(WoodBodyEntity e, Vec3 v) {
        Vector3d r = e.body.rot.transformTranspose(new Vector3d(v.x, v.y, v.z));
        return new Vec3(r.x, r.y, r.z);
    }

    private static Chiseling.Cut cut(WoodPiece w, int i, int[] hit, double[] o, double[] d, ChiselItem item, Vec3 up, Vec3 left) {
        double t = hit[4] / 1000.0;
        return Chiseling.cut(w, i, hit, o[0] + d[0] * t - w.x, o[1] + d[1] * t - w.y, o[2] + d[2] * t - w.z, item, turned,
                slanting(item) ? sideOf(Direction.from3DDataValue(hit[3]), arrow, up, left) : null);
    }

    /** Зубилом дерево не ламається — і коли ЛКМ затиснута; першим — інакше той самий клац ще й штовхав стовбур (`TurnClient`) */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onAttack(InputEvent.InteractionKeyMappingTriggered e) {
        if (e.isUseItem() && switches(Minecraft.getInstance())) {          // присів + ПКМ малим — лише перемикає
            e.setCanceled(true);
            e.setSwingHand(false);
        }
        if (!e.isAttack() || aim(Minecraft.getInstance()) == null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
    }

    /** Мале зубило, присів: ПКМ міняє вид різьби (у другій руці щось є й дивиться не на дерево — ПКМ для того, що в руці) */
    private static boolean switches(Minecraft mc) {
        if (mc.player == null || mc.screen != null || mc.player.isSpectator() || !mc.player.isShiftKeyDown()) return false;
        ChiselItem c = Chiseling.chisel(mc.player);
        return c != null && Chiseling.slants(c) && (mc.player.getOffhandItem().isEmpty() || aim(mc) != null);
    }

    /** Треба клацати щоразу (Fij): удар — лише на саме натискання */
    @SubscribeEvent
    public static void onMouse(InputEvent.MouseButton.Post e) {
        if (e.getAction() == GLFW.GLFW_PRESS && Minecraft.getInstance().options.keyAttack.matchesMouse(e.getButton())) strike();
        if (e.getAction() == GLFW.GLFW_PRESS && Minecraft.getInstance().options.keyUse.matchesMouse(e.getButton()) && switches(Minecraft.getInstance())) slant = !slant;
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != GLFW.GLFW_PRESS || mc.player == null || mc.screen != null) return;
        if (mc.options.keyAttack.isActiveAndMatches(InputConstants.getKey(e.getKey(), e.getScanCode()))) strike();
        else if (mc.options.keyUse.isActiveAndMatches(InputConstants.getKey(e.getKey(), e.getScanCode())) && switches(mc)) slant = !slant;
        else if (Chiseling.chisel(mc.player) != null && slanting(Chiseling.chisel(mc.player))) {
            if (e.getKey() >= GLFW.GLFW_KEY_RIGHT && e.getKey() <= GLFW.GLFW_KEY_UP) arrow = e.getKey();
        } else if ((e.getKey() == GLFW.GLFW_KEY_UP || e.getKey() == GLFW.GLFW_KEY_DOWN) && Chiseling.chisel(mc.player) != null) turned = !turned;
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
        double[] mn = { 1e9, 1e9, 1e9 }, mx = { -1e9, -1e9, -1e9 };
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
        List<int[]> blade = Chiseling.cells(a.piece, a.cut);
        int[] one = blade.isEmpty() ? new int[3] : blade.get(0);
        int have = blade.isEmpty() ? 0 : a.piece.slant(one[0], one[1], one[2]), will = blade.isEmpty() ? 0 : Chiseling.slant(a.piece, a.cut, one);
        if (a.cut.nu() * a.cut.nv() == 1 && (have != 0 || will != 0))          // половинка: та, що зніметься
            wedge(pose, buf.getBuffer(RenderType.lines()), new double[]{ base[0] + one[0], base[1] + one[1], base[2] + one[2] }, have != 0 ? have : (will & 21) << 1 | will >> 1 & 21, have != 0 ? null : a.cut);
        else LevelRenderer.renderLineBox(pose, buf.getBuffer(RenderType.lines()), new AABB(mn[0] / 16, mn[1] / 16, mn[2] / 16, mx[0] / 16, mx[1] / 16, mx[2] / 16),
                ChopClient.LINE_R, ChopClient.LINE_G, ChopClient.LINE_B, ChopClient.LINE_A);
        buf.endBatch(RenderType.lines());
        pose.popPose();
    }

    /** Рамка половинки пікселя; mask — зрізані боки (лишається протилежна половина). Спереду всі чотири скоси — той самий квадрат, тож бік, що зріжеться (cut), — подвійною лінією */
    private static void wedge(PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vc, double[] at, int mask, Chiseling.Cut cut) {
        Direction[] s = new Direction[2];
        int n = 0;
        for (Direction d : Direction.values()) if ((mask >> d.get3DDataValue() & 1) != 0) s[n++] = d;
        int i = s[0].getAxis().ordinal(), j = s[1].getAxis().ordinal(), k = 3 - i - j;
        int ia = s[0].getAxisDirection().getStep() > 0 ? 1 : 0, jb = s[1].getAxisDirection().getStep() > 0 ? 1 : 0;
        float[][] p = new float[6][];
        for (int e = 0; e < 2; e++) for (int c = 0; c < 3; c++) {
            double[] v = at.clone();
            v[k] += e == 0 ? -OUT : 1 + OUT;
            v[i] += (c == 0 ? ia : 1 - ia) + (ia == 1 ? -OUT : OUT);      // назовні від дерева, що лишається
            v[j] += (c == 1 ? jb : 1 - jb) + (jb == 1 ? -OUT : OUT);
            p[e * 3 + c] = new float[]{ (float) v[0] / 16, (float) v[1] / 16, (float) v[2] / 16 };
        }
        for (int c = 0; c < 3; c++) {
            line(pose, vc, p[c], p[c + 3]);
            line(pose, vc, p[c], p[(c + 1) % 3]);
            line(pose, vc, p[c + 3], p[(c + 1) % 3 + 3]);
        }
        if (cut == null) return;
        float[][] l = new float[2][3];
        for (int e = 0; e < 2; e++) for (int c = 0; c < 3; c++) {
            Direction d = c == cut.face().getAxis().ordinal() ? cut.face() : c == cut.side().getAxis().ordinal() ? cut.side() : null;
            double in = d == null ? e : d == cut.face() ? 1 + OUT : 1 - MARK;      // від протилежного боку пікселя
            l[e][c] = (float) (at[c] + (d != null && d.getAxisDirection() == Direction.AxisDirection.NEGATIVE ? 1 - in : in)) / 16;
        }
        line(pose, vc, l[0], l[1]);
    }

    private static void line(PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vc, float[] a, float[] b) {
        float x = b[0] - a[0], y = b[1] - a[1], z = b[2] - a[2], l = Math.max(1e-6F, (float) Math.sqrt(x * x + y * y + z * z));
        for (float[] v : new float[][]{ a, b }) vc.vertex(pose.last().pose(), v[0], v[1], v[2]).color(ChopClient.LINE_R, ChopClient.LINE_G, ChopClient.LINE_B, ChopClient.LINE_A)
                .normal(pose.last().normal(), x / l, y / l, z / l).endVertex();
    }

    private static final double MARK = 0.2;      // друга лінія — за стільки від краю, що зріжеться (пікс.)
    private static final double OUT = 0.1;       // рамка ледь над поверхнею (пікс.) — щоб не ховалась у ній

    /** Частину тіла вирізали (сервер сказав) */
    public static void onPiece(Chiseling.BodyPiece m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(m.entity()) instanceof WoodBodyEntity e)) return;
        java.util.Map<Integer, WoodPiece> now = new java.util.HashMap<>();
        m.pieces().forEach((i, t) -> now.put(i, WoodPiece.load(t)));
        BodyChop.replace(e, now);
    }
}
