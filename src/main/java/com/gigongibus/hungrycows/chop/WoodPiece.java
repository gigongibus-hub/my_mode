package com.gigongibus.hungrycows.chop;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/**
 * Шматок колоди (Fij, 18.11: «розрубка дерева»): брусок у пікселях (1/16 блока) у купі — де лежить (x, y, z), розміри
 * (sx, sy, sz) уздовж осей світу, куди йдуть волокна (grain) і яка кожна грань: кора, розкол (свіже дерево вздовж волокон)
 * чи торець (кільця). Ділиться площиною навпіл (чи як ляже лінія): обидві частини лежать на тому самому місці.
 */
public final class WoodPiece {
    public static final byte BARK = 0, SPLIT = 1, END = 2;
    public static final int FULL = 16;

    public int x, y, z, sx, sy, sz;
    public Direction.Axis grain;
    /** вид кожної грані за `Direction.get3DDataValue()`: DOWN, UP, NORTH, SOUTH, WEST, EAST */
    public final byte[] faces = new byte[6];
    /** котрі грані — розруб (біт за `get3DDataValue`): там між шматками видно щілину */
    public byte cut;
    /** засічка: скільки «сили» вже вклали в розруб, що застряг (і де саме) — наступний удар туди ж доповнює */
    public float notch;
    public int notchAxis = -1, notchAt = -1;
    /** Вид дерева (Fij, 19.11: після падіння дуба — і дубові колоди): «dark_oak» чи «oak»; від нього текстури й тріски */
    public String wood = DARK_OAK;
    public static final String DARK_OAK = "dark_oak", OAK = "oak", SPRUCE = "spruce";

    /**
     * З якого місця колоди шматок (пікс. уздовж x, y, z; −1 — вирахувати за корою). Малюнок береться звідси, а не з того, де шматок
     * лежить (Fij, 24.12: «обрубити всі сторони з корою — вона все одно проявляється, і так без кінця»: обрубана на піксель колода
     * зсувалась до краю блока, і темне кільце кори на зрізі домальовувалось знову).
     */
    public final int[] from = { -1, -1, -1 };

    /** Малюнок боків віддзеркалений: 1 — упоперек волокон, 2 — уздовж (щоб покладені з рук були різні, навіть коли кора однакова) */
    public byte flip;

    /** Прошліфовані пемзою боки (біт за `get3DDataValue()`; Fij, 26.12) — гладкі й світлі */
    public byte sanded;

    public boolean isSanded(Direction d) {
        return (sanded >> d.get3DDataValue() & 1) != 0;
    }

    public int sandedSides() {
        return Integer.bitCount(sanded & 63);
    }

    /** Прошліфувати бік: кора, якщо була, стерлась */
    public void sand(Direction d) {
        sanded |= (byte) (1 << d.get3DDataValue());
        faces[d.get3DDataValue()] = SPLIT;
    }

    /** Скільки в ньому води (Fij, 28.12); null — ще не записано: свіжий */
    public com.gigongibus.hungrycows.weight.Moist moist;

    /** Горить (Fij, 1.01; `phys/Burning`) і наскільки вже обгорів: 0 — ні, 1 — згорів; обвуглене лишається чорним і згаслим */
    public boolean lit;
    public float burn;

    /** Зруб сокирою (Fij, 25.12): низ стовбура, верх пня; null — рівний. Лише вигляд */
    public Carve carve;

    /** Тверда форма: рівний — один брусок, зі зрубом — те, що справді лишилось; {x0, y0, z0, x1, y1, z1}, пікс. */
    public java.util.List<float[]> solids() {
        java.util.List<float[]> l = carve == null ? java.util.List.of() : carve.solids(this);
        return l.isEmpty() ? java.util.List.of(new float[]{ x, y, z, x + sx, y + sy, z + sz }) : l;
    }

    public static net.minecraft.world.phys.shapes.VoxelShape shape(java.util.List<float[]> boxes) {
        var s = net.minecraft.world.phys.shapes.Shapes.empty();
        for (float[] b : boxes) s = net.minecraft.world.phys.shapes.Shapes.joinUnoptimized(s, net.minecraft.world.phys.shapes.Shapes.create(b[0] / 16, b[1] / 16, b[2] / 16, b[3] / 16, b[4] / 16, b[5] / 16),
                net.minecraft.world.phys.shapes.BooleanOp.OR);
        return s.optimize();
    }

    /** На паличці в піксель завтовшки зрубу не видно, а держак із ним гра «не впізнавала» — не шліфувався (Fij, 27.12) */
    private void dropCarve() {
        if (sx * sy * sz <= size(grain) * CARVE_THIN) carve = null;
    }

    public static final int CARVE_THIN = 1;               // переріз (пікс.²), на якому зруб уже не зберігається

    /** Місце шматка в колоді вздовж осі: є кора з одного боку — він скраю, немає ніде — посередині */
    public int origin(Direction.Axis a) {
        int i = a.ordinal(), n = size(a);
        if (from[i] >= 0) return Math.min(from[i], FULL - n);
        if (faces[Direction.fromAxisAndDirection(a, Direction.AxisDirection.NEGATIVE).get3DDataValue()] == BARK) return 0;
        if (faces[Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE).get3DDataValue()] == BARK) return FULL - n;
        return (FULL - n) / 2;
    }

    /** Чи є кора хоч на одному боці */
    public boolean anyBark() {
        for (byte f : faces) if (f == BARK) return true;
        return false;
    }

    /** На зрізі біля боку d намальоване темне кільце кори (має бути лише там, де на боці справді кора) */
    public boolean ringAt(Direction d) {
        int o = origin(d.getAxis());
        return anyBark() && (d.getAxisDirection() == Direction.AxisDirection.NEGATIVE ? o == 0 : o + size(d.getAxis()) == FULL);
    }

    public WoodPiece(int x, int y, int z, int sx, int sy, int sz, Direction.Axis grain) {
        this.x = x; this.y = y; this.z = z;
        this.sx = sx; this.sy = sy; this.sz = sz;
        this.grain = grain;
    }

    public static WoodPiece whole(Direction.Axis axis, boolean bark, boolean allSides, String wood) {
        WoodPiece p = whole(axis, bark, allSides);
        p.wood = wood;
        return p;
    }

    /** Ванільний блок цього виду: колода, обтесана колода (для трісок і заготовки) */
    public static net.minecraft.world.level.block.Block block(String wood, boolean stripped) {
        var b = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(
                new net.minecraft.resources.ResourceLocation("minecraft", (stripped ? "stripped_" : "") + wood + "_log"));
        return b == null || b == net.minecraft.world.level.block.Blocks.AIR ? net.minecraft.world.level.block.Blocks.DARK_OAK_LOG : b;
    }

    /** Ціла колода (блок) з волокнами вздовж axis; bark — кора на боках, stripped — обтесана, wood — кора всюди */
    public static WoodPiece whole(Direction.Axis axis, boolean bark, boolean allSides) {
        WoodPiece p = new WoodPiece(0, 0, 0, FULL, FULL, FULL, axis);
        for (Direction d : Direction.values()) {
            byte side = bark ? BARK : SPLIT;
            p.faces[d.get3DDataValue()] = d.getAxis() == axis && !allSides ? END : side;
        }
        return p;
    }

    public int size(Direction.Axis a) {
        return a == Direction.Axis.X ? sx : a == Direction.Axis.Y ? sy : sz;
    }

    public int pos(Direction.Axis a) {
        return a == Direction.Axis.X ? x : a == Direction.Axis.Y ? y : z;
    }

    private void set(Direction.Axis a, int pos, int size) {
        switch (a) {
            case X -> { x = pos; sx = size; }
            case Y -> { y = pos; sy = size; }
            default -> { z = pos; sz = size; }
        }
    }

    public int volume() {
        return sx * sy * sz;
    }

    /** Частка цілої колоди (1 — ціла, ½ — половинка, …) */
    public float fraction() {
        return volume() / (float) (FULL * FULL * FULL);
    }

    /** Зверху лежить сніг (`phys/SnowOnWood`). Зберігає купа чи тіло, у предмет не переходить */
    public boolean snow;

    public WoodPiece copy() {
        WoodPiece p = new WoodPiece(x, y, z, sx, sy, sz, grain);
        System.arraycopy(faces, 0, p.faces, 0, 6);
        System.arraycopy(from, 0, p.from, 0, 3);
        p.cut = cut;
        p.notch = notch; p.notchAxis = notchAxis; p.notchAt = notchAt;
        p.wood = wood;
        p.moist = moist;
        p.burn = burn;
        p.lit = lit;
        p.flip = flip;
        p.sanded = sanded;
        p.carve = carve;
        p.snow = snow;
        p.fromMove = fromMove; p.fromTurn = fromTurn; p.fromTick = fromTick; p.fromNanos = fromNanos;
        return p;
    }

    /** Площа розрубу площиною, перпендикулярною до axis (пікс.²) */
    public int cutArea(Direction.Axis axis) {
        int a = 1;
        for (Direction.Axis o : Direction.Axis.values()) if (o != axis) a *= size(o);
        return a;
    }

    /**
     * Розрубати площиною, перпендикулярною до axis, на відстані at від початку шматка (1…розмір−1); lost — скільки пікселів
     * з кожного боку розрубу відлітає трісками (кривий удар). Повертає дві частини (або null, якщо не ділиться). Нова грань —
     * торець, якщо рубали впоперек волокон, інакше розкол.
     */
    public WoodPiece[] split(Direction.Axis axis, int at, int lost) {
        int n = size(axis), p0 = pos(axis);
        if (at < 1 || at > n - 1) return null;
        int la = Math.max(1, at - lost), lb = Math.max(1, n - at - lost);
        WoodPiece a = copy(), b = copy();
        for (Direction.Axis o : Direction.Axis.values()) a.from[o.ordinal()] = b.from[o.ordinal()] = origin(o);
        b.from[axis.ordinal()] += n - lb;
        a.set(axis, p0, la);
        b.set(axis, p0 + n - lb, lb);
        if (carve != null) {
            a.carve = carve.part(axis, n, 0, la);
            b.carve = carve.part(axis, n, n - lb, lb);
            a.dropCarve();
            b.dropCarve();
        }
        byte cut = axis == grain ? END : SPLIT;
        Direction pos = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        a.faces[pos.get3DDataValue()] = cut;
        b.faces[pos.getOpposite().get3DDataValue()] = cut;
        a.cut |= (byte) (1 << pos.get3DDataValue());
        b.cut |= (byte) (1 << pos.getOpposite().get3DDataValue());
        a.sanded &= (byte) ~(1 << pos.get3DDataValue());                 // свіжий розруб — знову шорсткий
        b.sanded &= (byte) ~(1 << pos.getOpposite().get3DDataValue());
        a.notch = b.notch = 0;
        a.fromMove = b.fromMove = null;
        a.notchAxis = b.notchAxis = a.notchAt = b.notchAt = -1;
        return new WoodPiece[]{ a, b };
    }

    /**
     * Повернути шматок (для купи): perm — котра вісь світу стає новою x, y, z (перестановка 0/1/2). Грані переносяться разом з
     * осями. Положення лишається 0, 0, 0 — купа сама кладе.
     */
    public WoodPiece reoriented(int[] perm) {
        Direction.Axis[] ax = Direction.Axis.values();
        int[] s = { sx, sy, sz };
        WoodPiece p = new WoodPiece(0, 0, 0, s[perm[0]], s[perm[1]], s[perm[2]], ax[indexOf(perm, grain.ordinal())]);
        p.wood = wood;
        p.moist = moist;
        p.burn = burn;
        p.lit = lit;
        p.flip = flip;
        if (carve != null) {
            int[] r = new int[9];
            for (int i = 0; i < 3; i++) r[i * 3 + perm[i]] = 1;
            p.carve = carve.turned(r);
        }
        for (int newAxis = 0; newAxis < 3; newAxis++) {
            Direction.Axis from = ax[perm[newAxis]], to = ax[newAxis];
            p.from[newAxis] = this.from[perm[newAxis]];
            for (Direction.AxisDirection sign : Direction.AxisDirection.values()) {
                int ti = Direction.fromAxisAndDirection(to, sign).get3DDataValue(), fi = Direction.fromAxisAndDirection(from, sign).get3DDataValue();
                p.faces[ti] = faces[fi];
                if ((cut >> fi & 1) != 0) p.cut |= (byte) (1 << ti);
                if ((sanded >> fi & 1) != 0) p.sanded |= (byte) (1 << ti);
            }
        }
        return p;
    }

    /**
     * Єдиний поворот для предмета: волокна вгору, ширший бік уздовж x, а з усіх поворотів і віддзеркалень — той, де грані йдуть у
     * найменшому порядку. Кора СПРАВЖНЯ (Fij, 23.12: «обрубити кору — вона з'являється на іншому шару»): нової не домальовує.
     */
    public WoodPiece canonical() {
        WoodPiece up = grain == Direction.Axis.Y ? this : reoriented(grain == Direction.Axis.X ? new int[]{ 1, 0, 2 } : new int[]{ 0, 2, 1 });
        WoodPiece best = null;
        for (int[] perm : new int[][]{ { 0, 1, 2 }, { 2, 1, 0 } }) {
            WoodPiece o = up.reoriented(perm);
            if (o.sx < o.sz) continue;
            for (int mirror = 0; mirror < 8; mirror++) {
                WoodPiece m = o.copy();
                for (int a = 0; a < 3; a++) if ((mirror >> a & 1) != 0) {
                    m.faces[2 * a] = o.faces[2 * a + 1]; m.faces[2 * a + 1] = o.faces[2 * a];
                    int two = 3 << 2 * a, v = m.sanded & two;
                    m.sanded = (byte) (m.sanded & ~two | (v << 1 | v >> 1) & two);
                }
                if (carve != null) m.carve = o.carve.turned((mirror & 1) != 0 ? -1 : 1, 0, 0, 0, (mirror & 2) != 0 ? -1 : 1, 0, 0, 0, (mirror & 4) != 0 ? -1 : 1);
                if (best == null || java.util.Arrays.compare(m.faces, best.faces) < 0) best = m;
            }
        }
        best.x = best.y = best.z = 0;
        java.util.Arrays.fill(best.from, -1);                    // у стосі — лише за корою
        best.flip = 0;
        best.notch = 0;
        best.lit = false;
        best.notchAxis = best.notchAt = -1;
        best.markCuts();
        return best;
    }

    /** Чорний край — на всіх гранях-розколах */
    private void markCuts() {
        cut = 0;
        for (int f = 0; f < 6; f++) if (faces[f] == SPLIT) cut |= (byte) (1 << f);
    }

    /** Вигляд граней одним числом (по 2 біти на грань) */
    public int look() {
        int c = 0;
        for (int f = 0; f < 6; f++) c |= (faces[f] & 3) << 2 * f;
        return c;
    }

    /** Той самий шматок з іншим виглядом граней */
    public WoodPiece withLook(int look) {
        WoodPiece p = copy();
        for (int f = 0; f < 6; f++) p.faces[f] = (byte) (look >> 2 * f & 3);
        p.markCuts();
        return p;
    }

    /** Скільки граней з корою в такому вигляді */
    public static int barkSides(int look) {
        int n = 0;
        for (int f = 0; f < 6; f++) if ((look >> 2 * f & 3) == BARK) n++;
        return n;
    }

    /** Складаються в один стос (обидва — у єдиному повороті): дерево й розмір; нерозколоті вздовж — ще й обтесана чи з корою */
    public boolean stacksWith(WoodPiece o) {
        return sx == o.sx && sy == o.sy && sz == o.sz && wood.equals(o.wood) && java.util.Objects.equals(carve, o.carve) && sandedSides() == o.sandedSides()
                && Math.round(burn * 4) == Math.round(o.burn * 4)
                && (sx < FULL || sz < FULL || barkSides(look()) > 0 == barkSides(o.look()) > 0);
    }

    /** Повернути справжнім поворотом (осі в осі): кожна грань переїжджає туди, куди повернувся її бік */
    public WoodPiece rotated(org.joml.Matrix3d r) {
        Direction.Axis[] ax = Direction.Axis.values();
        int[] n = new int[3];
        Direction.Axis g = grain;
        WoodPiece p = new WoodPiece(0, 0, 0, 1, 1, 1, grain);
        for (Direction d : Direction.values()) {
            org.joml.Vector3d v = r.transform(new org.joml.Vector3d(d.getStepX(), d.getStepY(), d.getStepZ()));
            Direction to = Direction.getNearest(v.x, v.y, v.z);
            n[to.getAxis().ordinal()] = size(d.getAxis());
            if (d.getAxis() == grain) g = to.getAxis();
            // був нижнім боком і лишився нижнім — місце те саме; перевернувся — рахується з іншого краю
            if (d.getAxisDirection() == Direction.AxisDirection.NEGATIVE)
                p.from[to.getAxis().ordinal()] = to.getAxisDirection() == d.getAxisDirection() ? origin(d.getAxis()) : FULL - size(d.getAxis()) - origin(d.getAxis());
            int ti = to.get3DDataValue(), fi = d.get3DDataValue();
            p.faces[ti] = faces[fi];
            if ((cut >> fi & 1) != 0) p.cut |= (byte) (1 << ti);
            if ((sanded >> fi & 1) != 0) p.sanded |= (byte) (1 << ti);
        }
        for (int i = 0; i < 3; i++) p.set(ax[i], 0, n[i]);
        p.grain = g;
        p.wood = wood;
        p.moist = moist;
        p.burn = burn;
        p.lit = lit;
        p.flip = flip;
        if (carve != null) {
            int[] m = new int[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) m[i * 3 + j] = (int) Math.round(r.get(j, i));
            p.carve = carve.turned(m);
        }
        return p;
    }

    /** Усі 24 повороти «осі в осі», найближчі до q — першими */
    public static java.util.List<org.joml.Quaterniond> turnsNear(org.joml.Quaterniondc q) {
        java.util.List<org.joml.Quaterniond> all = new java.util.ArrayList<>();
        double h = Math.PI / 2;
        for (int spin = 0; spin < 4; spin++)
            for (int side = 0; side < 6; side++) {
                org.joml.Quaterniond t = side < 4 ? new org.joml.Quaterniond().rotateX(side * h) : new org.joml.Quaterniond().rotateZ(side == 4 ? h : -h);
                all.add(t.mul(new org.joml.Quaterniond().rotateY(spin * h)));
            }
        all.sort(java.util.Comparator.comparingDouble(t -> -Math.abs(t.x * q.x() + t.y * q.y() + t.z * q.z() + t.w * q.w())));
        return all;
    }

    // ---------- плавно лягає на місце (Fij, 23.12: «різко розвертається») ----------
    /** звідки приїхав: зсув середини (блоки) і поворот відносно того, як лежить; null — лежить давно. Не зберігається */
    public org.joml.Vector3f fromMove;
    public org.joml.Quaternionf fromTurn;
    public long fromTick;                 // час гри, коли ліг
    public long fromNanos;                // у гравця: коли почав показувати

    public void saveArrival(CompoundTag t) {
        if (fromMove == null) return;
        net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
        for (float v : new float[]{ fromMove.x, fromMove.y, fromMove.z, fromTurn.x, fromTurn.y, fromTurn.z, fromTurn.w }) l.add(net.minecraft.nbt.FloatTag.valueOf(v));
        t.put("From", l);
        t.putLong("FromTick", fromTick);
    }

    public void loadArrival(CompoundTag t) {
        net.minecraft.nbt.ListTag l = t.getList("From", net.minecraft.nbt.Tag.TAG_FLOAT);
        if (l.size() != 7) return;
        fromMove = new org.joml.Vector3f(l.getFloat(0), l.getFloat(1), l.getFloat(2));
        fromTurn = new org.joml.Quaternionf(l.getFloat(3), l.getFloat(4), l.getFloat(5), l.getFloat(6));
        fromTick = t.getLong("FromTick");
        fromNanos = System.nanoTime();
    }

    private static int indexOf(int[] perm, int v) {
        for (int i = 0; i < 3; i++) if (perm[i] == v) return i;
        return 0;
    }

    public boolean contains(double px, double py, double pz, double eps) {
        return px >= x - eps && px <= x + sx + eps && py >= y - eps && py <= y + sy + eps && pz >= z - eps && pz <= z + sz + eps;
    }

    // ---------- збереження (і в предметі) ----------
    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putIntArray("Box", new int[]{ x, y, z, sx, sy, sz });
        t.putString("Grain", grain.getName());
        t.putByteArray("Faces", faces.clone());
        if (cut != 0) t.putByte("Cut", cut);
        if (flip != 0) t.putByte("Flip", flip);
        if (sanded != 0) t.putByte("Sanded", sanded);
        if (from[0] >= 0 || from[1] >= 0 || from[2] >= 0) t.putIntArray("Origin", from.clone());
        if (carve != null) t.put("Carve", carve.save());
        if (notch > 0) { t.putFloat("Notch", notch); t.putInt("NotchAxis", notchAxis); t.putInt("NotchAt", notchAt); }
        if (moist != null) t.put("Moist", moist.save());
        if (burn > 0) t.putFloat("Burn", burn);
        if (lit) t.putBoolean("Lit", true);
        if (!DARK_OAK.equals(wood)) t.putString("Wood", wood);     // старі шматки — темний дуб
        return t;
    }

    public static WoodPiece load(CompoundTag t) {
        int[] b = t.getIntArray("Box");
        if (b.length < 6) b = new int[]{ 0, 0, 0, FULL, FULL, FULL };
        Direction.Axis g = Direction.Axis.byName(t.getString("Grain"));
        WoodPiece p = new WoodPiece(b[0], b[1], b[2], b[3], b[4], b[5], g == null ? Direction.Axis.Y : g);
        byte[] f = t.getByteArray("Faces");
        if (f.length == 6) System.arraycopy(f, 0, p.faces, 0, 6);
        p.cut = t.getByte("Cut");
        p.flip = t.getByte("Flip");
        p.sanded = t.getByte("Sanded");
        int[] o = t.getIntArray("Origin");
        if (o.length == 3) System.arraycopy(o, 0, p.from, 0, 3);
        if (t.contains("Carve")) p.carve = Carve.load(t.getCompound("Carve"));
        p.dropCarve();                                                    // держаки, вирубані раніше
        p.notch = t.getFloat("Notch");
        p.notchAxis = t.contains("NotchAxis") ? t.getInt("NotchAxis") : -1;
        p.notchAt = t.contains("NotchAt") ? t.getInt("NotchAt") : -1;
        if (t.contains("Moist")) p.moist = com.gigongibus.hungrycows.weight.Moist.load(t.getCompound("Moist"));
        p.burn = t.getFloat("Burn");
        p.lit = t.getBoolean("Lit");
        if (t.contains("Wood")) p.wood = t.getString("Wood");
        return p;
    }

    /** Те саме, що лежить у предметі: без місця в купі й засічки (щоб однакові шматки складались у стос) */
    public CompoundTag itemTag() {
        WoodPiece p = copy();
        p.x = p.y = p.z = 0;
        p.notch = 0; p.notchAxis = p.notchAt = -1;
        p.lit = false;
        return p.save();
    }
}
