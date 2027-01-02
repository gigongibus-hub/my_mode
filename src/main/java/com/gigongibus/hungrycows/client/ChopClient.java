package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.chop.ChopPacket;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.ChopBodyPacket;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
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
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * РОЗРУБКА в грі гравця (Fij): затиснув ЛКМ сокирою на колоді / шматку — гра не ламає блок; з'являється рамка розрубу (де пройде
 * лезо) і шкала сили біля прицілу, що наповнюється, поки тримаєш. Рамка йде за поглядом (Fij, 23.12): куди дивишся — там і розруб; ↑/↓ — вздовж чи впоперек.
 * Відпустив — удар (`ChopPacket`). Без написів: лише рамка, шкала, звук і тріски.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class ChopClient {
    private ChopClient() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float LINE_R = 1F, LINE_G = 0.95F, LINE_B = 0.8F, LINE_A = 0.9F;   // рамка — світла, ледь тепла
    public static final int SIZE_COLOR = 0xFFFFFFFF, SIZE_LINE = 0xFFFFC040;                // цифри над шкалою (розміри обох шматків) і риска між ними
    public static final int BAR_W = 3, BAR_H = 24, BAR_DX = 9;                              // шкала праворуч від прицілу

    // відвернувся посеред замаху (Fij, 23.12): стільки тіків чекає (погляд лише зіскочив з краю), далі опускає сокиру
    public static final int AWAY_TICKS = 5;

    private static boolean charging;
    private static int away;              // скільки тіків поспіль дивиться повз
    private static boolean tugDown;       // ЛКМ була затиснута минулого тіку — смикає лише нове клацання
    private static boolean holdOff;       // відвернувся, а ЛКМ ще затиснута — не ламати те, на що тепер дивиться
    private static BlockPos target;
    private static int index, at;
    private static Direction face;
    private static Direction.Axis axis;
    private static float power;
    private static boolean tree;          // рубає стовбур дерева (замах збоку) — інакше колоду / шматок (замах згори)
    private static boolean high;          // над головою (третій блок від ніг) — згори вниз (Fij, 27.12)
    private static InteractionHand hand;  // котрою рукою замахнувся: перекинув сокиру посеред замаху — опустити
    private static boolean branch;        // …але це гілка: рубають згори, поперек неї
    // фізичне тіло (Fij, 21.11: «рубається фізичним»): котре тіло й котра частина; рамка й осі — у системі тіла
    private static int bodyId = -1, bodyPart;

    /** Затиснута ЛКМ на тому, що можна рубати, — не ламати й не махати рукою */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        if (!e.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = lookedPos(mc);
        if (PlayerAnims.stuck() || charging || holdOff || mc.player != null && bodyTarget(mc) != null
                || (pos != null && mc.player != null && (Chopping.canChop(mc.level, mc.player, pos) || treeAt(mc, pos)))) {
            e.setCanceled(true);
            e.setSwingHand(false);
            if (!charging && !holdOff && !PlayerAnims.stuck()) tellWhy(mc, pos);
        }
    }

    /** Чому не рубає (Fij, 31.12: «не бити в повітря, а знизу надпис»): над інвентарем — заблизько, задалеко чи зависоко */
    private static void tellWhy(Minecraft mc, BlockPos pos) {
        if (pos == null || mc.player == null || !treeAt(mc, pos)) return;
        Felling.Near n = Felling.aimAt(mc.level, pos, mc.hitResult.getLocation());
        String why = !Felling.stands(mc.player, mc.level, n.pos(), 0) ? Felling.gap(mc.player, mc.level, n.pos()) < Felling.standMin(mc.level, n.pos()) ? "close" : "far"
                : swingAt(mc, n) == Felling.Swing.NO ? "high" : null;
        if (why != null) mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.hungrycows.chop." + why), true);
    }

    /** Швидке клацання (коротше за тік) `onTick` може не помітити — смикнути сокиру одразу */
    @SubscribeEvent
    public static void onMouse(InputEvent.MouseButton.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != GLFW.GLFW_PRESS || mc.player == null || mc.screen != null || !mc.options.keyAttack.matchesMouse(e.getButton()) || !PlayerAnims.stuck()) return;
        tug(mc);
        tugDown = true;
    }

    private static void tug(Minecraft mc) {
        ModNetwork.CHANNEL.sendToServer(new com.gigongibus.hungrycows.fell.AxeStuck.Packet(mc.player.getId(), com.gigongibus.hungrycows.fell.AxeStuck.TUG));
    }

    /**
     * Фізичне тіло під прицілом (ближче за блок, на який дивишся): {id тіла, частина, грань}; null — немає або не сокира.
     */
    private static int[] bodyTarget(Minecraft mc) {
        if (mc.player == null || mc.level == null || !Chopping.holdsAxe(mc.player) || mc.player.isShiftKeyDown()) return null;
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        double limit = Chopping.REACH;
        if (mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) limit = Math.min(limit, bh.getLocation().distanceTo(eye));
        int[] best = null;
        for (WoodBodyEntity e : BodyCollision.near(mc.level, mc.player.getBoundingBox().inflate(Chopping.REACH))) {
            int[] hit = BodyChop.pick(e.body, eye, look, limit);
            if (hit == null) continue;
            limit = hit[2] / 1000.0;
            best = new int[]{ e.getId(), hit[0], hit[1], hit[2] };
        }
        return best;
    }

    private static WoodBodyEntity body(Minecraft mc) {
        return bodyId >= 0 && mc.level != null && mc.level.getEntity(bodyId) instanceof WoodBodyEntity e && !e.isRemoved() ? e : null;
    }

    /** Дивиться на дерево, що стоїть, — рубати, а не ламати */
    private static boolean treeAt(Minecraft mc, BlockPos pos) {
        return Chopping.holdsAxe(mc.player) && !mc.player.isShiftKeyDown() && mc.hitResult != null && Felling.aimAt(mc.level, pos, mc.hitResult.getLocation()) != null;
    }

    private static Felling.Swing swingAt(Minecraft mc, Felling.Near n) {
        return Felling.swing(mc.player, Felling.cutAxis(mc.level, n.pos()) == Direction.Axis.Y ? n.pos().getY() + n.at() / 16.0 : mc.hitResult.getLocation().y);
    }

    private static PlayerAnim chargeAnim() {
        return !tree ? PlayerAnim.CHOP_LOG_CHARGE : high ? PlayerAnim.CHOP_HIGH_CHARGE : branch ? PlayerAnim.CHOP_LOG_CHARGE : PlayerAnim.CHOP_TREE_CHARGE;
    }

    private static BlockPos lookedPos(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult bh) || bh.getType() != HitResult.Type.BLOCK) return null;
        // зріз пня (не бік) — не рубається, а ламається, як завжди
        return mc.level != null && mc.level.getBlockEntity(bh.getBlockPos()) instanceof FellingCutBlockEntity be && be.felled()
                && bh.getDirection().getAxis() == be.axis() ? null : bh.getBlockPos();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) { stopCharge(); return; }
        boolean down = mc.options.keyAttack.isDown();
        // сокира застрягла в стовбурі (Fij, 25.12): клацнув — смикнув; рубати не можна, поки не вийде
        if (PlayerAnims.stuck()) {
            stopCharge();
            if (down && !tugDown) tug(mc);
            tugDown = down;
            holdOff = down;
            return;
        }
        tugDown = down;
        if (!down) holdOff = false;
        if (!charging) {
            if (!down || !aim(mc, false)) return;
            charging = true;
            away = 0;
            power = 0;
            hand = Chopping.axeHand(mc.player);
            PlayerAnims.playLocal(chargeAnim());
            return;
        }
        WoodPiece p = current(mc);
        if (p == null || !Chopping.holdsAxe(mc.player) || Chopping.axeHand(mc.player) != hand) { stopCharge(); return; }
        // лінія йде за поглядом; дивишся повз — рамки немає, сила не росте; відпустив або відвернувся надовго — удару немає
        away = aim(mc, true) ? 0 : away + 1;
        if (away > 0) {
            if (!down || away >= AWAY_TICKS) { stopCharge(); holdOff = down; }
            return;
        }
        if (down) {
            PlayerAnims.playLocal(chargeAnim());                   // перевів погляд вище чи нижче — замах інший
            power = Math.min(1, power + 1F / Chopping.GAUGE_TICKS);
            return;
        }
        if (bodyId >= 0) ModNetwork.CHANNEL.sendToServer(new ChopBodyPacket(bodyId, bodyPart, axis.ordinal(), at, power));
        else ModNetwork.CHANNEL.sendToServer(packet(mc));
        mc.player.swing(hand);
        charging = false;
        if (tree && !branch) PlayerAnims.cutAt(cutPoint(mc));
        PlayerAnims.playLocal(chargeAnim().hit());
    }

    private static ChopPacket packet(Minecraft mc) {
        Vec3 h = mc.hitResult == null ? Vec3.atCenterOf(target) : mc.hitResult.getLocation();
        return new ChopPacket(target, index, axis.ordinal(), at, power, (float) (h.x - target.getX()), (float) (h.y - target.getY()), (float) (h.z - target.getZ()));
    }

    /** Місце, куди влучить сокира: рівно під прицілом (Fij, 26.12: «рубить трохи вище мишки») */
    private static Vec3 cutPoint(Minecraft mc) {
        AABB box = new AABB(target);
        Vec3 hit = mc.hitResult == null ? box.getCenter() : mc.hitResult.getLocation();
        return new Vec3(Math.max(box.minX, Math.min(box.maxX, hit.x)), mc.hitResult == null ? box.minY + at / 16.0 : hit.y, Math.max(box.minZ, Math.min(box.maxZ, hit.z)));
    }

    /** Перестав замахуватись без удару — сокиру опустити */
    private static void stopCharge() {
        if (charging) PlayerAnims.playLocal(PlayerAnim.NONE);
        charging = false;
    }

    /**
     * Прицілитись туди, куди дивиться гравець: що рубати, як стоїть лінія і де вона. follow — уже замахнувся: стовбур на колоду
     * (і навпаки) не міняти. false — там нема чого рубати (усе лишається, як було).
     */
    private static boolean aim(Minecraft mc, boolean follow) {
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        int[] bt = bodyTarget(mc);
        if (bt != null) {                                                  // фізичне тіло ближче — рубати його
            if (follow && tree || !(mc.level.getEntity(bt[0]) instanceof WoodBodyEntity be)) return false;
            var part = be.body.parts.get(bt[1]);
            WoodPiece p = BodyChop.pieceOf(part);
            if (p == null) return false;
            Direction f = Direction.from3DDataValue(bt[2]);
            Direction.Axis a = Chopping.chooseAxis(p, f, follow && bodyId == bt[0] ? axis : null, look, x -> BodyChop.axisWorld(be.body, x));
            a = Chopping.onlyAcross(p, f, a, a != p.grain && BodyChop.held(be.body, bt[1]), x -> BodyChop.axisWorld(be.body, x));
            if (a == null) return false;
            Vec3 hit = eye.add(look.scale(bt[3] / 1000.0));
            org.joml.Vector3d local = be.body.toLocal(new org.joml.Vector3d(hit.x, hit.y, hit.z), new org.joml.Vector3d()).sub(BodyChop.cellOf(part));
            bodyId = bt[0];
            double along = a.choose(local.x, local.y, local.z) * 16;
            int[] same = BodyChop.sameCut(be.body, bt[1], a, along);      // сусідню колоду товстого стовбура вже рубали тут
            bodyPart = same == null ? bt[1] : same[0];
            target = null;
            index = 0;
            face = f;
            axis = a;
            at = same == null ? BodyChop.lineAt(be.body, bt[1], a, along) : same[1];
            tree = branch = false;
            return true;
        }
        BlockPos pos = lookedPos(mc);
        Felling.Near near = pos == null || !Chopping.holdsAxe(mc.player) || mc.player.isShiftKeyDown() ? null : Felling.aimAt(mc.level, pos, mc.hitResult.getLocation());
        if (near != null) {
            Felling.Swing s = swingAt(mc, near);
            if (follow && !tree || s == Felling.Swing.NO || !Felling.stands(mc.player, mc.level, near.pos(), follow ? Felling.STAND_HOLD : 0)) return false;
            high = s == Felling.Swing.HIGH;
            bodyId = -1;
            target = near.pos();
            index = 0;
            face = Direction.NORTH;
            axis = Felling.cutAxis(mc.level, near.pos());
            at = near.at();
            tree = true;
            branch = axis != Direction.Axis.Y;
            return true;
        }
        if (pos == null || !Chopping.canChop(mc.level, mc.player, pos)) return false;
        List<WoodPiece> pieces = Chopping.targetPieces(mc.level, pos);
        int[] hit = pieces == null ? null : Chopping.pick(pieces, pos, eye, look);
        if (hit == null) return false;
        if (follow && tree) return false;
        WoodPiece p = pieces.get(hit[0]);
        Direction f = Direction.from3DDataValue(hit[1]);
        Direction.Axis a = Chopping.chooseAxis(p, f, follow && bodyId < 0 ? axis : null, look, Chopping::unit);
        a = Chopping.onlyAcross(p, f, a, a != p.grain && com.gigongibus.hungrycows.phys.BlockSeam.held(mc.level, pos, p), Chopping::unit);
        if (a == null) return false;
        Vec3 px = eye.subtract(pos.getX(), pos.getY(), pos.getZ()).scale(16).add(look.scale(hit[2] / 1000.0));
        int line = com.gigongibus.hungrycows.phys.BlockSeam.lineAt(mc.level, pos, p, a, a.choose(px.x, px.y, px.z));
        bodyId = -1;
        target = pos;
        index = hit[0];
        face = f;
        axis = a;
        at = line;
        tree = branch = false;
        return true;
    }

    private static WoodPiece current(Minecraft mc) {
        if (bodyId >= 0) {
            WoodBodyEntity e = body(mc);
            return e == null || bodyPart >= e.body.parts.size() ? null : BodyChop.pieceOf(e.body.parts.get(bodyPart));
        }
        if (target == null) return null;
        List<WoodPiece> pieces = Chopping.targetPieces(mc.level, target);
        return pieces == null || index >= pieces.size() ? null : pieces.get(index);
    }

    /** ↑/↓ — повернути лінію (вздовж чи впоперек); пласко — не можна; де вона стоїть — вирішує погляд */
    @SubscribeEvent
    public static void onKey(InputEvent.Key e) {
        if (!charging || tree || e.getAction() != GLFW.GLFW_PRESS || (e.getKey() != GLFW.GLFW_KEY_UP && e.getKey() != GLFW.GLFW_KEY_DOWN)) return;
        Minecraft mc = Minecraft.getInstance();
        WoodPiece p = current(mc);
        if (p == null || mc.player == null) return;
        WoodBodyEntity be = body(mc);
        if (axis == p.grain && (be != null ? BodyChop.held(be.body, bodyPart) : com.gigongibus.hungrycows.phys.BlockSeam.held(mc.level, target, p))) return;    // посеред стовбура — лише впоперек
        for (Direction.Axis a : Direction.Axis.values())
            if (a != axis && Chopping.axisFits(p, face, a, x -> be != null ? BodyChop.axisWorld(be.body, x) : Chopping.unit(x))) {
                axis = a;
                at = p.size(a) / 2;
                aim(mc, true);
                break;
            }
    }

    /**
     * Обводка гри показує один блок, а дерево — одне ціле (Fij, 26.12: «не повинно бути видно розділення блоків»): на стовбурі, гілці,
     * зарубці й на поваленому стовбурі її немає. Тримає в руці блок — лишається (щоб ставити).
     */
    @SubscribeEvent
    public static void onOutline(net.minecraftforge.client.event.RenderHighlightEvent.Block e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        BlockPos pos = e.getTarget().getBlockPos();
        if (mc.level.getBlockEntity(pos) instanceof FellingCutBlockEntity cut) { e.setCanceled(true); return; }
        if (mc.player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem) return;
        WoodPiece w = Chopping.pieceOfLog(mc.level.getBlockState(pos));
        if (w == null && mc.level.getBlockEntity(pos) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity pile && pile.pieces().size() == 1) w = pile.pieces().get(0);
        if (w == null) return;
        if (com.gigongibus.hungrycows.phys.BlockSeam.beyond(mc.level, pos, w, w.grain, 1) + com.gigongibus.hungrycows.phys.BlockSeam.beyond(mc.level, pos, w, w.grain, -1) > 0
                || Felling.isTrunk(mc.level, pos)) e.setCanceled(true);
    }

    /** Рамка розрубу: прямокутник там, де пройде лезо. На дереві, що стоїть, її немає (Fij, 26.12): рубаєш просто туди, куди дивишся */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        if (!charging || tree || away > 0 || e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        WoodPiece p = current(mc);
        if (p == null) return;
        double[] mn = { p.x, p.y, p.z }, mx = { p.x + p.sx, p.y + p.sy, p.z + p.sz };
        int a = axis.ordinal();
        mn[a] = mx[a] = p.pos(axis) + at;
        WoodBodyEntity in = body(mc);
        // товстий стовбур — одна рамка на всю товщину (Fij, 2.01)
        double[] big = in != null ? com.gigongibus.hungrycows.phys.Giant.bounds(in.body, bodyPart, axis, at) : target == null ? null : com.gigongibus.hungrycows.phys.Giant.bounds(mc.level, target, p, axis, at);
        if (big != null) {
            org.joml.Vector3d cell = in == null ? new org.joml.Vector3d() : BodyChop.cellOf(in.body.parts.get(bodyPart));
            for (int i = 0; i < 3; i++) {
                mn[i] = in == null ? big[i] : (big[i] - cell.get(i)) * 16;
                mx[i] = in == null ? big[i + 3] : (big[i + 3] - cell.get(i)) * 16;
            }
        }
        double pad = 0.15;
        for (int i = 0; i < 3; i++) if (i != a) { mn[i] -= pad; mx[i] += pad; }
        Vec3 cam = e.getCamera().getPosition();
        WoodBodyEntity be = body(mc);
        if (be != null) {                                     // рамка в системі тіла, повернута з ним
            org.joml.Vector3d cell = BodyChop.cellOf(be.body.parts.get(bodyPart));
            float pt = e.getPartialTick();
            Vec3 o = be.getPosition(pt);
            PoseStack pose = e.getPoseStack();
            pose.pushPose();
            pose.translate(o.x - cam.x, o.y - cam.y, o.z - cam.z);
            pose.mulPose(new org.joml.Quaternionf(be.prevQ).slerp(be.curQ, pt));
            AABB box = new AABB(cell.x + mn[0] / 16, cell.y + mn[1] / 16, cell.z + mn[2] / 16, cell.x + mx[0] / 16, cell.y + mx[1] / 16, cell.z + mx[2] / 16);
            MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
            LevelRenderer.renderLineBox(pose, buf.getBuffer(RenderType.lines()), box, LINE_R, LINE_G, LINE_B, LINE_A);
            buf.endBatch(RenderType.lines());
            pose.popPose();
            return;
        }
        if (target == null) return;
        AABB box = new AABB(target.getX() + mn[0] / 16, target.getY() + mn[1] / 16, target.getZ() + mn[2] / 16,
                target.getX() + mx[0] / 16, target.getY() + mx[1] / 16, target.getZ() + mx[2] / 16).move(-cam.x, -cam.y, -cam.z);
        PoseStack pose = e.getPoseStack();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        LevelRenderer.renderLineBox(pose, buf.getBuffer(RenderType.lines()), box, LINE_R, LINE_G, LINE_B, LINE_A);
        buf.endBatch(RenderType.lines());
    }

    /** Шкала сили біля прицілу (сама сила — без цифр): знизу вгору, колір від зеленого до червоного */
    public static void registerOverlay(RegisterGuiOverlaysEvent e) {
        // ТЕСТОВЕ (Fij, 28.12): вага й вологість того, на що дивишся
        e.registerAbove(VanillaGuiOverlay.CROSSHAIR.id(), "wood_weight", (gui, g, partial, w, h) -> {
            var line = com.gigongibus.hungrycows.weight.WoodInfo.shown;
            Minecraft mc = Minecraft.getInstance();
            if (!com.gigongibus.hungrycows.weight.WoodWeight.SHOW_NUMBERS || mc.options.hideGui || line.getString().isEmpty()
                    || System.nanoTime() - com.gigongibus.hungrycows.weight.WoodInfo.shownAt > 4e9) return;
            int half = mc.font.width(line) / 2, y = h / 2 + 14;
            g.fill(w / 2 - half - 3, y - 2, w / 2 + half + 3, y + 10, 0x70000000);
            g.drawString(mc.font, line, w / 2 - half, y, 0xFFE8E0D0, false);
        });
        e.registerAbove(VanillaGuiOverlay.CROSSHAIR.id(), "chop_gauge", (gui, g, partial, w, h) -> {
            if (!charging || away > 0) return;
            int x = w / 2 + BAR_DX, y = h / 2 - BAR_H / 2, fill = Math.round(power * BAR_H);
            g.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, 0xA0000000);
            int r = (int) (255 * Math.min(1, power * 2)), gr = (int) (255 * Math.min(1, 2 - power * 2));
            g.fill(x, y + BAR_H - fill, x + BAR_W, y + BAR_H, 0xFF000000 | r << 16 | gr << 8 | 0x30);
            sizes(Minecraft.getInstance(), g, x + BAR_W / 2F + 0.5F, y - 3);
        });
    }

    /** Скільки товстого стовбура ще є за шматком упоперек волокон */
    private static int thick(Minecraft mc, WoodBodyEntity be, WoodPiece p, int sign) {
        return be != null ? com.gigongibus.hungrycows.phys.Giant.beyond(be.body, bodyPart, axis, sign) : com.gigongibus.hungrycows.phys.Giant.beyond(mc.level, target, p, axis, sign);
    }

    /**
     * Над шкалою — скільки пікселів лишиться в обох шматках (Fij, 26.12): поруч — лівий і правий, один над одним — дальший і
     * ближчий, тобто так, як вони й лежать перед очима. Стовбур дерева — без цифр.
     */
    private static void sizes(Minecraft mc, net.minecraft.client.gui.GuiGraphics g, float x, int bottom) {
        WoodPiece p = tree || mc.player == null ? null : current(mc);
        if (p == null || axis == null) return;
        WoodBodyEntity be = body(mc);
        // упоперек стовбура — від краю до краю всього стовбура, а не одного блока (Fij, 26.12: «дерево — одне ціле»)
        int before = axis != p.grain ? thick(mc, be, p, -1) : be != null ? BodyChop.beyond(be.body, bodyPart, axis, -1) : com.gigongibus.hungrycows.phys.BlockSeam.beyond(mc.level, target, p, axis, -1);
        int after = axis != p.grain ? thick(mc, be, p, 1) : be != null ? BodyChop.beyond(be.body, bodyPart, axis, 1) : com.gigongibus.hungrycows.phys.BlockSeam.beyond(mc.level, target, p, axis, 1);
        int at = ChopClient.at + before, n = p.size(axis) + before + after;
        if (at <= 0 || at >= n) return;
        Vec3 dir = be != null ? BodyChop.axisWorld(be.body, axis) : Chopping.unit(axis);
        double yaw = Math.toRadians(mc.player.getYRot());
        double right = -dir.x * Math.cos(yaw) - dir.z * Math.sin(yaw), ahead = -dir.x * Math.sin(yaw) + dir.z * Math.cos(yaw);
        var font = mc.font;
        if (Math.abs(right) >= Math.abs(ahead)) {
            String l = String.valueOf(right > 0 ? at : n - at), r = String.valueOf(right > 0 ? n - at : at);
            int y = bottom - font.lineHeight, cx = Math.round(x);
            g.drawString(font, l, cx - 3 - font.width(l), y, SIZE_COLOR);
            g.fill(cx, y - 1, cx + 1, y + font.lineHeight - 1, SIZE_LINE);
            g.drawString(font, r, cx + 4, y, SIZE_COLOR);
        } else {
            String far = String.valueOf(ahead > 0 ? n - at : at), near = String.valueOf(ahead > 0 ? at : n - at);
            int y = bottom - font.lineHeight, cx = Math.round(x);
            g.drawString(font, near, cx - font.width(near) / 2, y, SIZE_COLOR);
            g.fill(cx - 6, y - 3, cx + 6, y - 2, SIZE_LINE);
            g.drawString(font, far, cx - font.width(far) / 2, y - 4 - font.lineHeight, SIZE_COLOR);
        }
    }

    /**
     * На скільки лінія розрубу повернута від погляду (градуси, довкола вертикалі): 0 — уздовж погляду, 90 — упоперек. Сокира
     * розвертається так само (Fij, 23.12: «сокира правильно не розвертається»). null — нічого не рубає.
     */
    public static Float lineTurn(float yaw) {
        Minecraft mc = Minecraft.getInstance();
        if (!charging || axis == null || tree && !branch) return null;
        WoodBodyEntity be = body(mc);
        Vec3 n = be != null ? BodyChop.axisWorld(be.body, axis) : Chopping.unit(axis);
        // слід площини на землі ⟂ n; кут від погляду до нього
        double line = Math.toDegrees(Math.atan2(n.x, -n.z)), look = Math.toDegrees(Math.atan2(Math.cos(Math.toRadians(yaw)), -Math.sin(Math.toRadians(yaw))));
        return (float) (line - look);
    }

    /** Для перевірки в грі */
    public static boolean charging() {
        return charging;
    }
}
