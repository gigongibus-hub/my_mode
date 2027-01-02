package com.gigongibus.hungrycows.fell;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Зарубка на стовбурі (Fij): з якого боку рубають, на якій висоті й наскільки глибоко; після падіння — пень (`felled`) */
public class FellingCutBlockEntity extends BlockEntity {
    /** Одна зарубка. Колода — частина цілого стовбура, тож їх може бути скільки завгодно (Fij, 26.12) */
    public static final class Cut {
        private Direction side = Direction.NORTH;   // бік, з якого рубають (куди дивиться зарубка)
        private int at = 8;                          // висота розрубу, пікс. від низу колоди
        private final Notch notch = new Notch();     // що вже вирубано в перерізі стовбура (з усіх боків)
        private float tough = 1;                     // у скільки разів довше рубати (велике дерево — більше 1)
        private int hits;                            // скільки разів ударили (знос сокири)
        private float standFor;                      // скільки ще простоїть наполовину дорубане дерево (тіки; 0 — ще не пораховано)
        private float pushed;                        // розхитали руками (0…1, 1 — падає); не зберігається
        private float up = -1, down = -1;            // наскільки може розкритись угору / вниз (−1 — не далі своєї колоди)
        private int seed;                            // сліди сокири — свої в кожної зарубки
        private boolean tall;                        // вертикальний зруб — бив згори вниз, над головою (Fij, 27.12)
        private float tiltX, tiltZ;                  // нахил зрубу: вищий з боку руки, що тримає сокиру (середнє з ударів)
        private float lift;                          // висота зрубу точна там, де влучали, а не посередині стовбура (Fij, 30.12)
        private float fromX, fromZ;                  // з якого боку рубали — середнє з ударів (туди й падає, хоч зруб і глибший з боку руки)
        private float[][] profile;                   // форма зарубки для малювання; null — порахувати знову

        public int at() { return at; }
        public boolean tall() { return tall; }
        public float tiltX() { return tiltX; }
        public float tiltZ() { return tiltZ; }
        public float depth() { return notch.depth(); }

        /** Форма зарубки (див. `Notch.profile`); рахується раз на зміну */
        public float[][] profile() {
            if (profile == null) profile = notch.profile(at, up < 0 ? Notch.upTo(at, false, tall, notch.big()) : up, down < 0 ? Notch.downTo(at, false, tall, notch.big()) : down, seed, tall, tiltX, tiltZ, lift);
            return profile;
        }

        private void save(CompoundTag tag) {
            tag.putString("Side", side.getName());
            tag.putInt("At", at);
            tag.putLongArray("Notch", notch.data());
            if (notch.big()) tag.putByte("Quad", (byte) notch.look());
            tag.putFloat("Tough", tough);
            tag.putInt("Hits", hits);
            tag.putFloat("StandFor", standFor);
            tag.putFloat("Up", up);
            tag.putFloat("Down", down);
            tag.putInt("Seed", seed);
            tag.putBoolean("Tall", tall);
            tag.putFloat("FromX", fromX);
            tag.putFloat("FromZ", fromZ);
            tag.putFloat("TiltX", tiltX);
            tag.putFloat("TiltZ", tiltZ);
            tag.putFloat("Lift", lift);
        }

        private static Cut load(CompoundTag tag) {
            Cut c = new Cut();
            Direction d = Direction.byName(tag.getString("Side"));
            c.side = d == null || d.getAxis().isVertical() ? Direction.NORTH : d;
            c.at = tag.contains("At") ? tag.getInt("At") : 8;
            if (tag.contains("Notch")) c.notch.load(tag.getLongArray("Notch"), tag.contains("Quad") ? tag.getByte("Quad") & 63 : -1);
            else { c.notch.load(new long[4]); c.notch.slab(c.side, tag.getFloat("Depth")); }    // збережено до 1.0.8
            c.tough = tag.contains("Tough") ? tag.getFloat("Tough") : 1;
            c.hits = tag.getInt("Hits");
            c.standFor = tag.getFloat("StandFor");
            if (tag.contains("Up")) { c.up = tag.getFloat("Up"); c.down = tag.getFloat("Down"); }
            c.seed = tag.getInt("Seed");
            c.tall = tag.getBoolean("Tall");
            c.fromX = tag.getFloat("FromX");
            c.fromZ = tag.getFloat("FromZ");
            c.tiltX = tag.getFloat("TiltX");
            c.tiltZ = tag.getFloat("TiltZ");
            c.lift = tag.getFloat("Lift");
            return c;
        }
    }

    /**
     * Зарубки СУСІДНІХ колод, що розкрились сюди через стик (Fij, 26.12: «дерево — одне ціле, а на стику двох блоків зарубка не робиться»):
     * лише вигляд — та сама зарубка, порахована від низу цієї колоди (at < 0 чи > 16); рубають і падає по справжній.
     */
    private final java.util.List<Cut> spills = new java.util.ArrayList<>();

    public java.util.List<Cut> spills() { return spills; }

    /** Тут справді рубали (або пень); ні — ціла колода, у яку лише зайшов край сусідньої зарубки */
    public boolean real() {
        if (felled) return true;
        for (Cut c : cuts) if (c.depth() > 0) return true;
        return false;
    }

    /** Зарубка now може розкритись через стик угору / вниз (там той самий стовбур) */
    void open(boolean hi, boolean lo) {
        now.up = Notch.upTo(now.at, hi, now.tall, giant());
        now.down = Notch.downTo(now.at, lo, now.tall, giant());
        if (now.seed == 0) now.seed = 1 + (worldPosition.hashCode() * 31 + now.at * 7919 & 0xFFFF);
        now.profile = null;
    }

    /** Чи зайшла зарубка now за край своєї колоди: hi — угору, інакше вниз */
    boolean crosses(boolean hi) {
        float[] p = now.profile()[hi ? 1 : 0];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (!Notch.whole(p, x, z))
            for (int k = 0; k < 4; k++) { float h = p[(z + k / 2) * 17 + x + k % 2]; if (hi ? h > 16.01F : h < -0.01F) return true; }
        return false;
    }

    /**
     * Усі зарубки сусідньої колоди from (далі вздовж осі — shift 16, ближче — −16), не лише ті, що зайшли сюди: обидві колоди мусять однаково
     * рахувати, що лишилось біля стику (Fij, 26.12: смужки й щілини посеред зрубу).
     */
    void share(FellingCutBlockEntity from, int shift) {
        spills.removeIf(o -> o.at > 8 == shift > 0);
        for (Cut n : from.cuts) if (n.depth() > 0) {
            Cut c = new Cut();
            c.side = n.side;
            c.at = n.at + shift;
            c.notch.copy(n.notch, n.notch.quadrant());
            c.up = n.up;
            c.down = n.down;
            c.seed = n.seed;
            c.tall = n.tall;
            c.tiltX = n.tiltX;
            c.tiltZ = n.tiltZ;
            c.lift = n.lift;
            spills.add(c);
        }
        changed();
    }

    public java.util.List<com.gigongibus.hungrycows.client.CarvedLog.Quad> mesh;     // грані для малювання (лише в грі гравця); null — порахувати знову

    private boolean snow;                        // зверху лежить сніг (`phys/SnowOnWood.stump`)
    private java.util.List<com.gigongibus.hungrycows.client.SnowShape.Face> snowMesh;                // його грані
    private net.minecraft.world.phys.shapes.VoxelShape snowShape;

    public java.util.List<com.gigongibus.hungrycows.client.SnowShape.Face> snowMesh() {
        if (snowMesh == null) snowMesh = com.gigongibus.hungrycows.client.SnowShape.rough(surface(), new int[3], new int[]{ 16, 16, 16 }, Direction.UP, java.util.List.of(), axis() == Direction.Axis.Y);
        return snowMesh;
    }

    /** Де лежить сніг — для прицілу; порожньо — немає */
    public net.minecraft.world.phys.shapes.VoxelShape snowShape() {
        if (!snow) return net.minecraft.world.phys.shapes.Shapes.empty();
        return snowShape == null ? snowShape = com.gigongibus.hungrycows.client.SnowShape.outline(snowMesh()) : snowShape;
    }

    /** Грані дерева так, як вони стоять у світі (гілка — лежить) */
    private java.util.List<float[][]> surface() {
        java.util.List<float[][]> l = new java.util.ArrayList<>();
        for (com.gigongibus.hungrycows.client.CarvedLog.Quad q : com.gigongibus.hungrycows.client.CarvedLog.build(sections(), com.gigongibus.hungrycows.client.CarvedLog.ALL, hollow(), slants())) {
            float[][] o = new float[4][];
            for (int i = 0; i < 4; i++) {
                net.minecraft.world.phys.Vec3 v = fromLog(new net.minecraft.world.phys.Vec3(q.v()[i][0], q.v()[i][1], q.v()[i][2]));
                o[i] = new float[]{ (float) v.x, (float) v.y, (float) v.z };
            }
            l.add(o);
        }
        return l;
    }

    /** Вирізане зубилом — для малювання; null — нічого */
    public boolean[] hollow() {
        if (dug == null) return null;
        boolean[] h = new boolean[4096];
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) h[(y * 16 + z) * 16 + x] = dug.gone(x, y, z);
        return h;
    }

    /** …і зрізане навскіс (`Dig.slant`); null — немає */
    public byte[] slants() {
        if (dug == null || !dug.slanted()) return null;
        byte[] h = new byte[4096];
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) h[(y * 16 + z) * 16 + x] = (byte) dug.slant(x, y, z);
        return h;
    }

    /** Усі зарубки колоди разом із краями сусідніх (дерево — одне ціле); у пня перша — та, по якій упало */
    public java.util.List<com.gigongibus.hungrycows.client.CarvedLog.Sec> sections() {
        java.util.List<com.gigongibus.hungrycows.client.CarvedLog.Sec> l = new java.util.ArrayList<>();
        for (var c : cuts()) {
            boolean end = felled() && c == cuts().get(0);
            l.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(end && hiStays() ? null : c.profile()[0], end && !hiStays() ? null : c.profile()[1], c.at(), c.notch.look()));
        }
        for (var c : spills()) l.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(c.profile()[0], c.profile()[1], c.at(), c.notch.look()));
        return l;
    }


    private boolean lit;                         // горить (`phys/Burning`)

    public boolean lit() { return lit; }

    public void fire(boolean on) {
        boolean show = on != lit;
        lit = on;
        if (on && snow) { snow(false); return; }
        setChanged();
        if (show && level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public boolean snow() { return snow; }

    public void snow(boolean on) {
        snow = on;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public static final int STUMP_MIN = 2;       // пень (цурпалок) у 1 пікс. уже не рубається — ламається сокирою (Fij, 26.12: «є місця, які не можливо розрубати»; було 4)

    // ---------- вирізане зубилом (Fij, 1.01; `chop/Chiseling`): пікселі колоди, що стоїть ----------

    private com.gigongibus.hungrycows.chop.Dig dug;
    private final java.util.Map<Integer, Integer> worn = new java.util.HashMap<>();      // скільки разів уже вдарили по пікселю, що ще тримається
    private com.gigongibus.hungrycows.chop.WoodPiece seen;                                // те, що стоїть (лише дивитись; `rest`)

    public com.gigongibus.hungrycows.chop.Dig dug() { return dug; }

    /** Тут рубали чи різали — не просто ціла колода */
    public boolean worked() { return dug != null || real(); }

    /** Те саме, що `rest`, але раз на зміну — для прицілу. Не міняти! */
    public com.gigongibus.hungrycows.chop.WoodPiece seen() { return seen == null ? seen = rest() : seen; }

    /** Удар зубилом по пікселях колоди {x, y, z, скільки ударів треба}; true — хоч один знявся */
    public boolean chisel(java.util.List<int[]> cells, int slant) {
        java.util.List<int[]> off = new java.util.ArrayList<>();
        for (int[] c : cells) {
            int i = (c[1] * 16 + c[2]) * 16 + c[0];
            if (worn.merge(i, 1, Integer::sum) >= c[3]) { off.add(c); worn.remove(i); }
        }
        if (off.isEmpty()) { setChanged(); return false; }
        snow = false;
        dug = com.gigongibus.hungrycows.chop.Dig.with(dug, 16, 16, 16, off, slant);
        dropLoose();
        changed();
        return true;
    }

    /** Обрізане з усіх боків, що вже ні за що не тримається, відпадає */
    private void dropLoose() {
        var w = upright(from(), to());
        int h = w.sy;
        boolean[] held = new boolean[h * 256];
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        int core = com.gigongibus.hungrycows.chop.Chiseling.DEEPEST;
        for (int y = 0; y < h; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            if ((y == 0 || y == h - 1 || x >= core && z >= core && x < 16 - core && z < 16 - core) && w.wood(x, y, z)) { held[(y * 16 + z) * 16 + x] = true; q.add(new int[]{ x, y, z }); }
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (Direction d : Direction.values()) {
                int x = c[0] + d.getStepX(), y = c[1] + d.getStepY(), z = c[2] + d.getStepZ();
                if (!w.joined(c[0], c[1], c[2], d) || held[(y * 16 + z) * 16 + x]) continue;
                held[(y * 16 + z) * 16 + x] = true;
                q.add(new int[]{ x, y, z });
            }
        }
        java.util.List<int[]> off = new java.util.ArrayList<>();
        for (int y = 0; y < h; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (!held[(y * 16 + z) * 16 + x] && w.wood(x, y, z)) off.add(new int[]{ x, y + from(), z });
        if (!off.isEmpty()) dug = com.gigongibus.hungrycows.chop.Dig.with(dug, 16, 16, 16, off);
    }

    private static final int STUMP_TOP = 6;      // верх пня й так рваний — там «найтонше місце» не шукаємо

    /** Найтонше місце колоди (шар пікселів), якщо в ньому вже немає хоч gone із 256; −1 — ще тримається */
    int thinnest(int gone) {
        var w = upright(from(), to());
        int best = -1, most = gone - 1;
        for (int y = felled && hiStays ? STUMP_TOP : 0; y < w.sy - (felled && !hiStays ? STUMP_TOP : 0); y++) {
            int n = 256;
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (w.wood(x, y, z)) n--;
            if (n > most) { most = n; best = y + from(); }
        }
        return best;
    }

    /** Обстругана з усіх боків колода переламується в шарі y: зарубка там — рівно те, чого вже немає, без клина */
    void trimmed(int y) {
        for (Cut c : cuts) if (c.depth() > 0 && !(felled && c == cuts.get(0)) && (c.at == y || c.at == y + 1)) { now = c; return; }
        var w = upright(from(), to());
        long[] l = new long[4];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (!w.wood(x, y - from(), z)) l[z * 16 + x >> 6] |= 1L << (z * 16 + x & 63);
        aim(y + (y < 8 ? 1 : 0));
        if (now.depth() > 0) return;
        now.notch.load(l);
        now.up = now.down = 0;
        now.seed = 1 + (worldPosition.hashCode() * 31 + y * 7919 & 0xFFFF);
        changed();
    }

    /** Котрих із 256 клітинок перерізу на висоті at уже немає — вирізано зубилом; null — нічого */
    private boolean[] air(int at) {
        if (dug == null) return null;
        boolean[] a = new boolean[256];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) a[z * 16 + x] = at > 0 && dug.gone(x, at - 1, z) || at < 16 && dug.gone(x, at, z);
        return a;
    }

    private final java.util.List<Cut> cuts = new java.util.ArrayList<>(java.util.List.of(new Cut()));
    private Cut now = cuts.get(0);               // з якою зарубкою зараз працюємо; у пня — та, по якій упало
    boolean bare;                                // вище немає крони — само не падає (`Felling.bare`); не зберігається
    public long lastPush = -100;
    private boolean felled;                      // дерево впало — лишився пень заввишки at
    private String wood = "oak";                 // вид дерева (дуб, ялина)
    private Direction.Axis axis = Direction.Axis.Y;   // уздовж чого йде колода: стовбур — угору, гілка — убік (Fij, 26.12)
    private boolean stripped;                    // колоду обтесали ще до зарубки
    private boolean hiStays;                     // після падіння лишилась дальня вздовж осі частина (у гілки), а не ближня

    public FellingCutBlockEntity(BlockPos pos, BlockState state) {
        super(Felling.FELLING_CUT_BE.get(), pos, state);
    }

    public Direction side() { return now.side; }
    public int at() { return now.at; }
    /** Скільки вирубано, як «глибина» 0…16 (16 — увесь переріз) */
    public float depth() {
        boolean[] a = now.depth() > 0 && !giant() ? air(now.at) : null;      // вирізане зубилом на висоті зарубки теж уже не тримає
        if (a == null) return now.depth();
        int n = 0;
        for (int i = 0; i < 256; i++) if (a[i] || now.notch.isCut(i % 16, i / 16)) n++;
        return n / 16F;
    }
    public Notch notch() { return now.notch; }

    /** З якого боку рубали цю зарубку (0…1 завдовжки; коротке — з усіх боків чи не сокирою) */
    public net.minecraft.world.phys.Vec3 from2d() { return new net.minecraft.world.phys.Vec3(now.fromX, 0, now.fromZ); }
    public float tough() { return now.tough; }
    public int hits() { return now.hits; }
    public float standFor() { return now.standFor; }
    public void standFor(float v) { now.standFor = v; }
    public float pushed() { return now.pushed; }
    public void pushed(float v) { now.pushed = v; }

    public java.util.List<Cut> cuts() { return cuts; }

    public void select(Cut c) { now = c; }

    // ---------- велетень: 4 колоди, одна зарубка на всіх (Fij, 30.12) ----------

    /** Зарубка, з якою працюємо, — велетня: переріз 32×32, спільний з трьома сусідніми колодами */
    public boolean giant() { return now.notch.big(); }

    /** Котра з 4 колод велетня (0…3); −1 — не велетень */
    public int quadrant() {
        for (Cut c : cuts) if (c.notch.big()) return c.notch.quadrant();
        return -1;
    }

    /** Зарубка now стає зарубкою велетня: quad — його 4 колоди (null — вже немає), me — котра з них ця */
    void join(FellingCutBlockEntity[] quad, int me, float tough) {
        now.notch.grow(me);
        for (int k = 0; k < 4; k++) if (k != me) {
            if (quad[k] == null) { now.notch.lose(k); continue; }
            quad[k].aim(now.at);
            quad[k].now.notch.grow(k);
            now.notch.add(quad[k].now.notch);
        }
        now.tough = tough;
    }

    /** Після удару: в усіх колодах велетня — та сама зарубка */
    void mirror(FellingCutBlockEntity[] quad) {
        for (int k = 0; k < 4; k++) if (quad[k] != null && quad[k] != this) {
            Cut c = quad[k].now;
            c.notch.copy(now.notch, k);
            c.side = now.side; c.at = now.at; c.tough = now.tough; c.hits = now.hits; c.standFor = now.standFor; c.pushed = now.pushed;
            c.seed = now.seed; c.tall = now.tall; c.tiltX = now.tiltX; c.tiltZ = now.tiltZ; c.lift = now.lift; c.fromX = now.fromX; c.fromZ = now.fromZ;
            quad[k].snow = false;
        }
    }

    /** Та сама зарубка, що й у сусідній колоді велетня; звичайне дерево — найглибша */
    void same(FellingCutBlockEntity of) {
        if (of.giant()) for (Cut c : cuts) if (c.notch.big() && c.at == of.now.at && !(felled && c == cuts.get(0) && c != now)) { now = c; return; }
        deepest();
    }

    /** Найглибша зарубка — по ній дерево й порветься */
    public FellingCutBlockEntity deepest() {
        if (!felled) for (Cut c : cuts) if (c.depth() > now.depth()) now = c;
        return this;
    }

    /**
     * Зарубка, у яку влучив удар на висоті at; там ще немає — починається нова. Скільки їх на колоді — не обмежено (Fij, 26.12: «рубати можна
     * скільки завгодно»); котру рубає гравець, вирішує приціл (`Felling.nearCut`).
     */
    public void aim(int at) {
        at = Math.max(from() + 1, Math.min(to() - 1, at));
        Cut like = cuts.get(0);
        if (!real()) { now = like; now.at = at; now.profile = null; return; }        // досі сюди лише заходив край сусідньої зарубки
        for (Cut c : cuts) if (Math.abs(c.at - at) <= 1 && !(felled && c == like)) { now = c; if (c.at == at) return; }
        if (Math.abs(now.at - at) <= 1 && !(felled && now == like)) return;
        Cut c = new Cut();
        c.side = like.side;
        c.at = at;
        c.tough = like.tough;
        cuts.add(c);
        now = c;
    }

    /** Котра частина колоди тут стоїть (пікс. уздовж неї): ціла — 0…16, у пня — до розрубу */
    public int from() { return felled && hiStays ? cuts.get(0).at : 0; }
    public int to() { return felled && !hiStays ? cuts.get(0).at : 16; }

    /** Пень, від якого ще можна відрубати */
    public boolean stumpChops() { return felled && to() - from() >= STUMP_MIN; }

    /** Верх пня над зарубкою, яку щойно дорубали, — окремим шматком; пень стає нижчим */
    public com.gigongibus.hungrycows.chop.WoodPiece slice() {
        var w = hiStays ? piece(from(), now.at) : piece(now.at, to());
        fell(hiStays);
        return w;
    }

    public boolean felled() { return felled; }
    public String wood() { return wood; }

    public Direction.Axis axis() { return axis; }
    public boolean stripped() { return stripped; }
    public boolean hiStays() { return hiStays; }

    // ---------- колода лежить (гілка): зарубку рахуємо так, ніби вона стоїть ----------

    /** Поворот «колода, що стоїть» → так, як вона йде насправді */
    private org.joml.Matrix3d turn() { return turn(axis); }

    public static org.joml.Matrix3d turn(Direction.Axis axis) {
        return axis == Direction.Axis.X ? new org.joml.Matrix3d().rotationZ(-Math.PI / 2)
                : axis == Direction.Axis.Z ? new org.joml.Matrix3d().rotationX(Math.PI / 2) : new org.joml.Matrix3d();
    }

    public net.minecraft.world.phys.Vec3 dirFromLog(net.minecraft.world.phys.Vec3 v) {
        var o = turn().transform(new org.joml.Vector3d(v.x, v.y, v.z));
        return new net.minecraft.world.phys.Vec3(o.x, o.y, o.z);
    }

    public net.minecraft.world.phys.Vec3 dirToLog(net.minecraft.world.phys.Vec3 v) {
        var o = turn().transformTranspose(new org.joml.Vector3d(v.x, v.y, v.z));
        return new net.minecraft.world.phys.Vec3(o.x, o.y, o.z);
    }

    /** Точка в пікселях блока ↔ у колоді, що стоїть */
    public net.minecraft.world.phys.Vec3 fromLog(net.minecraft.world.phys.Vec3 v) { return dirFromLog(v.subtract(8, 8, 8)).add(8, 8, 8); }
    public net.minecraft.world.phys.Vec3 toLog(net.minecraft.world.phys.Vec3 v) { return dirToLog(v.subtract(8, 8, 8)).add(8, 8, 8); }

    /** Частина колоди по один бік розрубу (hi — далі вздовж осі), зі зрубами, на своєму місці в клітинці */
    public com.gigongibus.hungrycows.chop.WoodPiece part(boolean hi) {
        return piece(hi ? now.at : 0, hi ? 16 : now.at);
    }

    /** Те, що зараз стоїть у клітинці: колода із зарубками або пень */
    public com.gigongibus.hungrycows.chop.WoodPiece rest() {
        return piece(from(), to());
    }

    /** Відрізок колоди від y0 до y1: зарубки, що влучили в нього, лишаються на ньому, по крайніх — розділено */
    private com.gigongibus.hungrycows.chop.WoodPiece piece(int y0, int y1) {
        var w = upright(y0, y1);
        if (axis == Direction.Axis.Y) return w;
        var o = w.rotated(turn());
        if (axis == Direction.Axis.X) o.x = y0; else o.z = y0;
        return o;
    }

    /** …ніби колода стоїть */
    private com.gigongibus.hungrycows.chop.WoodPiece upright(int y0, int y1) {
        var w = com.gigongibus.hungrycows.chop.WoodPiece.whole(Direction.Axis.Y, !stripped, false, wood);
        w.y = y0;
        w.sy = y1 - y0;
        w.lit = lit;
        for (Direction d : new Direction[]{ Direction.DOWN, Direction.UP }) if (d == Direction.DOWN ? y0 > 0 : y1 < 16) {
            w.cut |= (byte) (1 << d.get3DDataValue());
            w.faces[d.get3DDataValue()] = com.gigongibus.hungrycows.chop.WoodPiece.END;
        }
        for (Cut c : cuts) {
            if (c.at < y0 || c.at > y1) continue;
            boolean lo = c.at > y0, hi = c.at < y1;
            var one = com.gigongibus.hungrycows.chop.Carve.of(lo ? c.profile()[0] : null, hi ? c.profile()[1] : null, c.at, w, c.notch.look());
            if (one != null) w.carve = w.carve == null ? one : w.carve.with(one);
        }
        for (Cut c : spills) {                       // край зарубки сусідньої колоди
            boolean hi = c.at > 8;
            if (hi ? y1 < 16 : y0 > 0) continue;
            var one = com.gigongibus.hungrycows.chop.Carve.of(hi ? c.profile()[0] : null, hi ? null : c.profile()[1], c.at, w, c.notch.look());
            if (one != null) w.carve = w.carve == null ? one : w.carve.with(one);
        }
        if (dug != null) w.dug = dug.part(0, y0, 0, 16, y1 - y0, 16);
        if (axis == Direction.Axis.Y && quadrant() >= 0) w.heart(com.gigongibus.hungrycows.phys.Giant.heart(quadrant()));
        return w;
    }

    public void start(Direction side, int at, String wood, float tough, Direction.Axis axis, boolean stripped) {
        this.axis = axis;
        this.stripped = stripped;
        this.wood = wood;
        now.side = side;
        now.at = at;
        now.tough = tough;
        changed();
    }

    /** Рівно на px пікселів з боку зарубки (команда) */
    public void deepen(float px) {
        now.notch.slab(now.side, px);
        if (!giant()) spread();
    }

    /** Удар сокирою (див. `Notch.strike`) */
    public net.minecraft.world.phys.Vec2 strike(double px, double pz, double dx, double dz, float force, int hand, boolean tall, net.minecraft.util.RandomSource rnd) {
        int before = now.notch.removed();
        snow = false;                                 // від удару осипався
        if (before == 0) now.tall = tall;             // який зруб почав, такий він і лишиться
        now.notch.air = air(now.at);
        var chip = now.notch.strike(px, pz, dx, dz, force, hand, tall, rnd);
        int got = now.notch.removed() - before;
        if (got > 0) {
            float k = got / (float) now.notch.removed();
            now.fromX += ((float) now.notch.hitX - now.fromX) * k;
            now.fromZ += ((float) now.notch.hitZ - now.fromZ) * k;
        }
        double l = Math.sqrt(dx * dx + dz * dz);
        if (got > 0 && l > 1e-6 && !now.tall) {       // нахил — середній з усіх ударів, за тим, скільки кожен вибрав
            float k = got / (float) now.notch.removed(), g = Notch.HAND_TILT * hand * (giant() ? 0.5F : 1);
            now.tiltX += ((float) (-dz / l) * g - now.tiltX) * k;
            now.tiltZ += ((float) (dx / l) * g - now.tiltZ) * k;
            now.lift += (-now.notch.over((float) (-dz / l) * g, (float) (dx / l) * g) - now.lift) * k;
        }
        now.hits++;
        now.standFor = 0;                            // вирубано більше — відлік наново
        if (!giant()) spread();                      // велетень — усі 4 колоди разом (`Felling.spreadGiant`)
        return chip;
    }

    private void spread() {
        if (level instanceof net.minecraft.server.level.ServerLevel l) Felling.spread(l, worldPosition, this);
        changed();
    }

    public void fell() { fell(false); }

    public void fell(boolean hiStays) {
        this.hiStays = hiStays;
        felled = true;
        snow = false;
        cuts.removeIf(c -> c != now && (hiStays ? c.at <= now.at : c.at >= now.at));      // решта зарубок — на тих частинах, де були
        spills.removeIf(c -> c.at > 8 != hiStays);
        cuts.remove(now);
        cuts.add(0, now);
        changed();
        com.gigongibus.hungrycows.chop.WoodPileBlockEntity.shrunk(level, worldPosition, getBlockState());
    }

    private net.minecraft.world.phys.shapes.VoxelShape solid;

    /** Тверда форма колоди із зарубками чи пня */
    public net.minecraft.world.phys.shapes.VoxelShape solid() {
        if (solid == null) solid = com.gigongibus.hungrycows.chop.WoodPiece.shape(rest().solids());
        return solid;
    }

    public void changed() {
        seen = null;
        solid = null;
        mesh = null;
        snowMesh = null;
        snowShape = null;
        for (Cut c : cuts) c.profile = null;
        for (Cut c : spills) c.profile = null;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        cuts.get(0).save(tag);
        net.minecraft.nbt.ListTag more = new net.minecraft.nbt.ListTag();
        for (Cut c : cuts.subList(1, cuts.size())) {
            CompoundTag one = new CompoundTag();
            c.save(one);
            more.add(one);
        }
        if (!more.isEmpty()) tag.put("More", more);
        net.minecraft.nbt.ListTag over = new net.minecraft.nbt.ListTag();
        for (Cut c : spills) {
            CompoundTag one = new CompoundTag();
            c.save(one);
            over.add(one);
        }
        if (!over.isEmpty()) tag.put("Spills", over);
        tag.putBoolean("Felled", felled);
        tag.putString("Wood", wood);
        tag.putString("Axis", axis.getName());
        tag.putBoolean("Stripped", stripped);
        tag.putBoolean("HiStays", hiStays);
        tag.putBoolean("Snow", snow);
        if (lit) tag.putBoolean("Lit", true);
        if (dug != null) dug.save(tag);
        if (!worn.isEmpty()) tag.putIntArray("Worn", worn.entrySet().stream().mapToInt(e -> e.getValue() << 12 | e.getKey()).toArray());
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        cuts.clear();
        cuts.add(Cut.load(tag));
        if (tag.contains("Second")) cuts.add(Cut.load(tag.getCompound("Second")));      // 1.0.26
        for (var one : tag.getList("More", net.minecraft.nbt.Tag.TAG_COMPOUND)) cuts.add(Cut.load((CompoundTag) one));
        seen = null;
        dug = com.gigongibus.hungrycows.chop.Dig.load(16, 16, 16, tag);
        worn.clear();
        for (int v : tag.getIntArray("Worn")) worn.put(v & 4095, v >> 12);
        solid = null;                                  // у грі гравця форма мусить іти за новими зарубками (гравець упирався в уже вирубане)
        mesh = null;
        snowMesh = null;
        snowShape = null;
        snow = tag.getBoolean("Snow");
        lit = tag.getBoolean("Lit");
        spills.clear();
        for (var one : tag.getList("Spills", net.minecraft.nbt.Tag.TAG_COMPOUND)) spills.add(Cut.load((CompoundTag) one));
        now = cuts.get(0);
        felled = tag.getBoolean("Felled");
        wood = tag.contains("Wood") ? tag.getString("Wood") : "oak";
        Direction.Axis a = Direction.Axis.byName(tag.getString("Axis"));
        axis = a == null ? Direction.Axis.Y : a;
        stripped = tag.getBoolean("Stripped");
        hiStays = tag.getBoolean("HiStays");
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return new net.minecraft.world.phys.AABB(worldPosition).inflate(0.25).expandTowards(0, lit ? 1.2 : 0, 0);
    }
}
