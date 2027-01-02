package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Покласти шматок дерева з руки (Fij, 24.12: «ідеально рівно додається — додай рандомності»; потім: «не фізичне, просто щоб різними
 * сторонами лежали»): завжди звичайною купою по сітці, а котрим боком (кора, розкол) і кінцем — як трапиться (`anySide`).
 * — просто ПКМ: лежачи вздовж погляду; навівся на шматок, що СТОЇТЬ, — новий теж стоїть;
 * — присів, на землю чи блок: стоячи;
 * — присів, на інший шматок: складає впритул до нього, так само повернутий.
 * Фізичним тілом (`WoodBodyEntity.laid`) кладе лише до ФІЗИЧНОГО шматка (косий після розрубу) і там, де купа не стане (півблок).
 */
public final class WoodPlacing {
    private WoodPlacing() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double REACH = Chopping.REACH;       // далі шматка не бачить
    public static final double GAP = 0.01, NEAT_GAP = 0.003; // щілина до того, на що клацнув: блок / шматок
    public static final double SHIFT_STEP = 0.06, SHIFT_MAX = 0.3;    // заважає сусід — спершу трохи вбік…
    public static final double RAISE_STEP = 0.0625, RAISE_MAX = 1.25; // …потім зверху на нього
    public static final double DROP_MAX = 1;                 // під шматком порожньо — опускає до стількох блоків (далі падає сам)
    public static final double SINK = 0.002;                 // на опорі лежить на стільки «втиснутим» — інакше фізика вважає, що опори немає
    public static final int NEAT_CELLS = 3;                  // рівно: стільки шматків убік і вгору від того, на який навівся…
    public static final double NEAT_REACH = 1.3;             // …і не далі стількох блоків від прицілу
    public static final double MARGIN = 0.01, SAMPLE = 0.12; // «вільно»: запас і крок точок

    /** На що навівся: брусок (середина, пів розмірів, поворот), його шматок, грань у його системі й точка */
    private record Target(WoodPileBlockEntity pile, WoodPiece piece, Vector3d c, double[] h, Quaterniond q, Direction face, Vector3d hit) {
        Vector3d normal() {
            return q.transform(new Vector3d(face.getStepX(), face.getStepY(), face.getStepZ()));
        }

        /** Котра вісь бруска дивиться вгору (0/1/2) */
        int up() {
            int best = 1;
            double b = 0;
            for (int i = 0; i < 3; i++) if (Math.abs(axis(q, i).y) > b + 1e-6) { b = Math.abs(axis(q, i).y); best = i; }
            return best;
        }

        /** Стоїть: найдовший бік угору (волокнами чи відрубана впоперек шайба на ребрі; половинка лежачої колоди — ні) */
        boolean upright() {
            Direction.Axis u = AX[up()];
            int s = piece.size(u);
            return s >= piece.sx && s >= piece.sy && s >= piece.sz && (piece.grain == u || piece.size(piece.grain) < s);
        }

        double bottom() {
            return c.y - reach(q, h, new Vector3d(0, 1, 0));
        }
    }

    private static final Direction.Axis[] AX = Direction.Axis.values();
    private static final int[] AXIS_FACE = { 2, 0, 1 };      // пара граней осі x, y, z у `faces` (низ/верх, північ/південь, захід/схід)

    /** Чи дивиться гравець на шматок (для швидкого складання в грі гравця) — точно за бруском */
    public static BlockHitResult blockUnderLook(Player p) {
        Vec3 eye = p.getEyePosition();
        BlockHitResult r = p.level().clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        return r.getType() == HitResult.Type.BLOCK ? r : null;
    }

    /** ПКМ шматком (сервер): hit — блок під прицілом або null. true — поклав (і забрав один з руки) */
    public static boolean place(Player player, ItemStack stack, BlockHitResult hit) {
        ServerLevel level = (ServerLevel) player.level();
        PhysicsWorld.of(level).freshShapes();
        WoodPiece p = WoodPieceItem.piece(stack);
        boolean neat = player.isShiftKeyDown();
        var full = com.gigongibus.hungrycows.chop.Vessel.liquid(stack);
        p.upright = full != null || p.garden != null || !neat && com.gigongibus.hungrycows.chop.Vessel.product(p);      // посудина — отвором догори
        placedIn = null;
        placedBody = null;
        Target t = target(level, player, hit);
        Vector3d at;
        if (t != null) at = neat || t.pile == null ? beside(level, player, p, t) : ontoPile(level, player, p, t);
        else if (hit == null) return false;
        else at = onGrid(level, player, p, hit, !neat);
        if (at == null) return false;
        if (p.garden != null && placedIn == null) com.gigongibus.hungrycows.chop.Garden.drop(level, BlockPos.containing(at.x, at.y, at.z), p);
        if (full != null && placedIn != null) com.gigongibus.hungrycows.chop.Vessel.put(placedIn, placed, full);
        else if (full != null && placedBody != null) com.gigongibus.hungrycows.chop.Ponds.add(placedBody, full);
        level.playSound(null, at.x, at.y, at.z, com.gigongibus.hungrycows.ModSounds.KNOCK.get(), SoundSource.BLOCKS, 1F, neat ? 0.9F : 0.8F + level.random.nextFloat() * 0.2F);
        if (!player.getAbilities().instabuild) stack.split(1);
        return true;
    }

    private static WoodPileBlockEntity placedIn;             // куди щойно поклав купою (лише сервер)
    private static WoodPiece placed;
    private static WoodBodyEntity placedBody;                // … чи фізичним тілом

    /** Шматок під прицілом: фізичний, якщо він ближче за блок, інакше — той, що в купі */
    private static Target target(ServerLevel level, Player player, BlockHitResult hit) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        double limit = hit == null ? REACH : Math.min(REACH, hit.getLocation().distanceTo(eye) + 1e-3);
        Target best = null;
        for (WoodBodyEntity e : PhysicsWorld.of(level).bodies()) {
            if (e.left() || e.isRemoved() || e.holder != null || e.body.comWorld(new Vector3d()).distance(eye.x, eye.y, eye.z) > REACH + e.body.radius) continue;
            int[] r = BodyChop.pick(e.body, eye, look, limit);
            if (r == null) continue;
            limit = r[2] / 1000.0;
            Part part = e.body.parts.get(r[0]);
            Vec3 h = eye.add(look.scale(limit));
            best = new Target(null, BodyChop.pieceOf(part), e.body.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d()),
                    new double[]{ part.hx, part.hy, part.hz }, new Quaterniond(e.body.q), Direction.from3DDataValue(r[1]), new Vector3d(h.x, h.y, h.z));
        }
        if (best != null || hit == null || !(level.getBlockEntity(hit.getBlockPos()) instanceof WoodPileBlockEntity pile) || pile.pieces().isEmpty()) return best;
        BlockPos b = hit.getBlockPos();
        int i = Chopping.pieceAt(pile.pieces(), b, hit.getLocation(), hit.getDirection());
        WoodPiece w = pile.pieces().get(i < 0 ? pile.pieces().size() - 1 : i);
        return new Target(pile, w, new Vector3d(b.getX() + (w.x + w.sx / 2.0) / 16, b.getY() + (w.y + w.sy / 2.0) / 16, b.getZ() + (w.z + w.sz / 2.0) / 16),
                new double[]{ w.sx / 32.0, w.sy / 32.0, w.sz / 32.0 }, new Quaterniond(), hit.getDirection(),
                new Vector3d(hit.getLocation().x, w.snow ? Math.min(hit.getLocation().y, b.getY() + (w.y + w.sy) / 16.0) : hit.getLocation().y, hit.getLocation().z));      // крізь сніг — на саме дерево
    }

    /** Просто ПКМ по купі: лежачи вздовж погляду (на той, що стоїть, — стоячи) — у цю клітинку, інакше туди, куди дивиться грань, чи зверху */
    private static Vector3d ontoPile(ServerLevel level, Player player, WoodPiece p, Target t) {
        BlockPos b = t.pile.getBlockPos();
        Direction.Axis along = player.getDirection().getAxis();
        if (t.face != Direction.DOWN) {
            // клітинка, де опиниться шматок упритул до точки прицілу
            BlockPos aim = BlockPos.containing(t.hit.x + t.face.getStepX() * 0.01, t.hit.y + t.face.getStepY() * 0.01, t.hit.z + t.face.getStepZ() * 0.01);
            Vector3d done = inPile(level, p, null, !t.upright(), aim, t.hit, along, t.face);
            if (done != null) return done;
        }
        // точно там не влазить — найближче вільне
        for (BlockPos cell : t.face == Direction.DOWN ? List.of(b) : List.of(b, b.relative(t.face), b.above())) {
            Vector3d done = inPile(level, p, null, !t.upright(), cell, t.hit, along, null);
            if (done != null) return done;
        }
        return null;
    }

    /** На землю чи блок, по сітці купи; купа там не стане (фізичний шматок, півблок) — так само рівно, але фізичним */
    private static Vector3d onGrid(ServerLevel level, Player player, WoodPiece p, BlockHitResult hit, boolean lying) {
        BlockPos b = hit.getBlockPos();
        boolean plant = level.getBlockState(b).canBeReplaced();
        BlockPos cell = plant ? b : b.relative(hit.getDirection());
        Direction.Axis along = player.getDirection().getAxis();
        Vector3d done = inPile(level, p, null, lying, cell, new Vector3d(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z), along, null);
        if (done != null) return done;
        // у цій клітинці вже стоїть купа й місця немає — не кладеться, як блок у блок (Fij, 2.01: другий горщик ставав фізичним і стирчав із першого)
        if (level.getBlockEntity(cell) instanceof WoodPileBlockEntity) return null;
        WoodPiece o = anySide(WoodPileBlockEntity.orientations(p, lying, along).get(0), level.random);
        double[] h = { o.sx / 32.0, o.sy / 32.0, o.sz / 32.0 };
        Quaterniond q = new Quaterniond();
        Direction f = plant ? Direction.UP : hit.getDirection();
        Vector3d c = new Vector3d(hit.getLocation().x + f.getStepX() * (h[0] + GAP), f == Direction.UP && !plant ? hit.getLocation().y + h[1] + GAP : cell.getY() + h[1] + GAP,
                hit.getLocation().z + f.getStepZ() * (h[2] + GAP));
        WoodBodyEntity e = body(level, o, c, q);
        PhysicsWorld world = PhysicsWorld.of(level);
        Vector3d free = room(world, e, c, q);
        return free == null ? null : settle(level, world, e, free, q);
    }

    /** Той самий шматок на тому самому місці, але випадковим боком і кінцем: розміри й напрям волокон ті самі, кора й розкол — де трапиться */
    public static WoodPiece anySide(WoodPiece o, RandomSource r) {
        List<WoodPiece> l = new ArrayList<>();
        for (Quaterniond t : WoodPiece.turnsNear(new Quaterniond())) {
            WoodPiece w = o.rotated(new org.joml.Matrix3d().rotation(t));
            if (w.sx == o.sx && w.sy == o.sy && w.sz == o.sz && w.grain == o.grain) l.add(w);
        }
        if (o.dug != null) return carvedUp(o, l);
        WoodPiece w = l.get(r.nextInt(l.size()));
        w.x = o.x; w.y = o.y; w.z = o.z;
        for (int i = 0; i < 3; i++) if (o.from[0] < 0 && o.from[1] < 0 && o.from[2] < 0) w.from[i] = -1;   // з руки — за корою, інакше посередині (поворот непарного зсував на піксель)
        // і малюнок БОКІВ різний: місце вздовж волокон, зсув упоперек і віддзеркалення. Торець не чіпати: кільця мають лишитись там, де були
        // в руці (Fij, 1.01, фото: «рубив рівно, в руці видно, а поставив — стало кривим»)
        int g = w.grain.ordinal(), room = WoodPiece.FULL - w.size(w.grain);
        boolean bark = w.faces[2 * AXIS_FACE[g]] == WoodPiece.BARK || w.faces[2 * AXIS_FACE[g] + 1] == WoodPiece.BARK;
        if (!bark && room >= 2) w.from[g] = r.nextInt(room + 1);
        w.flip = (byte) r.nextInt(4 * WoodPiece.SHIFTS);
        return w;
    }

    /** Вирізаний зубилом — не як трапиться, а вирізаним догори: корито догори дном чи малюнок лицем у землю нікому не потрібні */
    private static WoodPiece carvedUp(WoodPiece o, List<WoodPiece> ways) {
        WoodPiece best = o;
        for (WoodPiece w : ways) if (openTop(w) > openTop(best)) best = w;
        best.x = o.x; best.y = o.y; best.z = o.z;
        return best;
    }

    /** Скільки порожніх пікселів видно згори */
    private static int openTop(WoodPiece w) {
        int n = 0;
        for (int z = 0; z < w.sz; z++) for (int x = 0; x < w.sx; x++) for (int y = w.sy - 1; y >= 0 && !w.wood(x, y, z); y--) n++;
        return n;
    }

    /** Присів, на шматок (або просто на фізичний): впритул, так само повернутий; до купи — лише купою */
    private static Vector3d beside(ServerLevel level, Player player, WoodPiece p, Target t) {
        if (t.pile != null) {
            BlockPos b = t.pile.getBlockPos();
            Direction.Axis along = player.getDirection().getAxis();
            for (BlockPos cell : cells(t, b)) {
                Vector3d done = inPile(level, p, t.piece, false, cell, t.hit, along, null);
                if (done != null) return done;
            }
            return null;
        }
        WoodPiece o = anySide(like(p, t), level.random);
        double[] h = { o.sx / 32.0, o.sy / 32.0, o.sz / 32.0 };
        int up = t.up(), len = t.upright() ? -1 : longest(t);                // лежачі складаються збоку й зверху, а не торець до торця
        double down = axis(t.q, up).y > 0 ? -1 : 1;                         // у системі бруска: у який бік уздовж up — низ
        Vector3d local = new Quaterniond(t.q).conjugate().transform(new Vector3d(t.hit).sub(t.c));
        List<Vector3d> spots = new ArrayList<>();
        spots.add(new Vector3d());
        for (int i = 0; i < 3; i++) {
            List<Double> at = new ArrayList<>();
            if (i == len) {
                if (Math.abs(t.h[i] - h[i]) < 1e-6) at.add(0.0);
                else for (int k = 0; k == 0 || (k + 1) * h[i] <= t.h[i] + 1e-6; k++) at.add(-t.h[i] + h[i] * (2 * k + 1));
                if (Math.abs(local.get(i)) > 1e-9 && at.size() > 1) at.sort(Comparator.comparingDouble(v -> Math.abs(v - local.get(len))));
            } else if (i == up) {
                for (int k = -2; k <= NEAT_CELLS; k++) at.add(down * (t.h[i] - h[i] - k * (2 * h[i] - SINK)));   // на тому самому рівні й рядами від нього
                if (Math.abs(t.h[i] - h[i]) > 1e-6) for (int k = 0; k < NEAT_CELLS; k++) at.add(-down * (t.h[i] - SINK + h[i] + k * (2 * h[i] - SINK)));
            } else {
                for (int k = 0; k == 0 || (k + 1) * h[i] <= t.h[i] + 1e-6; k++) at.add(-t.h[i] + h[i] * (2 * k + 1));
                for (int k = 0; k < NEAT_CELLS; k++) for (int sign = -1; sign <= 1; sign += 2) at.add(sign * (t.h[i] + NEAT_GAP + h[i] + k * (2 * h[i] + NEAT_GAP)));
            }
            List<Vector3d> next = new ArrayList<>();
            for (Vector3d s : spots) for (double v : at) next.add(new Vector3d(s).setComponent(i, v));
            spots = next;
        }
        // найближче до прицілу; за довгим боком — лише якщо місць уздовж нього кілька
        if (len >= 0 && Math.abs(t.h[len] - h[len]) < 1e-6) local.setComponent(len, 0);
        spots.removeIf(s -> s.distance(local) > NEAT_REACH);
        spots.sort(Comparator.comparingDouble(s -> s.distanceSquared(local)));
        PhysicsWorld world = PhysicsWorld.of(level);
        WoodBodyEntity e = body(level, o, t.c, t.q);
        for (Vector3d s : spots) {
            Vector3d c = t.q.transform(new Vector3d(s)).add(t.c);
            if (fits(world, e, c, t.q) && world.standsFirm(e)) return lay(level, world, e, c, t.q);      // точно за сусідом, без «опускання»: ряди не розходяться
        }
        return null;
    }

    private static int longest(Target t) {
        int up = t.up(), best = -1;
        for (int i = 0; i < 3; i++) if (i != up && (best < 0 || t.piece.size(AX[i]) > t.piece.size(AX[best])
                || t.piece.size(AX[i]) == t.piece.size(AX[best]) && t.piece.grain == AX[i])) best = i;
        return best;
    }

    /** Клітинки для купи по черзі: ця; куди дивиться грань; з боків (ближчий до прицілу — першим); зверху. Лежачі не йдуть торцем до торця */
    private static List<BlockPos> cells(Target t, BlockPos b) {
        List<BlockPos> l = new ArrayList<>(List.of(b));
        Direction.Axis len = t.upright() ? null : AX[longest(t)];
        if (t.face.getAxis() != len && t.face != Direction.DOWN) l.add(b.relative(t.face));
        if (t.face != Direction.UP) for (Direction.Axis x : new Direction.Axis[]{ Direction.Axis.X, Direction.Axis.Z }) {
            if (x == len || x == t.face.getAxis()) continue;
            boolean pos = x == Direction.Axis.X ? t.hit.x > b.getX() + 0.5 : t.hit.z > b.getZ() + 0.5;
            Direction d = Direction.fromAxisAndDirection(x, pos ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
            l.add(b.relative(d));
            l.add(b.relative(d.getOpposite()));
        }
        l.add(b.above());
        return l;
    }

    /**
     * aim — грань, на яку навівся: лягає рівно туди, куди дивиться; null — у найнижче вільне місце клітинки.
     * Докласти в купу в клітинці (немає — почати нову); like — як цей шматок; немає — лежачи чи стоячи. null — не влазить */
    private static Vector3d inPile(ServerLevel level, WoodPiece p, WoodPiece like, boolean lying, BlockPos cell, Vector3d hit, Direction.Axis along, Direction aim) {
        boolean fresh = !(level.getBlockEntity(cell) instanceof WoodPileBlockEntity);
        BlockState was = level.getBlockState(cell);
        if (fresh) {
            if (!was.canBeReplaced() || !(level.getBlockEntity(cell.below()) instanceof WoodPileBlockEntity)
                    && !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)) return null;
            level.setBlock(cell, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        }
        double tx = Math.max(0, Math.min(16, (hit.x - cell.getX()) * 16)), tz = Math.max(0, Math.min(16, (hit.z - cell.getZ()) * 16));
        boolean ok = false;
        WoodPiece w = null;
        if (level.getBlockEntity(cell) instanceof WoodPileBlockEntity pile) {
            ok = aim != null ? pile.addAimed(p, lying, along, (hit.x - cell.getX()) * 16, (hit.y - cell.getY()) * 16, (hit.z - cell.getZ()) * 16, aim)
                    : like == null ? pile.add(p, lying, tx, tz, along) : pile.addLike(p, like, tx, tz, along);
            if (ok) {
                w = pile.pieces().get(pile.pieces().size() - 1);
                Vector3d c = new Vector3d(cell.getX() + (w.x + w.sx / 2.0) / 16, cell.getY() + (w.y + w.sy / 2.0) / 16, cell.getZ() + (w.z + w.sz / 2.0) / 16);
                // там уже лежить кривий шматок — у купу не можна
                WoodBodyEntity e = body(level, w, c, new Quaterniond());
                if (hitsSomeone(e) || !PhysicsWorld.of(level).freeOfBodies(e, pos(w, c, new Quaterniond()), new Quaterniond(), MARGIN, SAMPLE)) {
                    pile.pieces().remove(w);
                    if (!fresh) pile.changed();
                    ok = false;
                } else {
                    if (!p.upright) pile.pieces().set(pile.pieces().size() - 1, w = anySide(w, level.random));
                    placedIn = pile;
                    placed = w;
                    pile.changed();
                }
            }
        }
        if (!ok) {
            if (fresh) level.setBlock(cell, was, 3);
            return null;
        }
        return new Vector3d(cell.getX() + 0.5, cell.getY() + 0.5, cell.getZ() + 0.5);
    }

    /** Повернути шматок (у системі бруска t) так само, як t: той самий розмір — точно так; інший — стоячи чи лежачи, як t */
    private static WoodPiece like(WoodPiece p, Target t) {
        Direction.Axis up = AX[t.up()];
        WoodPiece same = WoodPileBlockEntity.sameWay(p, t.piece);
        if (same != null) return same;
        boolean stand = t.upright();
        Direction.Axis along = null;
        for (Direction.Axis x : AX) if (x != up && (along == null || t.piece.size(x) > t.piece.size(along) || t.piece.size(x) == t.piece.size(along) && t.piece.grain == x)) along = x;
        return WoodPileBlockEntity.orientations(p, !stand, up, along).get(0);
    }

    // ---------- геометрія ----------

    private static Vector3d axis(Quaterniond q, int i) {
        return q.transform(new Vector3d(i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0));
    }

    /** Наскільки повернутий брусок сягає від середини вздовж n */
    private static double reach(Quaterniond q, double[] h, Vector3d n) {
        double d = 0;
        for (int i = 0; i < 3; i++) d += Math.abs(axis(q, i).dot(n)) * h[i];
        return d;
    }

    private static WoodBodyEntity body(ServerLevel level, WoodPiece o, Vector3d c, Quaterniond q) {
        WoodPiece w = o.copy();
        w.x = w.y = w.z = 0;
        w.fromMove = null;
        RigidBody b = new RigidBody();
        b.parts.add(Part.piece(w, new Vector3d()));
        b.q.set(q).normalize();
        b.pos.set(pos(o, c, q));
        b.recompute();
        WoodBodyEntity e = new WoodBodyEntity(level, b, WoodBodyEntity.PIECE);
        e.laid = true;
        return e;
    }

    /** Початок тіла, щоб середина бруска була в c */
    private static Vector3d pos(WoodPiece o, Vector3d c, Quaterniond q) {
        return new Vector3d(c).sub(q.transform(new Vector3d(o.sx / 32.0, o.sy / 32.0, o.sz / 32.0)));
    }

    private static boolean fits(PhysicsWorld world, WoodBodyEntity e, Vector3d c, Quaterniond q) {
        Vector3d p = pos(e.body.parts.get(0).piece, c, q);
        if (!world.fits(e, p, q, MARGIN, SAMPLE)) return false;
        e.body.pos.set(p);
        e.body.updateWorld();
        return !hitsSomeone(e);
    }

    /** На місці гравець чи тварина (в них не кладеться) */
    private static boolean hitsSomeone(WoodBodyEntity e) {
        double[] b = e.body.aabb();
        for (var x : e.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new net.minecraft.world.phys.AABB(b[0], b[1], b[2], b[3], b[4], b[5]), l -> !l.isSpectator()))
            if (BodyCollision.overlaps(x.getBoundingBox(), e, e.body.parts.get(0), MARGIN)) return true;
        return false;
    }

    /** Найближче вільне місце: тут; трохи вбік; вище — на тому, що заважає */
    private static Vector3d room(PhysicsWorld world, WoodBodyEntity e, Vector3d c, Quaterniond q) {
        if (fits(world, e, c, q)) return c;
        for (double s = SHIFT_STEP; s <= SHIFT_MAX; s += SHIFT_STEP)
            for (int i = 0; i < 8; i++) {
                Vector3d v = new Vector3d(c).add(Math.cos(i * Math.PI / 4) * s, 0, Math.sin(i * Math.PI / 4) * s);
                if (fits(world, e, v, q)) return v;
            }
        for (double r = RAISE_STEP; r <= RAISE_MAX; r += RAISE_STEP) {
            Vector3d v = new Vector3d(c).add(0, r, 0);
            if (fits(world, e, v, q)) return v;
        }
        return null;
    }

    /** Опустити до опори й покласти */
    private static Vector3d settle(ServerLevel level, PhysicsWorld world, WoodBodyEntity e, Vector3d c, Quaterniond q) {
        Vector3d at = new Vector3d(c);
        double low = 0, step = RAISE_STEP;
        while (low < DROP_MAX && fits(world, e, new Vector3d(c).sub(0, low + step, 0), q)) low += step;
        if (low < DROP_MAX) for (int i = 0; i < 6; i++) { step /= 2; if (fits(world, e, new Vector3d(c).sub(0, low + step, 0), q)) low += step; }
        at.y = c.y - low + (low < DROP_MAX ? MARGIN - SINK : 0);
        return lay(level, world, e, at, q);
    }

    /** Покласти: лежить надійно — одразу спокійно, інакше далі вирішує фізика (падає, перехиляється) */
    private static Vector3d lay(ServerLevel level, PhysicsWorld world, WoodBodyEntity e, Vector3d at, Quaterniond q) {
        RigidBody b = e.body;
        b.q.set(q).normalize();
        b.pos.set(pos(b.parts.get(0).piece, at, q));
        b.updateWorld();
        if (world.standsFirm(e)) b.asleep = b.landed = true;
        e.setPos(b.pos.x, b.pos.y, b.pos.z);
        level.addFreshEntity(e);
        placedBody = e;
        world.clearPlants(e);
        return at;
    }
}
