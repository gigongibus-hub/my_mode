package com.gigongibus.hungrycows.chop;

import java.util.BitSet;

/**
 * Вирізане зубилом на шматку (Fij, 1.01): яких «пікселів» 1/16 бл. уже немає. Координати — від нижнього кута шматка, у його осях. Незмінне: новий удар,
 * поворот чи розруб дає нове — тож гру гравця й сервер не треба сповіщати окремо, а вигляд і тверду форму можна рахувати раз.
 */
public final class Dig {
    public final int sx, sy, sz;
    private final BitSet gone;
    private final int count;
    /** Пораховане для малювання (лише гра гравця) і для якого зрубу сокирою */
    public Object mesh, meshFor;

    private Dig(int sx, int sy, int sz, BitSet gone) {
        this.sx = sx; this.sy = sy; this.sz = sz;
        this.gone = gone;
        count = gone.cardinality();
    }

    /** null — нічого не вирізано */
    static Dig of(int sx, int sy, int sz, BitSet gone) { return gone.isEmpty() ? null : new Dig(sx, sy, sz, gone); }

    static int at(int sx, int sz, int x, int y, int z) { return (y * sz + z) * sx + x; }

    public boolean gone(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz || gone.get(at(sx, sz, x, y, z));
    }

    /** Те саме (old — null, коли ще нічого) і без цих пікселів */
    public static Dig with(Dig old, int sx, int sy, int sz, java.util.Collection<int[]> cells) {
        BitSet b = old == null ? new BitSet() : old.bits();
        for (int[] c : cells) b.set(at(sx, sz, c[0], c[1], c[2]));
        return of(sx, sy, sz, b);
    }

    BitSet bits() { return (BitSet) gone.clone(); }

    /** Скільки дерева лишилось (частка бруска) */
    public float left() { return 1 - count / (float) (sx * sy * sz); }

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
        return of(n[0], n[1], n[2], b);
    }

    /** Частина бруска від (x0, y0, z0) розміром nx × ny × nz */
    public Dig part(int x0, int y0, int z0, int nx, int ny, int nz) {
        BitSet b = new BitSet();
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) if (gone(x0 + x, y0 + y, z0 + z)) b.set(at(nx, nz, x, y, z));
        return of(nx, ny, nz, b);
    }

    int compare(Dig o) { return new java.math.BigInteger(1, big()).compareTo(new java.math.BigInteger(1, o.big())); }

    private byte[] big() { return gone.toByteArray(); }

    public long[] save() { return gone.toLongArray(); }

    public static Dig load(int sx, int sy, int sz, long[] l) {
        BitSet b = BitSet.valueOf(l);
        b.clear(sx * sy * sz, Math.max(sx * sy * sz, b.length()));
        return of(sx, sy, sz, b);
    }

    @Override
    public boolean equals(Object o) { return o instanceof Dig d && d.sx == sx && d.sy == sy && d.sz == sz && d.gone.equals(gone); }

    @Override
    public int hashCode() { return gone.hashCode(); }
}
