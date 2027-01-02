package com.gigongibus.hungrycows.chop;

import java.util.BitSet;

/**
 * Вирізане зубилом на шматку (Fij, 1.01): яких «пікселів» 1/16 бл. уже немає. Координати — від нижнього кута шматка, у його осях. Незмінне: новий удар,
 * поворот чи розруб дає нове — тож гру гравця й сервер не треба сповіщати окремо, а вигляд і тверду форму можна рахувати раз.
 * НАВСКІС (Fij, 1.01; мале зубило): від пікселя лишається половина — трикутник. Який бік зрізано — два сусідні напрями, біти за `get3DDataValue()`.
 */
public final class Dig {
    public final int sx, sy, sz;
    private final BitSet gone;
    private final int count;
    private final int[] slant;                 // зрізані навскіс: номер пікселя << 6 | біти зрізаних боків, за зростанням
    /** Пораховане для малювання (лише гра гравця) і для якого зрубу сокирою */
    public Object mesh, meshFor;

    private Dig(int sx, int sy, int sz, BitSet gone, int[] slant) {
        this.slant = slant;
        this.sx = sx; this.sy = sy; this.sz = sz;
        this.gone = gone;
        count = gone.cardinality();
    }

    /** null — нічого не вирізано */
    static Dig of(int sx, int sy, int sz, BitSet gone, java.util.stream.IntStream slant) {
        int n = sx * sy * sz;
        int[] s = slant.filter(v -> v >> 6 < n && !gone.get(v >> 6) && valid(v & 63)).sorted().distinct().toArray();
        return gone.isEmpty() && s.length == 0 ? null : new Dig(sx, sy, sz, gone, s);
    }

    /** Зрізати навскіс можна рівно два боки, що сходяться ребром */
    public static boolean valid(int mask) { return Integer.bitCount(mask) == 2 && mask != 3 && mask != 12 && mask != 48; }

    /** Зрізані боки → куди вони дивляться після повороту r (як у `turned`) */
    public static int turn(int mask, int... r) {
        int out = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) if ((mask >> d.get3DDataValue() & 1) != 0) {
            int[] v = { d.getStepX(), d.getStepY(), d.getStepZ() }, o = new int[3];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) o[i] += r[i * 3 + j] * v[j];
            out |= 1 << net.minecraft.core.Direction.getNearest(o[0], o[1], o[2]).get3DDataValue();
        }
        return out;
    }

    /** Котрі боки пікселя зрізано навскіс; 0 — рівний (або його немає) */
    public int slant(int x, int y, int z) {
        if (slant.length == 0 || x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz) return 0;
        int i = at(sx, sz, x, y, z), k = java.util.Arrays.binarySearch(slant, i << 6);
        k = k < 0 ? -k - 1 : k;
        return k < slant.length && slant[k] >> 6 == i ? slant[k] & 63 : 0;
    }

    public boolean slanted() { return slant.length > 0; }

    static int at(int sx, int sz, int x, int y, int z) { return (y * sz + z) * sx + x; }

    public boolean gone(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz || gone.get(at(sx, sz, x, y, z));
    }

    /** Те саме (old — null, коли ще нічого) і без цих пікселів */
    public static Dig with(Dig old, int sx, int sy, int sz, java.util.Collection<int[]> cells) { return with(old, sx, sy, sz, cells, 0); }

    /** …mask ≠ 0 — не зняти, а зрізати навскіс з цих боків */
    public static Dig with(Dig old, int sx, int sy, int sz, java.util.Collection<int[]> cells, int mask) {
        BitSet b = old == null ? new BitSet() : old.bits();
        java.util.stream.IntStream.Builder s = java.util.stream.IntStream.builder();
        if (old != null) for (int v : old.slant) s.add(v);
        for (int[] c : cells) {
            int i = at(sx, sz, c[0], c[1], c[2]);
            if (mask == 0) b.set(i); else s.add(i << 6 | mask);
        }
        return of(sx, sy, sz, b, s.build());
    }

    /** Те саме, але цих (номери) теж немає */
    Dig without(BitSet more) {
        BitSet b = bits();
        b.or(more);
        return of(sx, sy, sz, b, java.util.Arrays.stream(slant));
    }

    BitSet bits() { return (BitSet) gone.clone(); }

    /** Скільки дерева лишилось (частка бруска) */
    public float left() { return 1 - (count + slant.length / 2F) / (sx * sy * sz); }

    /** Шматок повернули: напрям j старого → i нового = r[3i + j] (0, 1, −1) */
    Dig turned(int... r) {
        int[] s = { sx, sy, sz }, n = new int[3], from = new int[3], sign = new int[3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) if (r[i * 3 + j] != 0) { n[i] = s[j]; from[i] = j; sign[i] = r[i * 3 + j]; }
        BitSet b = new BitSet();
        int[] c = new int[3];
        for (int k = gone.nextSetBit(0); k >= 0; k = gone.nextSetBit(k + 1)) {
            int[] o = { k % sx, k / sx / sz, k / sx % sz };
            for (int i = 0; i < 3; i++) c[i] = sign[i] > 0 ? o[from[i]] : n[i] - 1 - o[from[i]];
            b.set(at(n[0], n[2], c[0], c[1], c[2]));
        }
        java.util.stream.IntStream.Builder l = java.util.stream.IntStream.builder();
        for (int v : slant) {
            int k = v >> 6;
            int[] o = { k % sx, k / sx / sz, k / sx % sz };
            for (int i = 0; i < 3; i++) c[i] = sign[i] > 0 ? o[from[i]] : n[i] - 1 - o[from[i]];
            l.add(at(n[0], n[2], c[0], c[1], c[2]) << 6 | turn(v & 63, r));
        }
        return of(n[0], n[1], n[2], b, l.build());
    }

    /** Частина бруска від (x0, y0, z0) розміром nx × ny × nz */
    public Dig part(int x0, int y0, int z0, int nx, int ny, int nz) {
        BitSet b = new BitSet();
        java.util.stream.IntStream.Builder l = java.util.stream.IntStream.builder();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            int i = at(nx, nz, x, y, z), m = slant(x0 + x, y0 + y, z0 + z);
            if (gone(x0 + x, y0 + y, z0 + z)) b.set(i); else if (m != 0) l.add(i << 6 | m);
        }
        return of(nx, ny, nz, b, l.build());
    }

    int compare(Dig o) {
        int c = new java.math.BigInteger(1, big()).compareTo(new java.math.BigInteger(1, o.big()));
        return c != 0 ? c : java.util.Arrays.compare(slant, o.slant);
    }

    private byte[] big() { return gone.toByteArray(); }

    public void save(net.minecraft.nbt.CompoundTag t) {
        t.putLongArray("Dug", gone.toLongArray());
        if (slant.length > 0) t.putIntArray("Slant", slant.clone());
    }

    public static Dig load(int sx, int sy, int sz, net.minecraft.nbt.CompoundTag t) {
        if (!t.contains("Dug")) return null;
        BitSet b = BitSet.valueOf(t.getLongArray("Dug"));
        b.clear(sx * sy * sz, Math.max(sx * sy * sz, b.length()));
        return of(sx, sy, sz, b, java.util.Arrays.stream(t.getIntArray("Slant")).filter(v -> v >= 0));
    }

    @Override
    public boolean equals(Object o) { return o instanceof Dig d && d.sx == sx && d.sy == sy && d.sz == sz && d.gone.equals(gone) && java.util.Arrays.equals(d.slant, slant); }

    @Override
    public int hashCode() { return gone.hashCode() * 31 + java.util.Arrays.hashCode(slant); }
}
