package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.fell.Notch;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

import java.util.Arrays;

/**
 * Зруб сокирою на шматку (Fij, 25.12: «коли дерево стає фізичним, зруб пропадає»): форма (`Notch.profile`) стовбура, з якого шматок,
 * яка частина тієї колоди лишилась у ньому (box) і як він відтоді повернутий (m). Незмінний: поворот чи розруб дає новий. Лише вигляд —
 * лежить, рубається й важить шматок як рівний брусок.
 */
public final class Carve {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float KEEP_FROM = 0.25F, KEEP_TO = 0.998F;   // дерева в бруску менше 25% (одна скалка) або майже весь — малюється рівним

    public final float[] lo, hi;       // верх нижньої частини, низ верхньої (null — немає; обидва — стовбур ще не розділений)
    public final int at;               // висота зарубки (пікс.)
    public final int quad;             // котра з 4 колод велетня (0…3, далі біти тих, яких немає, — `Notch.look`); звичайне дерево — −1
    public final int[] box;            // x0, y0, z0, x1, y1, z1 у колоді (волокна — y)
    public final int[] m;              // поворот: напрям j колоди → i шматка = m[3i + j] (0, 1, −1)

    /** Наступний зруб на тому самому шматку: другий кінець, інші зарубки — скільки завгодно (Fij, 26.12: стовбур — одне ціле, колоди складаються з половинок); null — немає */
    public final Carve other;
    public java.util.List<com.gigongibus.hungrycows.client.CarvedLog.Quad> mesh;      // грані для малювання (зруб незмінний — рахується раз)

    private Carve(float[] lo, float[] hi, int at, int quad, int[] box, int[] m) {
        this(lo, hi, at, quad, box, m, null);
    }

    private Carve(float[] lo, float[] hi, int at, int quad, int[] box, int[] m, Carve other) {
        this.other = other;
        this.lo = lo;
        this.hi = hi;
        this.at = at;
        this.quad = quad;
        this.box = box;
        this.m = m;
    }

    /** Шматок w, що стоїть, як стояв у стовбурі */
    public static Carve of(float[] lo, float[] hi, int at, WoodPiece w) { return of(lo, hi, at, w, -1); }

    public static Carve of(float[] lo, float[] hi, int at, WoodPiece w, int quad) {
        return new Carve(lo == null ? null : lo.clone(), hi == null ? null : hi.clone(), at, quad,
                new int[]{ w.x, w.y, w.z, w.x + w.sx, w.y + w.sy, w.z + w.sz }, new int[]{ 1, 0, 0, 0, 1, 0, 0, 0, 1 }).orNull();
    }

    /** Шматок повернули (r — так само, рядками) */
    Carve turned(int... r) {
        int[] n = new int[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) n[i * 3 + j] += r[i * 3 + k] * m[k * 3 + j];
        return new Carve(lo, hi, at, quad, box, n, other == null ? null : other.turned(r));
    }

    /** Від шматка завдовжки n уздовж осі axis лишилась частина від off завдовжки len; null — зрубу на ній немає */
    public Carve part(Direction.Axis axis, int n, int off, int len) {
        int i = axis.ordinal();
        for (int j = 0; j < 3; j++) {
            int s = m[i * 3 + j];
            if (s == 0) continue;
            int[] b = box.clone();
            b[j] += s > 0 ? off : n - off - len;
            b[j + 3] = b[j] + len;
            Carve one = new Carve(lo, hi, at, quad, b, m).fit(), two = other == null ? null : other.part(axis, n, off, len);
            return one == null ? two : two == null ? one : new Carve(one.lo, one.hi, one.at, one.quad, one.box, one.m, two);
        }
        return null;
    }

    /** Шматок подовжили вздовж осі: before пікселів перед ним і after за ним (далі `part` вибере, що лишиться) */
    public Carve grown(Direction.Axis axis, int before, int after) {
        int i = axis.ordinal();
        int[] b = box.clone();
        for (int j = 0; j < 3; j++) if (m[i * 3 + j] != 0) {
            boolean same = m[i * 3 + j] > 0;
            b[j] -= same ? before : after;
            b[j + 3] += same ? after : before;
        }
        return new Carve(lo, hi, at, quad, b, m);
    }

    public Carve with(Carve second) {
        return new Carve(lo, hi, at, quad, box, m, other == null ? second : other.with(second));
    }

    /** Після подовження шматок може вийти за клітинку колоди — посунути зруб разом із ним назад у 0…16 */
    private Carve fit() {
        int d = box[1] < 0 ? -box[1] : box[4] > 16 ? 16 - box[4] : 0;
        if (d == 0) return orNull();
        int[] b = box.clone();
        b[1] += d;
        b[4] += d;
        return new Carve(shift(lo, d), shift(hi, d), at + d, quad, b, m).orNull();
    }

    private static float[] shift(float[] p, int d) {
        if (p == null) return null;
        float[] o = p.clone();
        for (int i = 0; i < Notch.CORNERS; i++) o[i] = Math.max(-18, Math.min(18, o[i] + d));       // −18…18 — стільки влазить у збереження
        return o;
    }

    /** Віддзеркалений (грані треба обходити навпаки) */
    public boolean mirrored() {
        return m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]) < 0;
    }

    private java.util.List<float[]>[] solid;

    /** Тверда форма шматка w з цими зрубами (перший у ланцюжку): бруски {x0, y0, z0, x1, y1, z1} у пікселях, там, де w лежить */
    @SuppressWarnings("unchecked")
    java.util.List<float[]> solids(WoodPiece w) {
        java.util.List<Carve> all = new java.util.ArrayList<>();
        boolean one = true;
        for (Carve c = this; c != null; c = c.other) { all.add(c); one &= Arrays.equals(c.box, box) && Arrays.equals(c.m, m); }
        if (one) all.subList(1, all.size()).clear();                      // усі з тієї самої колоди — рахуються разом, як і малюються
        if (solid == null) {
            java.util.List<float[]>[] s = new java.util.List[all.size()];
            for (int i = 0; i < s.length; i++) {
                Carve c = all.get(i);
                java.util.List<com.gigongibus.hungrycows.client.CarvedLog.Sec> secs = new java.util.ArrayList<>();
                for (Carve k = c; k != null; k = one ? k.other : null) secs.add(new com.gigongibus.hungrycows.client.CarvedLog.Sec(k.lo, k.hi, k.at, k.quad));
                int[] b = one ? box : c.shareAll(this);
                s[i] = b[1] >= b[4] ? java.util.List.of() : com.gigongibus.hungrycows.client.CarvedLog.boxes(secs, b);
                if (s[i].isEmpty() && quad >= 0 && b[1] < b[4])          // лишилась сама скалка — твердий лише піксель при цілому кінці
                    s[i] = java.util.List.of(c.lo != null ? new float[]{ b[0], b[1], b[2], b[3], b[1] + 1, b[5] } : new float[]{ b[0], b[4] - 1, b[2], b[3], b[4], b[5] });
            }
            solid = s;
        }
        java.util.List<float[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < all.size(); i++) for (float[] b : solid[i]) {
            float[] p = all.get(i).point(w, new float[]{ b[0], b[1], b[2] }), q = all.get(i).point(w, new float[]{ b[3], b[4], b[5] });
            float[] r = new float[6];
            for (int a = 0; a < 3; a++) { r[a] = Math.min(p[a], q[a]); r[a + 3] = Math.max(p[a], q[a]); }
            out.add(r);
        }
        return out;
    }

    /** Напрям у колоді → у шматку */
    public Direction dir(Direction d) {
        int[] v = { d.getStepX(), d.getStepY(), d.getStepZ() }, o = new int[3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) o[i] += m[i * 3 + j] * v[j];
        return Direction.getNearest(o[0], o[1], o[2]);
    }

    /** Точка колоди (пікс.) → де вона у шматку w, що лежить у купі чи тілі */
    public float[] point(WoodPiece w, float[] v) {
        float[] o = { w.x + w.sx / 2F, w.y + w.sy / 2F, w.z + w.sz / 2F };
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) if (m[i * 3 + j] != 0) o[i] += m[i * 3 + j] * (v[j] - (box[j] + box[j + 3]) / 2F);
        return o;
    }

    /** Точка шматка (пікс. від його середини) → у колоді */
    public float[] log(float px, float py, float pz) {
        float[] p = { px, py, pz }, o = new float[3];
        for (int j = 0; j < 3; j++) {
            o[j] = (box[j] + box[j + 3]) / 2F;
            for (int i = 0; i < 3; i++) o[j] += m[i * 3 + j] * p[i];
        }
        return o;
    }

    /** Чи лишилось дерево в цій точці шматка (пікс. від його середини) після всіх зрубів */
    public boolean has(float px, float py, float pz) {
        for (Carve c = this; c != null; c = c.other) {
            float[] o = c.log(px, py, pz);
            int x = Math.max(0, Math.min(15, (int) Math.floor(o[0]))), z = Math.max(0, Math.min(15, (int) Math.floor(o[2])));
            boolean whole = Notch.whole(c.lo != null ? c.lo : c.hi, x, z);
            if (whole && c.lo != null && c.hi != null) continue;
            float bottom = c.lo == null ? -99 : whole ? c.at : mean(c.lo, x, z), top = c.hi == null ? 99 : whole ? c.at : mean(c.hi, x, z);
            if (o[1] > bottom && o[1] < top) return false;
        }
        return true;
    }

    /** Де зарубка на шматку: відстань уздовж нього (пікс.) від того кінця, що ближче до початку осі */
    private int along() {
        int d = Math.max(0, Math.min(box[4] - box[1], at - box[1]));
        return forward() ? d : box[4] - box[1] - d;
    }

    private boolean forward() { return m[1] + m[4] + m[7] > 0; }

    /** Кілька зрубів на одному шматку (first — перший у ланцюжку): яку частину колоди (box) малює цей */
    public int[] shareAll(Carve first) {
        int[] b = box.clone();
        for (Carve c = first; c != null; c = c.other) if (c != this) {
            int[] s = share(c);
            b[1] = Math.max(b[1], s[1]);
            b[4] = Math.min(b[4], s[4]);
        }
        return b;
    }

    /** Поруч ще один зруб — кожен малює до середини між ними */
    private int[] share(Carve second) {
        int[] b = box.clone();
        int me = along(), two = second.along(), mid = Math.max(1, Math.min(b[4] - b[1] - 1, (me + two) / 2));
        boolean first = me < two || me == two && lo == null;
        if (first == forward()) b[4] = b[1] + (forward() ? mid : b[4] - b[1] - mid);
        else b[1] = forward() ? b[1] + mid : b[4] - mid;
        return b;
    }

    /** Скільки дерева в бруску (частка) */
    public float filled() {
        float sum = 0;
        for (int z = box[2]; z < box[5]; z++) for (int x = box[0]; x < box[3]; x++) {
            boolean whole = Notch.whole(lo != null ? lo : hi, x, z);
            float h = 0;
            if (whole) h = lo != null && hi != null ? box[4] - box[1] : lo != null ? Math.min(box[4], at) - box[1] : box[4] - Math.max(box[1], at);
            else {
                if (lo != null) h += Math.max(0, Math.min(box[4], mean(lo, x, z)) - box[1]);
                if (hi != null) h += Math.max(0, box[4] - Math.max(box[1], mean(hi, x, z)));
            }
            sum += Math.max(0, h);
        }
        return sum / Math.max(1, (box[3] - box[0]) * (box[4] - box[1]) * (box[5] - box[2]));
    }

    private static float mean(float[] p, int x, int z) {
        return (p[z * 17 + x] + p[z * 17 + x + 1] + p[z * 17 + x + 17] + p[z * 17 + x + 18]) / 4;
    }

    private Carve orNull() {
        for (int j = 0; j < 3; j++) if (box[j] < 0 || box[j + 3] > 16 || box[j] >= box[j + 3]) return null;
        float f = filled();
        return f < KEEP_FROM && quad < 0 || f > KEEP_TO ? null : this;     // чверть велетня може бути й майже вся вирубана — цілою її не малювати
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Carve c && at == c.at && quad == c.quad && Arrays.equals(box, c.box) && Arrays.equals(m, c.m) && Arrays.equals(lo, c.lo) && Arrays.equals(hi, c.hi)
                && java.util.Objects.equals(other, c.other);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(box) * 31 + Arrays.hashCode(m);
    }

    // ---------- збереження ----------

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putByte("At", (byte) at);
        if (quad >= 0) t.putByte("Quad", (byte) quad);
        if (lo != null) t.putByteArray("Lo", pack(lo));
        if (hi != null) t.putByteArray("Hi", pack(hi));
        t.putIntArray("Box", box.clone());
        byte[] b = new byte[9];
        for (int i = 0; i < 9; i++) b[i] = (byte) m[i];
        t.putByteArray("M", b);
        if (other != null) t.put("Other", other.save());
        return t;
    }

    public static Carve load(CompoundTag t) {
        float[] lo = unpack(t.getByteArray("Lo")), hi = unpack(t.getByteArray("Hi"));
        int[] box = t.getIntArray("Box"), m = new int[9];
        byte[] b = t.getByteArray("M");
        if (lo == null && hi == null || box.length != 6 || b.length != 9) return null;
        for (int i = 0; i < 9; i++) m[i] = b[i];
        for (int i = 0; i < 3; i++) if (Math.abs(m[i * 3]) + Math.abs(m[i * 3 + 1]) + Math.abs(m[i * 3 + 2]) != 1) return null;
        Carve c = new Carve(lo, hi, t.getByte("At"), t.contains("Quad") ? t.getByte("Quad") & 63 : -1, box, m).orNull(), two = t.contains("Other") ? load(t.getCompound("Other")) : null;
        return c == null ? two : two == null ? c : c.with(two);
    }

    private static byte[] pack(float[] f) {
        byte[] b = new byte[f.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Math.round(Math.max(-18, Math.min(18, f[i])) * 7);
        return b;
    }

    private static float[] unpack(byte[] b) {
        if (b.length != Notch.PROFILE) return null;
        float[] f = new float[b.length];
        for (int i = 0; i < f.length; i++) f[i] = b[i] / 7F;
        return f;
    }

    /** Збережене до 1.0.12 (у частині тіла): низ стовбура, що стоїть у клітинці як стояв */
    public static Carve old(byte[] b, WoodPiece w) {
        if (b.length != Notch.PROFILE) return null;
        float[] f = new float[b.length];
        for (int i = 0; i < f.length; i++) f[i] = (b[i] + 64) / 8F;
        return of(null, f, w.y, w);
    }
}
