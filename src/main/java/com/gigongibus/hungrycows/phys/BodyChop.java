package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * РОЗРУБКА ФІЗИЧНОГО ДЕРЕВА (Fij, 21.11: «фізичне дерево не можна розрубити»; «рубається фізичним»). Та сама розрубка, що й на
 * колоді (`Chopping.chopPieces`: шкала, рамка, засічка, рівно/засильно), але колода чи шматок — частина тіла, повернута як завгодно:
 * рамка й осі — у системі тіла. Після удару тіло складається наново: розрубану частину замінюють дві половинки (застрягла — та
 * сама з засічкою), і що вже ні з чим не з'єднане, стає окремим тілом (розрубав стовбур упоперек — дві частини дерева; розколов
 * окрему колоду вздовж — дві половинки). Половинки трохи розходяться.
 */
public final class BodyChop {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double APART_SPEED = 0.25;     // відрубане відходить на 0,25 бл./с …
    public static final double APART_PER_POWER = 0.35; // … + 0,35 за повну шкалу (важке — повільніше: швидкість ÷ √маси)

    // Fij (25.12): «на зрубаному дереві не можна зробити рівно блок» — лінія не ставала на стик двох колод
    // Fij (26.12): «рубати де завгодно» — до стику лінія вже не липне (було 2 пікс.): він такий самий піксель, як інші, а де рубати, видно з цифр
    public static final double SEAM_SNAP = 0.5;
    public static final double SEAM_WIDE = 1.6;        // розруб по стику роз'єднує все, що переходить через цю площину ближче 1,6 бл. (і гілку навскіс)

    // Fij (1.01, фото): «блок чомусь здвинувся вперед» — товстий стовбур рубається по колоді, і кожну перерубували трохи в іншому місці
    public static final double SAME_CUT = 1;           // сусідню колоду вже почали чи перерубали ближче блока — лінія стає рівно туди ж

    private BodyChop() {}

    /** Сусідню колоду того самого товстого стовбура вже рубали поруч (coord — піксель у клітинці частини i): {частина, де на ній лінія} або null */
    public static int[] sameCut(RigidBody b, int i, Direction.Axis axis, double coord) {
        WoodPiece w = pieceOf(b.parts.get(i));
        if (w == null || axis != w.grain || !WholeLogs.full(w, axis)) return null;
        int a = axis.ordinal(), u = (a + 1) % 3, v = (a + 2) % 3;
        Part p = b.parts.get(i);
        double here = p.c(a) - p.h(a) + (coord - w.pos(axis)) / 16, best = SAME_CUT, plane = Double.NaN;
        for (Part o : b.parts) {
            WoodPiece n = o == p || o.leaf || o.piece == null ? null : pieceOf(o);
            if (n == null || !WholeLogs.full(n, axis)) continue;
            double du = Math.abs(o.c(u) - p.c(u)), dv = Math.abs(o.c(v) - p.c(v));
            if (Math.max(du, dv) < 0.98 || Math.max(du, dv) > 1.02 || Math.min(du, dv) > 0.02 && Math.min(du, dv) < 0.98) continue;
            double[] at = { Double.NaN, Double.NaN };
            if (n.notch > 0 && n.notchAxis == a) at[0] = o.c(a) - o.h(a) + n.notchAt / 16.0;
            if (WholeLogs.cut(n, axis, 1)) for (Part q : b.parts)        // перерубана, а далі та сама колода ще лежить — не кінець стовбура
                if (q != o && !q.gone && !q.leaf && Math.abs(q.c(u) - o.c(u)) < 0.02 && Math.abs(q.c(v) - o.c(v)) < 0.02 && Math.abs(q.c(a) - q.h(a) - o.c(a) - o.h(a)) < 0.02) at[1] = o.c(a) + o.h(a);
            for (double x : at) if (Math.abs(x - here) < best) { best = Math.abs(x - here); plane = x; }
        }
        if (Double.isNaN(plane)) return null;
        for (int k = 0; k < b.parts.size(); k++) {                       // на якій колоді цього ряду це місце
            Part q = b.parts.get(k);
            WoodPiece n = pieceOf(q);
            if (n == null || !WholeLogs.full(n, axis) || Math.abs(q.c(u) - p.c(u)) > 0.02 || Math.abs(q.c(v) - p.c(v)) > 0.02) continue;
            int at = (int) Math.round((plane - q.c(a) + q.h(a)) * 16), len = n.size(axis);
            if (at > 0 && at < len) return new int[]{ k, at };
            if (k == i && at == 0 && seam(b, k, a, -1) || k == i && at == len && seam(b, k, a, 1)) return new int[]{ k, at };
        }
        return null;
    }

    /** Чи торкається частини i інша колода з боку sign уздовж axis (0 — X, 1 — Y, 2 — Z) */
    static boolean seam(RigidBody b, int i, int axis, int sign) {
        Part p = b.parts.get(i);
        for (Part o : b.parts) {
            if (o == p || o.gone || o.leaf || Math.abs((o.c(axis) - p.c(axis)) * sign - o.h(axis) - p.h(axis)) > 0.02) continue;
            boolean over = true;
            for (int a = 0; a < 3; a++) if (a != axis && Math.abs(o.c(a) - p.c(a)) > o.h(a) + p.h(a) - 0.02) over = false;
            if (over && !RigidBody.severed(p, o)) return true;              // уже перерубаний стик — не стик
        }
        return false;
    }

    /** Скільки пікселів стовбура ще йде за частиною i у бік sign (див. `BlockSeam.beyond`) */
    public static int beyond(RigidBody b, int i, Direction.Axis axis, int sign) {
        int a = axis.ordinal(), u = (a + 1) % 3, v = (a + 2) % 3;
        double sum = 0;
        Part p = b.parts.get(i);
        for (boolean more = true; more; ) {
            more = false;
            WoodPiece w = pieceOf(p);
            if (!WholeLogs.full(w, axis) || WholeLogs.cut(w, axis, sign)) break;
            for (Part o : b.parts) {
                WoodPiece n = o == p ? null : pieceOf(o);
                if (n == null || !WholeLogs.full(n, axis) || WholeLogs.cut(n, axis, -sign) || Math.abs((o.c(a) - p.c(a)) * sign - o.h(a) - p.h(a)) > 0.02
                        || Math.abs(o.c(u) - p.c(u)) > 0.02 || Math.abs(o.c(v) - p.c(v)) > 0.02) continue;
                sum += o.h(a) * 32;
                p = o;
                more = true;
                break;
            }
        }
        return (int) Math.round(sum);
    }

    /** Колода — частина довшого фізичного стовбура (див. `BlockSeam.held`) */
    public static boolean held(RigidBody b, int i) {
        Direction.Axis grain = pieceOf(b.parts.get(i)).grain;
        return beyond(b, i, grain, -1) > 0 || beyond(b, i, grain, 1) > 0;
    }

    /** Де лінія на частині тіла: як на колоді (`Chopping.lineAt`), а біля стику з сусідньою колодою — рівно на стику (0 або вся довжина) */
    public static int lineAt(RigidBody b, int i, Direction.Axis axis, double coord) {
        WoodPiece w = pieceOf(b.parts.get(i));
        int n = w.size(axis);
        double d = coord - w.pos(axis), snap = Math.min(SEAM_SNAP, n / 4.0);
        if (d <= snap && seam(b, i, axis.ordinal(), -1)) return 0;
        if (d >= n - snap && seam(b, i, axis.ordinal(), 1)) return n;
        return Chopping.lineAt(w, axis, coord);
    }

    /** Той самий стик — за місцем, з якої б із двох колод у нього не влучив */
    static int seamKey(Part p, int a, int sign) {
        return java.util.Objects.hash(a, Math.round((p.c(a) + sign * p.h(a)) * 16), Math.round(p.c((a + 1) % 3) * 4), Math.round(p.c((a + 2) % 3) * 4));
    }

    /** Недорубаний стик поруч — рубаємо далі його (див. `BlockSeam.stay`) */
    private static int stay(WoodBodyEntity e, int i, WoodPiece w, Direction.Axis axis, int at) {
        int n = w.size(axis), a = axis.ordinal();
        if (e.seamForce <= 0 || axis != w.grain || n < 4 * Chopping.NOTCH_SNAP) return at;
        Part p = e.body.parts.get(i);
        if (at <= Chopping.NOTCH_SNAP && e.seamKey == seamKey(p, a, -1) && seam(e.body, i, a, -1)) return 0;
        if (at >= n - Chopping.NOTCH_SNAP && e.seamKey == seamKey(p, a, 1) && seam(e.body, i, a, 1)) return n;
        return at;
    }

    /** Розруб рівно по стику: колоди лишаються цілими блоками, стовбур роз'єднується. Слабкі удари в той самий стик додаються */
    private static Chopping.Result chopSeam(ServerLevel level, WoodBodyEntity e, int index, WoodPiece w, Direction.Axis axis, int at, float power) {
        int a = axis.ordinal(), sign = at == 0 ? -1 : 1;
        if (!seam(e.body, index, a, sign)) return Chopping.Result.NONE;
        Part p = e.body.parts.get(index);
        double plane = p.c(a) + sign * p.h(a);
        int key = seamKey(p, a, sign);
        float force = power + (e.seamKey == key ? e.seamForce : 0), need = Chopping.need(w, axis);
        if (force < need) {
            e.seamKey = key;
            e.seamForce = force;
            return Chopping.Result.STUCK;
        }
        Vector3d mid = new Vector3d(p.c);
        mid.setComponent(a, plane);
        through(e.body, mid, axis);
        rebuild(level, e, -1, List.of(), mid, axis, power, false);
        return Chopping.Result.CLEAN;
    }

    /** Розруб по стику йде крізь увесь товстий стовбур: сусідня колода, зсунута відносно цієї, ділиться на тій самій площині, а не стирчить */
    static void through(RigidBody b, Vector3d plane, Direction.Axis axis) {
        int a = axis.ordinal(), u = (a + 1) % 3, v = (a + 2) % 3;
        for (Part q : List.copyOf(b.parts)) {
            WoodPiece n = pieceOf(q);
            if (n == null || n.carve != null || !WholeLogs.full(n, axis) || Math.abs(q.c(u) - plane.get(u)) > SEAM_WIDE || Math.abs(q.c(v) - plane.get(v)) > SEAM_WIDE) continue;
            int at = (int) Math.round((plane.get(a) - q.c(a) + q.h(a)) * 16);
            if (at <= 0 || at >= n.size(axis)) continue;
            Vector3d cell = cellOf(q);
            n = n.copy();
            n.moist = q.moist();
            b.parts.remove(q);
            for (WoodPiece half : n.split(axis, at, 0)) b.parts.add(Part.piece(half, cell));
        }
    }

    /** Частину тіла можна рубати: колода (не листя) чи шматок */
    public static WoodPiece pieceOf(Part p) {
        if (p == null || p.gone || p.leaf) return null;
        if (p.kind == Part.PIECE) return p.piece;
        WoodPiece w = p.state == null ? null : Chopping.pieceOfLog(p.state);
        if (w != null) { w.moist = p.moist; w.lit = p.lit(); if (p.heart != 0) w.heart(p.heart); }
        return w;
    }

    /** Нижній кут клітинки (у системі тіла), у якій лежить шматок частини (пікселі шматка — від нього) */
    public static Vector3d cellOf(Part p) {
        WoodPiece w = pieceOf(p);
        if (w == null || p.kind == Part.BLOCK) return new Vector3d(p.c).sub(0.5, 0.5, 0.5);
        return new Vector3d(p.c).sub((w.x + w.sx / 2.0) / 16, (w.y + w.sy / 2.0) / 16, (w.z + w.sz / 2.0) / 16);
    }

    /**
     * Куди дивиться гравець на тілі: {частина, грань (Direction у системі тіла), відстань ×1000 (бл.)} або null. Промінь — у систему тіла.
     */
    public static int[] pick(RigidBody b, Vec3 eye, Vec3 look, double reach) {
        Vector3d o = b.toLocal(new Vector3d(eye.x, eye.y, eye.z), new Vector3d());
        Vector3d d = b.rot.transformTranspose(new Vector3d(look.x, look.y, look.z));
        double best = reach;
        int[] res = null;
        for (int i = 0; i < b.parts.size(); i++) {
            Part p = b.parts.get(i);
            WoodPiece w = pieceOf(p);
            if (w == null) continue;
            Vector3d cell = cellOf(p);
            double[] mn = { cell.x + w.x / 16.0, cell.y + w.y / 16.0, cell.z + w.z / 16.0 };
            double[] mx = { mn[0] + w.sx / 16.0, mn[1] + w.sy / 16.0, mn[2] + w.sz / 16.0 };
            double[] oo = { o.x, o.y, o.z }, dd = { d.x, d.y, d.z };
            double tmin = 0, tmax = reach;
            int axis = -1;
            boolean ok = true;
            for (int a = 0; a < 3 && ok; a++) {
                if (Math.abs(dd[a]) < 1e-9) { if (oo[a] < mn[a] || oo[a] > mx[a]) ok = false; continue; }
                double t1 = (mn[a] - oo[a]) / dd[a], t2 = (mx[a] - oo[a]) / dd[a];
                if (t1 > t2) { double t = t1; t1 = t2; t2 = t; }
                if (t1 > tmin) { tmin = t1; axis = a; }
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) ok = false;
            }
            if (!ok || axis < 0 || tmin >= best) continue;
            best = tmin;
            Direction face = Direction.fromAxisAndDirection(Direction.Axis.values()[axis],
                    dd[axis] > 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
            res = new int[]{ i, face.get3DDataValue(), (int) (tmin * 1000) };
        }
        return res;
    }

    /** Куди вісь тіла дивиться у світі */
    public static Vec3 axisWorld(RigidBody b, Direction.Axis a) {
        Vec3 u = Chopping.unit(a);
        Vector3d w = b.rot.transform(new Vector3d(u.x, u.y, u.z));
        return new Vec3(w.x, w.y, w.z);
    }

    /** Удар гравця по частині тіла (з пакета) */
    public static Chopping.Result chop(ServerLevel level, Player player, WoodBodyEntity e, int index, Direction.Axis axis, int at, float power) {
        if (e == null || e.isRemoved() || !Chopping.holdsAxe(player) || player.isShiftKeyDown()) return Chopping.Result.NONE;
        if (com.gigongibus.hungrycows.fell.AxeStuck.is(player)) { com.gigongibus.hungrycows.fell.AxeStuck.tug(player); return Chopping.Result.STUCK; }
        e.air();
        RigidBody b = e.body;
        if (index < 0 || index >= b.parts.size()) return Chopping.Result.NONE;
        Part target = b.parts.get(index);
        WoodPiece w = pieceOf(target);
        if (w == null) return Chopping.Result.NONE;
        if (Chopping.flat(axisWorld(b, axis)) && !(axis == w.grain && held(b, index))) return Chopping.Result.NONE;      // пласко не рубається (Fij, 23.12)
        Vector3d cell = cellOf(target);
        Vector3d mid = b.toWorld(cell.x + (w.x + w.sx / 2.0) / 16, cell.y + (w.y + w.sy / 2.0) / 16, cell.z + (w.z + w.sz / 2.0) / 16, new Vector3d());
        if (player.getEyePosition().distanceToSqr(mid.x, mid.y, mid.z) > Chopping.REACH * Chopping.REACH) return Chopping.Result.NONE;
        if (axis != w.grain && held(b, index)) return Chopping.Result.NONE;      // посеред стовбура — лише впоперек
        power = Math.max(0, Math.min(1, power));
        at = stay(e, index, w, axis, at);
        Chopping.Result big = Giant.chop(level, e, index, w, axis, at, power);        // товстий стовбур — усі чверті однією лінією (Fij, 2.01)
        if (big != null) {
            if (big != Chopping.Result.NONE) Chopping.effects(level, new Vec3(mid.x, mid.y, mid.z), w.wood, big, player);
            return big;
        }
        if (at == 0 || at == w.size(axis)) {
            Chopping.Result s = chopSeam(level, e, index, w, axis, at, power);
            if (s != Chopping.Result.NONE) Chopping.effects(level, new Vec3(mid.x, mid.y, mid.z), w.wood, s, player);
            return s;
        }
        List<WoodPiece> work = new ArrayList<>();
        work.add(w.copy());
        Chopping.Result r = Chopping.chopPieces(work, 0, axis, at, power, level.random);
        if (r == Chopping.Result.NONE) return r;
        rebuild(level, e, index, work, cell, axis, power, r == Chopping.Result.HARD);
        Chopping.effects(level, new Vec3(mid.x, mid.y, mid.z), w.wood, r, player);
        return r;
    }

    /**
     * Зубилом вирізано на частині index (Fij, 1.01): лишився один шматок у тих самих межах — тіло те саме, міняється лише ця частина (щоудару складати дерево
     * наново й будити його — воно б здригалось). Розпалось чи стало меншим — наново, як після сокири.
     */
    public static void carved(ServerLevel level, WoodBodyEntity e, int index, List<WoodPiece> left, Direction.Axis axis) {
        Part was = e.body.parts.get(index);
        WoodPiece w = pieceOf(was);
        Vector3d cell = cellOf(was);
        if (left.size() != 1 || left.get(0).volume() != w.volume()) {
            if (left.isEmpty() && e.body.parts.stream().filter(p -> !p.gone && !p.leaf).count() == 1) { Tether.reattach(level, e, List.of()); if (e.ropeHorse != null) Rope.untie(e, null); e.discard(); return; }
            rebuild(level, e, index, left, cell, axis, 0, false);
            return;
        }
        carved(e, java.util.Map.of(index, left.get(0)));
    }

    /** Кілька частин дерева вирізано одним ударом; межі кожної ті самі */
    public static void carved(WoodBodyEntity e, java.util.Map<Integer, WoodPiece> now) {
        replace(e, now);
        java.util.Map<Integer, net.minecraft.nbt.CompoundTag> tags = new java.util.HashMap<>();
        now.forEach((i, w) -> tags.put(i, w.save()));
        com.gigongibus.hungrycows.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.TRACKING_ENTITY.with(() -> e),
                new com.gigongibus.hungrycows.chop.Chiseling.BodyPiece(e.getId(), tags));
    }

    /** Замінити частини шматками на тих самих місцях (сервер і гра гравця) */
    public static void replace(WoodBodyEntity e, java.util.Map<Integer, WoodPiece> now) {
        now.forEach((i, w) -> {
            if (i < 0 || i >= e.body.parts.size()) return;
            Part was = e.body.parts.get(i), p = Part.piece(w, cellOf(was));
            p.snow = was.snow;
            p.gone = was.gone;
            e.body.parts.set(i, p);
        });
        e.body.recompute();
        e.clientMesh = e.clientLight = null;
    }

    /** Частини, що міцно тримаються за частину i (гранню, не розруб), крім skip */
    public static List<Integer> attached(RigidBody b, int i, boolean[] skip) {
        List<Integer> l = new ArrayList<>();
        Part p = b.parts.get(i);
        for (int k = 0; k < b.parts.size(); k++) {
            Part o = b.parts.get(k);
            if (k == i || skip[k] || o.gone || o.leaf) continue;
            int over = 0;
            boolean apart = false;
            for (int a = 0; a < 3; a++) {
                double gap = Math.abs(p.c(a) - o.c(a)) - p.h(a) - o.h(a);
                if (gap > 0.02) apart = true; else if (gap < -0.02) over++;
            }
            if (!apart && over > 1 && !RigidBody.severed(p, o)) l.add(k);
        }
        return l;
    }

    /**
     * Тіло наново: частина index → шматки work (у тій самій клітинці); що розпалось — окремими тілами. Старе тіло зникає (гравцям
     * нове приходить звичайною появою — так усі бачать нові частини). index −1 — розруб по стику колод: cell — точка на ньому.
     */
    public static void rebuild(ServerLevel level, WoodBodyEntity e, int index, List<WoodPiece> work, Vector3d cell, Direction.Axis axis,
                        float power, boolean hard) {
        rebuild(level, e, index, work, cell, axis, power, hard, index < 0 ? BlockSeam.PART_SPEED : 0);
    }

    /** seam — швидкість, з якою відходить відділене по стику (index −1) */
    static void rebuild(ServerLevel level, WoodBodyEntity e, int index, List<WoodPiece> work, Vector3d cell, Direction.Axis axis,
                        float power, boolean hard, double seam) {
        RigidBody old = e.body;
        old.updateWorld();
        if (e.ropeHorse != null) Rope.untie(e, null);                         // мотузку перерубано
        Vector3d oldCom = old.comWorld(new Vector3d());
        // усі частини підряд; половинки — в кінці (їхні номери знаємо)
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < old.parts.size(); i++) if (i != index && !old.parts.get(i).gone) parts.add(old.parts.get(i).copy());
        int first = parts.size();
        for (WoodPiece wp : work) parts.add(Part.piece(wp, cell));
        // хто з ким тримається: тимчасове тіло з усіма частинами (граф стиків), без стику між самими половинками
        RigidBody all = new RigidBody();
        all.parts.addAll(parts);
        all.pos.set(old.pos);
        all.q.set(old.q);
        all.recompute();
        int n = parts.size();
        int[] comp = new int[n];
        for (int i = 0; i < n; i++) comp[i] = i;
        for (int k = 0; k < all.ea.length; k++) {
            int a = all.ea[k], c = all.eb[k];
            if (a >= first && c >= first) continue;                          // розрубані половинки одна одну не тримають
            if (index >= 0 && c >= first && other(parts, a, c, first, axis.ordinal())) continue;      // гілка — на тій половинці, до якої прилягає більше
            if (index < 0 && crosses(parts.get(a), parts.get(c), cell, axis.ordinal())) continue;     // стик перерубано
            union(comp, a, c);
        }
        for (int i = 0; i < n; i++) if (parts.get(i).leaf && all.owner.length > i && all.owner[i] != i) union(comp, i, all.owner[i]);
        // групи → тіла
        java.util.Map<Integer, List<Integer>> groups = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(find(comp, i), k -> new ArrayList<>()).add(i);
        Vector3d axisW = old.rot.transform(new Vector3d(axis == Direction.Axis.X ? 1 : 0, axis == Direction.Axis.Y ? 1 : 0, axis == Direction.Axis.Z ? 1 : 0));
        double half = index < 0 ? 0 : 0.5;
        Vector3d cutW = old.toWorld(cell.x + half, cell.y + half, cell.z + half, new Vector3d());
        boolean apart = groups.size() > 1;
        List<WoodBodyEntity> fresh = new ArrayList<>();
        for (List<Integer> g : groups.values()) {
            boolean solid = false;
            for (int i : g) if (!parts.get(i).leaf) { solid = true; break; }
            if (!solid) continue;                                                // саме листя — осипалось
            RigidBody nb = new RigidBody();
            boolean logs = false;
            for (int i : g) {
                Part p = parts.get(i);
                nb.parts.add(p);
                if (p.kind == Part.BLOCK && !p.leaf) logs = true;
            }
            if (apart && !old.hinged && WholeLogs.join(nb)) {                    // стовбур — одне ціле: половинки сусідніх колод стають цілою (Fij, 26.12)
                logs = false;
                for (Part p : nb.parts) if (p.kind == Part.BLOCK && !p.leaf) logs = true;
            }
            nb.pos.set(old.pos);
            nb.q.set(old.q);
            nb.w.set(old.w);
            nb.recompute();
            Vector3d nc = nb.comWorld(new Vector3d());
            nb.v.set(old.v).add(new Vector3d(old.w).cross(new Vector3d(nc).sub(oldCom)));
            // Fij (25.12): рубав дерево, поки воно падає, — воно забувало, що хилиться, і застрягало на пні
            nb.landed = old.landed;
            nb.keepStump(old);
            if (old.hinged) {
                if (nb.mass > all.mass * 0.5 && holds(nb, old.anchor)) nb.keepHinge(old);
                else if (nb.w.dot(old.axis) < com.gigongibus.hungrycows.fell.Felling.COLLAPSE_SPIN)   // відрубав від пня — далі падає в той самий бік
                    nb.w.set(old.axis).mul(com.gigongibus.hungrycows.fell.Felling.COLLAPSE_SPIN);
            }
            if (apart && nb.mass < all.mass * Chopping.STAY_RATIO / (1 + Chopping.STAY_RATIO)) {                                                       // відходить від площини розрубу (значно важча частина — ні)
                double side = Math.signum(new Vector3d(nc).sub(cutW).dot(axisW));
                double speed = (APART_SPEED + APART_PER_POWER * power) * (hard ? Chopping.SPLIT_HARD : 1) / Math.sqrt(Math.max(1, nb.mass));
                nb.v.fma(index < 0 ? side * seam : side * speed, axisW);     // по стику — щоб щілину було видно
                nb.v.y += Chopping.SPLIT_UP * 0.5;
            }
            WoodBodyEntity ne = new WoodBodyEntity(level, nb, logs ? WoodBodyEntity.TREE : WoodBodyEntity.PIECE);
            ne.laid = e.laid;
            ne.moved = e.moved;
            ne.parted = e.parted || index < 0;
            level.addFreshEntity(ne);
            fresh.add(ne);
        }
        if (index < 0) fresh.stream().max(java.util.Comparator.comparingDouble(f -> f.body.mass)).ifPresent(f -> f.parted = e.parted);
        com.gigongibus.hungrycows.chop.Ponds.share(old, fresh.stream().map(f -> f.body).toList());      // вода — в ту частину, де її порожнина
        Tether.reattach(level, e, fresh);                                    // нитки — на ту частину, де був вузол
        e.discard();
    }

    /** Гілка a збоку торкається кількох половинок: чи прилягає вона до іншої, ніж c, більше */
    private static boolean other(List<Part> parts, int a, int c, int first, int axis) {
        Part p = parts.get(a);
        double mine = along(p, parts.get(c), axis);
        for (int i = first; i < parts.size(); i++) {
            double o = i == c ? 0 : along(p, parts.get(i), axis);
            if (o > mine + 1e-6 || o > 0 && Math.abs(o - mine) <= 1e-6 && i < c) return true;
        }
        return false;
    }

    private static double along(Part p, Part o, int axis) {
        for (int x = 0; x < 3; x++) if (Math.abs(p.c(x) - o.c(x)) - p.h(x) - o.h(x) > 0.02) return -1;
        return Math.min(p.c(axis) + p.h(axis), o.c(axis) + o.h(axis)) - Math.max(p.c(axis) - p.h(axis), o.c(axis) - o.h(axis));
    }

    /** Чи лишився в тілі низ стовбура, на якому воно хилиться */
    private static boolean holds(RigidBody b, Vector3d anchor) {
        for (Part p : b.parts) if (!p.gone && !p.leaf && p.contains(anchor.x, anchor.y, anchor.z, 0.1)) return true;
        return false;
    }

    /** Чи тримаються частини через площину стику (cut — точка на ній) поруч з місцем розрубу */
    private static boolean crosses(Part p, Part o, Vector3d cut, int axis) {
        double c = cut.get(axis);
        if ((p.c(axis) - c) * (o.c(axis) - c) >= 0) return false;
        for (int a = 0; a < 3; a++) if (a != axis && Math.min(Math.abs(p.c(a) - cut.get(a)), Math.abs(o.c(a) - cut.get(a))) > SEAM_WIDE) return false;
        return true;
    }

    private static int find(int[] c, int i) {
        while (c[i] != i) { c[i] = c[c[i]]; i = c[i]; }
        return i;
    }

    private static void union(int[] c, int a, int b) {
        c[find(c, a)] = find(c, b);
    }
}
