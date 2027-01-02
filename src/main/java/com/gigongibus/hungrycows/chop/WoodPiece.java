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

    /**
     * Бік d — середина більшого дерева: там до шматка прилягає (чи прилягала) решта того самого стовбура, тож видно свіже дерево, а не кору (Fij, 1.01).
     * Той самий біт, що й у прошліфованого: шліфують лише палички в піксель завтовшки
     */
    public boolean inside(Direction d) {
        return isSanded(d) && (sx > 1 ? 1 : 0) + (sy > 1 ? 1 : 0) + (sz > 1 ? 1 : 0) > 1;
    }

    /**
     * Чверть товстого стовбура 2×2 (Fij, 2.01: «щоб були не 4 різні стовпи, а один великий»): у котрі боки від неї серцевина (біт за `get3DDataValue()`, по
     * одному на кожну вісь упоперек волокон); 0 — звичайна колода. Кільця на торці — з великого малюнка 32×32, кори з цих боків немає.
     */
    public byte heart;

    /** Позначити чвертю велетня */
    public WoodPiece heart(int mask) {
        heart = (byte) mask;
        for (int f = 0; f < 6; f++) if ((mask >> f & 1) != 0) faces[f] = SPLIT;
        return this;
    }

    public boolean heartTo(Direction d) { return (heart >> d.get3DDataValue() & 1) != 0; }

    /** Де шматок починається у великому перерізі 32×32 вздовж осі a (пікс.) */
    public int inBig(Direction.Axis a) {
        return origin(a) + (heartTo(Direction.fromAxisAndDirection(a, Direction.AxisDirection.NEGATIVE)) ? FULL : 0);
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

    /** Зруб сокирою (Fij, 25.12): низ стовбура, верх пня; null — рівний. Лише вигляд */
    public Carve carve;

    /** Земля й рослини в ямках (`Garden`, незмінне); null — немає */
    public Garden garden;

    /** Той самий шматок без землі */
    public WoodPiece bare() { WoodPiece p = copy(); p.garden = null; return p; }

    /** Кладеться отвором догори (`Vessel`): ставить той, хто кладе; не зберігається */
    public boolean upright;

    /** Вирізане зубилом (Fij, 1.01); null — нічого */
    public Dig dug;

    /** Рівний брусок: ні зрубу сокирою, ні вирізаного зубилом */
    public boolean plain() { return carve == null && dug == null; }

    private boolean[] grid;                              // де дерево є — для зрубу й вирізаного, з якими пораховано
    private Dig woodDug;
    private Carve woodCarve;

    /** Чи є дерево в «пікселі» (від нижнього кута шматка): не вирізане зубилом і не зрубане сокирою */
    public boolean wood(int px, int py, int pz) {
        if (px < 0 || py < 0 || pz < 0 || px >= sx || py >= sy || pz >= sz) return false;
        if (plain()) return true;
        if (grid == null || woodDug != dug || woodCarve != carve || grid.length != volume()) {
            boolean[] w = new boolean[volume()];
            for (int y1 = 0; y1 < sy; y1++) for (int z1 = 0; z1 < sz; z1++) for (int x1 = 0; x1 < sx; x1++)
                w[Dig.at(sx, sz, x1, y1, z1)] = (dug == null || !dug.gone(x1, y1, z1)) && (carve == null || carve.has(x1 + 0.5F - sx / 2F, y1 + 0.5F - sy / 2F, z1 + 0.5F - sz / 2F));
            grid = w;
            woodDug = dug;
            woodCarve = carve;
        }
        return grid[Dig.at(sx, sz, px, py, pz)];
    }

    /** Котрі боки пікселя зрізано навскіс (`Dig.slant`); 0 — рівний */
    public int slant(int px, int py, int pz) { return dug == null ? 0 : dug.slant(px, py, pz); }

    /** Чи бік d цього пікселя відкритий, хоч наполовину: сусіда немає або його зрізано навскіс якраз тут */
    public boolean open(int px, int py, int pz, Direction d) {
        int a = px + d.getStepX(), b = py + d.getStepY(), c = pz + d.getStepZ();
        if (!wood(a, b, c)) return true;
        int m = slant(a, b, c);
        if (m == 0) return false;
        if ((m >> d.getOpposite().get3DDataValue() & 1) != 0) return true;
        return (m & 3 << (d.get3DDataValue() & 6)) == 0 && slant(px, py, pz) != m;      // торець трикутника: закритий лише таким самим
    }

    /** Чи тримається піксель за сусідній з боку d (обидва є): дерево до дерева, а не ребром */
    public boolean joined(int px, int py, int pz, Direction d) {
        int a = px + d.getStepX(), b = py + d.getStepY(), c = pz + d.getStepZ(), i = d.get3DDataValue();
        if (!wood(px, py, pz) || !wood(a, b, c)) return false;
        int m = slant(px, py, pz), n = slant(a, b, c);
        if (m == 0 && n == 0) return true;
        if ((m >> i & 1) != 0 || (n >> (i ^ 1) & 1) != 0) return false;
        int across = 3 << (i & 6);
        return (m & across) != 0 || (n & across) != 0 || m == 0 || n == 0 || ((m & 21) << 1 | m >> 1 & 21) != n;      // протилежні половинки торкаються лише ребром
    }

    private java.util.List<float[]> dugBoxes;            // тверда форма вирізаного, від нижнього кута шматка
    private Dig boxesDug;
    private Carve boxesCarve;

    /** Тверда форма вирізаного зубилом: бруски рівно по пікселях; виходить забагато (дуже дрібна різьба) — грубіше */
    private java.util.List<float[]> dugBoxes() {
        if (dugBoxes == null || boxesDug != dug || boxesCarve != carve) {
            java.util.List<float[]> l = null;
            for (int step = 1; step <= 4 && (l == null || l.size() > MAX_BOXES); step *= 2) l = boxes(step);
            dugBoxes = l;
            boxesDug = dug;
            boxesCarve = carve;
        }
        return dugBoxes;
    }

    public static final int MAX_BOXES = 40;              // більше брусків в одному шматку — груба форма (кубики 2, потім 4 пікс.)

    /** Тверда форма землі в ямках (у пікселях блока) */
    java.util.List<float[]> soils() {
        java.util.List<float[]> l = null, out = new java.util.ArrayList<>();
        for (int step = 1; step <= 4 && (l == null || l.size() > MAX_BOXES); step *= 2) l = boxes(step, garden::soil);
        for (float[] b : l) out.add(new float[]{ x + b[0], y + b[1], z + b[2], x + b[3], y + b[4], z + b[5] });
        return out;
    }

    private interface Cells { boolean at(int x, int y, int z); }

    private java.util.List<float[]> boxes(int step) { return boxes(step, this::wood); }

    private java.util.List<float[]> boxes(int step, Cells in) {
        int nx = (sx + step - 1) / step, ny = (sy + step - 1) / step, nz = (sz + step - 1) / step;
        boolean[] f = new boolean[nx * ny * nz];
        for (int y1 = 0; y1 < sy; y1++) for (int z1 = 0; z1 < sz; z1++) for (int x1 = 0; x1 < sx; x1++) if (in.at(x1, y1, z1)) f[Dig.at(nx, nz, x1 / step, y1 / step, z1 / step)] = true;
        java.util.List<float[]> out = new java.util.ArrayList<>();
        for (int y1 = 0; y1 < ny; y1++) for (int z1 = 0; z1 < nz; z1++) for (int x1 = 0; x1 < nx; x1++) {
            if (!f[Dig.at(nx, nz, x1, y1, z1)]) continue;
            int a = 1, b = 1, c = 1;                     // найдовший ряд, тоді вшир, тоді вгору
            while (x1 + a < nx && f[Dig.at(nx, nz, x1 + a, y1, z1)]) a++;
            while (z1 + b < nz && full(f, nx, nz, x1, y1, z1 + b, a, 1, 1)) b++;
            while (y1 + c < ny && full(f, nx, nz, x1, y1 + c, z1, a, 1, b)) c++;
            for (int j = y1; j < y1 + c; j++) for (int k = z1; k < z1 + b; k++) for (int i = x1; i < x1 + a; i++) f[Dig.at(nx, nz, i, j, k)] = false;
            out.add(new float[]{ x1 * step, y1 * step, z1 * step, Math.min(sx, (x1 + a) * step), Math.min(sy, (y1 + c) * step), Math.min(sz, (z1 + b) * step) });
        }
        return out;
    }

    private static boolean full(boolean[] f, int nx, int nz, int x0, int y0, int z0, int a, int c, int b) {
        for (int j = y0; j < y0 + c; j++) for (int k = z0; k < z0 + b; k++) for (int i = x0; i < x0 + a; i++) if (!f[Dig.at(nx, nz, i, j, k)]) return false;
        return true;
    }

    /** Тверда форма: рівний — один брусок, зі зрубом — те, що справді лишилось; {x0, y0, z0, x1, y1, z1}, пікс. */
    public java.util.List<float[]> solids() {
        if (dug != null) {
            java.util.List<float[]> l = new java.util.ArrayList<>();
            for (float[] b : dugBoxes()) l.add(new float[]{ x + b[0], y + b[1], z + b[2], x + b[3], y + b[4], z + b[5] });
            if (!l.isEmpty()) return l;
        }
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

    /** На скільки пікселів зсунуто малюнок БОКІВ упоперек волокон (уздовж осі a): лише де кори немає й лише в межах картинки */
    public int shift(Direction.Axis a) {
        int o = origin(a);
        if (flip < 4 || a == grain || faces[Direction.fromAxisAndDirection(a, Direction.AxisDirection.NEGATIVE).get3DDataValue()] == BARK
                || faces[Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE).get3DDataValue()] == BARK) return 0;
        return Math.max(-o, Math.min(FULL - size(a) - o, (flip >> 2) - SHIFTS / 2));
    }

    public static final int SHIFTS = 16;                  // скільки різних зсувів малюнка боків (у `flip` над двома бітами віддзеркалення)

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
        return volume() * (dug == null ? 1 : dug.left()) / (FULL * FULL * FULL);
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
        p.lit = lit;
        p.flip = flip;
        p.sanded = sanded;
        p.heart = heart;
        p.carve = carve;
        p.dug = dug;
        p.garden = garden;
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
        if (dug != null) {
            int i = axis.ordinal(), off = n - lb;
            a.dug = dug.part(0, 0, 0, a.sx, a.sy, a.sz);
            b.dug = dug.part(i == 0 ? off : 0, i == 1 ? off : 0, i == 2 ? off : 0, b.sx, b.sy, b.sz);
        }
        byte cut = axis == grain ? END : SPLIT;
        Direction pos = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        a.faces[pos.get3DDataValue()] = cut;
        b.faces[pos.getOpposite().get3DDataValue()] = cut;
        a.cut |= (byte) (1 << pos.get3DDataValue());
        b.cut |= (byte) (1 << pos.getOpposite().get3DDataValue());
        a.sanded &= (byte) ~(1 << pos.get3DDataValue());                 // свіжий розруб — знову шорсткий
        b.sanded &= (byte) ~(1 << pos.getOpposite().get3DDataValue());
        a.garden = b.garden = null;
        a.notch = b.notch = 0;
        a.fromMove = b.fromMove = null;
        a.notchAxis = b.notchAxis = a.notchAt = b.notchAt = -1;
        a = a.tight();
        b = b.tight();
        for (WoodPiece p : new WoodPiece[]{ a, b }) if (size(Direction.Axis.X) * size(Direction.Axis.Y) * size(Direction.Axis.Z) > FULL && p.volume() <= FULL) p.sanded = 0;   // з середини стовбура — ще не шліфоване
        return new WoodPiece[]{ a, b };
    }

    // ---------- вирізане зубилом ----------

    public static final int CHIP = 8;                    // відрізане з усіх боків, не більше стількох пікселів, — стружка, більше — окремий шматок

    /** Лишити тільки частину бруска (x0, y0, z0 — від його нижнього кута); зрізані боки — свіже дерево чи торець */
    private WoodPiece crop(int[] lo, int[] hi) {
        WoodPiece p = copy();
        for (Direction.Axis o : Direction.Axis.values()) {
            int i = o.ordinal(), n = size(o), len = hi[i] - lo[i];
            if (len == n) continue;
            p.from[i] = origin(o) + lo[i];
            p.set(o, pos(o) + lo[i], len);
            if (p.carve != null) p.carve = p.carve.part(o, n, lo[i], len);
            for (Direction.AxisDirection s : Direction.AxisDirection.values()) {
                if (s == Direction.AxisDirection.NEGATIVE ? lo[i] == 0 : hi[i] == n) continue;
                int f = Direction.fromAxisAndDirection(o, s).get3DDataValue();
                p.faces[f] = o == grain ? END : SPLIT;
                p.sanded &= (byte) ~(1 << f);
                p.cut &= (byte) ~(1 << f);
            }
            p.notch = 0;
            p.notchAxis = p.notchAt = -1;
        }
        if (dug != null) p.dug = dug.part(lo[0], lo[1], lo[2], p.sx, p.sy, p.sz);
        p.dropCarve();
        return p;
    }

    /** Зістругав цілий бік — шматок просто став меншим */
    WoodPiece tight() {
        if (dug == null) return this;
        int[] lo = { sx, sy, sz }, hi = new int[3];
        for (int y1 = 0; y1 < sy; y1++) for (int z1 = 0; z1 < sz; z1++) for (int x1 = 0; x1 < sx; x1++) if (!dug.gone(x1, y1, z1)) {
            lo[0] = Math.min(lo[0], x1); lo[1] = Math.min(lo[1], y1); lo[2] = Math.min(lo[2], z1);
            hi[0] = Math.max(hi[0], x1 + 1); hi[1] = Math.max(hi[1], y1 + 1); hi[2] = Math.max(hi[2], z1 + 1);
        }
        return hi[0] == 0 || lo[0] == 0 && lo[1] == 0 && lo[2] == 0 && hi[0] == sx && hi[1] == sy && hi[2] == sz ? this : crop(lo, hi);
    }

    /**
     * Вибрати зубилом ці «пікселі» (від нижнього кута шматка). Що лишилось: один шматок; кілька — якщо прорізав наскрізь (крихти відпадають); порожньо —
     * зрізав усе.
     */
    public java.util.List<WoodPiece> carved(java.util.List<int[]> cells) { return carved(cells, 0); }

    /** …slant ≠ 0 — не вибрати, а зрізати навскіс з цих боків */
    public java.util.List<WoodPiece> carved(java.util.List<int[]> cells, int slant) { return carved(cells, slant, false); }

    /** …whole — шматок є частиною більшого дерева: лишається на своєму місці, навіть коли з нього вибрано цілий бік */
    public java.util.List<WoodPiece> carved(java.util.List<int[]> cells, int slant, boolean whole) {
        WoodPiece all = copy();
        all.dug = Dig.with(dug, sx, sy, sz, cells, slant);
        all.snow = false;
        int n = volume();
        int[] part = new int[n];
        java.util.List<Integer> size = new java.util.ArrayList<>();
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        for (int y1 = 0; y1 < sy; y1++) for (int z1 = 0; z1 < sz; z1++) for (int x1 = 0; x1 < sx; x1++) {
            if (part[Dig.at(sx, sz, x1, y1, z1)] != 0 || !all.wood(x1, y1, z1)) continue;
            int id = size.size() + 1, k = 0;
            part[Dig.at(sx, sz, x1, y1, z1)] = id;
            q.add(new int[]{ x1, y1, z1 });
            while (!q.isEmpty()) {
                int[] c = q.poll();
                k++;
                for (Direction d : Direction.values()) {
                    int a = c[0] + d.getStepX(), e = c[1] + d.getStepY(), f = c[2] + d.getStepZ();
                    if (!all.joined(c[0], c[1], c[2], d) || part[Dig.at(sx, sz, a, e, f)] != 0) continue;
                    part[Dig.at(sx, sz, a, e, f)] = id;
                    q.add(new int[]{ a, e, f });
                }
            }
            size.add(k);
        }
        java.util.List<WoodPiece> out = new java.util.ArrayList<>();
        int big = 0;
        for (int i = 1; i < size.size(); i++) if (size.get(i) > size.get(big)) big = i;
        for (int i = 0; i < size.size(); i++) {
            if (i != big && size.get(i) <= CHIP) continue;
            java.util.BitSet g = new java.util.BitSet();
            for (int c = 0; c < n; c++) if (part[c] != 0 && part[c] != i + 1) g.set(c);      // зрубане сокирою вирізаним не рахуємо — інакше край став би східцями
            WoodPiece p = all.copy();
            if (!g.isEmpty()) p.dug = all.dug == null ? Dig.of(sx, sy, sz, g, java.util.stream.IntStream.empty()) : all.dug.without(g);
            out.add(p);
        }
        if (!whole || out.size() != 1) out.replaceAll(WoodPiece::tight);
        if (out.size() != 1 || out.get(0).volume() != n) for (WoodPiece p : out) p.garden = null;      // розпалось чи стало меншим — земля висиплеться
        return out;
    }

    /**
     * Куди дивиться гравець на самому дереві (не на бруску): промінь у пікселях клітинки (o — око, d — напрям). {x, y, z від нижнього кута шматка, грань,
     * відстань × 1000} або null
     */
    public int[] hit(double[] o, double[] d, double reach) {
        double t0 = 0, t1 = reach;
        int face = -1;
        int[] s = { sx, sy, sz }, at = { x, y, z };
        for (int a = 0; a < 3; a++) {
            if (Math.abs(d[a]) < 1e-9) { if (o[a] < at[a] || o[a] > at[a] + s[a]) return null; continue; }
            double in = ((d[a] > 0 ? at[a] : at[a] + s[a]) - o[a]) / d[a], out = ((d[a] > 0 ? at[a] + s[a] : at[a]) - o[a]) / d[a];
            if (in > t0) { t0 = in; face = a; }
            t1 = Math.min(t1, out);
        }
        if (t0 > t1) return null;
        int[] c = new int[3];
        for (int a = 0; a < 3; a++) c[a] = Math.max(0, Math.min(s[a] - 1, (int) Math.floor(o[a] + d[a] * (t0 + 1e-6) - at[a])));
        for (double t = t0; t <= t1; ) {
            int m = face >= 0 ? slant(c[0], c[1], c[2]) : 0;
            if (m != 0 && wood(c[0], c[1], c[2])) {      // половинка: де промінь увійшов і вийшов — у порожньому боці чи в дереві
                double end = t1, s0 = -1, s1 = -1;
                for (int a = 0; a < 3; a++) if (Math.abs(d[a]) >= 1e-9) end = Math.min(end, (at[a] + c[a] + (d[a] > 0 ? 1 : 0) - o[a]) / d[a]);
                Direction side = null;
                for (Direction f : Direction.values()) if ((m >> f.get3DDataValue() & 1) != 0) {
                    int a = f.getAxis().ordinal(), sg = f.getAxisDirection().getStep();
                    s0 += sg * (2 * (o[a] + d[a] * t - at[a] - c[a]) - 1) / 2 + 0.5;
                    s1 += sg * (2 * (o[a] + d[a] * end - at[a] - c[a]) - 1) / 2 + 0.5;
                    if (open(c[0], c[1], c[2], f) && (side == null || d[a] * sg < d[side.getAxis().ordinal()] * side.getAxisDirection().getStep())) side = f;
                }
                if (s0 > 1e-6 && s1 < 0)
                    return new int[]{ c[0], c[1], c[2], side != null ? side.get3DDataValue() : Direction.fromAxisAndDirection(Direction.Axis.values()[face],
                            d[face] > 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE).get3DDataValue(), (int) ((t + (end - t) * s0 / (s0 - s1)) * 1000) };
                if (s0 > 1e-6) m = -1;                   // пройшов повз дерево
            }
            if (face >= 0 && m >= 0 && wood(c[0], c[1], c[2]))
                return new int[]{ c[0], c[1], c[2], Direction.fromAxisAndDirection(Direction.Axis.values()[face],
                        d[face] > 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE).get3DDataValue(), (int) (t * 1000) };
            double next = Double.MAX_VALUE;
            for (int a = 0; a < 3; a++) {
                if (Math.abs(d[a]) < 1e-9) continue;
                double n = (at[a] + c[a] + (d[a] > 0 ? 1 : 0) - o[a]) / d[a];
                if (n < next) { next = n; face = a; }
            }
            c[face] += d[face] > 0 ? 1 : -1;
            if (c[face] < 0 || c[face] >= s[face]) return null;
            t = next;
        }
        return null;
    }

    /** Віддзеркалити вздовж осі (разом із корою, зрубом і вирізаним) */
    private WoodPiece mirror(int axis) {
        WoodPiece p = bare();
        int a = Direction.fromAxisAndDirection(Direction.Axis.values()[axis], Direction.AxisDirection.NEGATIVE).get3DDataValue(), b = a ^ 1;
        p.faces[a] = faces[b];
        p.faces[b] = faces[a];
        p.cut = swap(cut, a, b);
        p.sanded = swap(sanded, a, b);
        p.heart = swap(heart, a, b);
        if (from[axis] >= 0) p.from[axis] = FULL - size(Direction.Axis.values()[axis]) - from[axis];
        int[] r = { 1, 0, 0, 0, 1, 0, 0, 0, 1 };
        r[axis * 4] = -1;
        if (carve != null) p.carve = carve.turned(r);
        if (dug != null) p.dug = dug.turned(r);
        return p;
    }

    private static byte swap(byte v, int a, int b) { return (byte) (v & ~(1 << a | 1 << b) | (v >> a & 1) << b | (v >> b & 1) << a); }

    /** `canonical` для вирізаного: лише справжні повороти — у дзеркалі вирізаний малюнок став би іншим */
    private WoodPiece canonicalDug() {
        WoodPiece up = grain == Direction.Axis.Y ? this : reoriented(grain == Direction.Axis.X ? new int[]{ 1, 0, 2 } : new int[]{ 0, 2, 1 }), best = null;
        for (int[] perm : new int[][]{ { 0, 1, 2 }, { 2, 1, 0 } }) {
            WoodPiece o = up.reoriented(perm);
            if (o.sx < o.sz) continue;
            for (int m = 0; m < 8; m++) {
                if (Integer.bitCount(m) % 2 != 0) continue;
                WoodPiece w = o;
                for (int a = 0; a < 3; a++) if ((m >> a & 1) != 0) w = w.mirror(a);
                int c = best == null ? -1 : java.util.Arrays.compare(w.faces, best.faces);
                if (c < 0 || c == 0 && w.dug.compare(best.dug) < 0) best = w.copy();
            }
        }
        return best;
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
                if ((heart >> fi & 1) != 0) p.heart |= (byte) (1 << ti);
            }
        }
        if (dug != null) {
            int[] r = new int[9];
            for (int i = 0; i < 3; i++) r[i * 3 + perm[i]] = 1;
            p.dug = dug.turned(r);
            // перестановка двох осей — віддзеркалення, а не поворот: вирізаний малюнок вийшов би навпаки
            if (((perm[0] > perm[1] ? 1 : 0) + (perm[0] > perm[2] ? 1 : 0) + (perm[1] > perm[2] ? 1 : 0)) % 2 == 1) p = p.mirror(0);
        }
        return p;
    }

    /**
     * Єдиний поворот для предмета: волокна вгору, ширший бік уздовж x, а з усіх поворотів і віддзеркалень — той, де грані йдуть у
     * найменшому порядку. Кора СПРАВЖНЯ (Fij, 23.12: «обрубити кору — вона з'являється на іншому шару»): нової не домальовує.
     */
    public WoodPiece canonical() {
        WoodPiece up = grain == Direction.Axis.Y ? this : reoriented(grain == Direction.Axis.X ? new int[]{ 1, 0, 2 } : new int[]{ 0, 2, 1 });
        WoodPiece best = dug == null ? null : canonicalDug();
        if (best == null) for (int[] perm : new int[][]{ { 0, 1, 2 }, { 2, 1, 0 } }) {
            WoodPiece o = up.reoriented(perm);
            if (o.sx < o.sz) continue;
            for (int mirror = 0; mirror < 8; mirror++) {
                WoodPiece m = o.copy();
                for (int a = 0; a < 3; a++) if ((mirror >> a & 1) != 0) {
                    m.faces[2 * a] = o.faces[2 * a + 1]; m.faces[2 * a + 1] = o.faces[2 * a];
                    int two = 3 << 2 * a, v = m.sanded & two;
                    m.sanded = (byte) (m.sanded & ~two | (v << 1 | v >> 1) & two);
                    v = m.heart & two;
                    m.heart = (byte) (m.heart & ~two | (v << 1 | v >> 1) & two);
                }
                if (carve != null) m.carve = o.carve.turned((mirror & 1) != 0 ? -1 : 1, 0, 0, 0, (mirror & 2) != 0 ? -1 : 1, 0, 0, 0, (mirror & 4) != 0 ? -1 : 1);
                int c = best == null ? -1 : java.util.Arrays.compare(m.faces, best.faces);
                if (c < 0 || c == 0 && m.heart < best.heart) best = m;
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
        return sx == o.sx && sy == o.sy && sz == o.sz && wood.equals(o.wood) && java.util.Objects.equals(carve, o.carve) && java.util.Objects.equals(dug, o.dug) && sandedSides() == o.sandedSides() && heart == o.heart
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
            if ((heart >> fi & 1) != 0) p.heart |= (byte) (1 << ti);
        }
        for (int i = 0; i < 3; i++) p.set(ax[i], 0, n[i]);
        p.grain = g;
        p.wood = wood;
        p.moist = moist;
        p.lit = lit;
        p.flip = flip;
        if (carve != null) {
            int[] m = new int[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) m[i * 3 + j] = (int) Math.round(r.get(j, i));
            p.carve = carve.turned(m);
        }
        if (dug != null) {
            int[] m = new int[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) m[i * 3 + j] = (int) Math.round(r.get(j, i));
            p.dug = dug.turned(m);
            if (garden != null) p.garden = garden.turned(r, m);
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
        if (heart != 0) t.putByte("Heart", heart);
        if (from[0] >= 0 || from[1] >= 0 || from[2] >= 0) t.putIntArray("Origin", from.clone());
        if (carve != null) t.put("Carve", carve.save());
        if (dug != null) dug.save(t);
        if (garden != null) t.put("Garden", garden.save());
        if (notch > 0) { t.putFloat("Notch", notch); t.putInt("NotchAxis", notchAxis); t.putInt("NotchAt", notchAt); }
        if (moist != null) t.put("Moist", moist.save());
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
        p.heart = t.getByte("Heart");
        int[] o = t.getIntArray("Origin");
        if (o.length == 3) System.arraycopy(o, 0, p.from, 0, 3);
        if (t.contains("Carve")) p.carve = Carve.load(t.getCompound("Carve"));
        p.dug = Dig.load(p.sx, p.sy, p.sz, t);
        if (t.contains("Garden")) p.garden = Garden.load(p.sx, p.sy, p.sz, t.getList("Garden", net.minecraft.nbt.Tag.TAG_COMPOUND));
        p.dropCarve();                                                    // держаки, вирубані раніше
        p.notch = t.getFloat("Notch");
        p.notchAxis = t.contains("NotchAxis") ? t.getInt("NotchAxis") : -1;
        p.notchAt = t.contains("NotchAt") ? t.getInt("NotchAt") : -1;
        if (t.contains("Moist")) p.moist = com.gigongibus.hungrycows.weight.Moist.load(t.getCompound("Moist"));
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
