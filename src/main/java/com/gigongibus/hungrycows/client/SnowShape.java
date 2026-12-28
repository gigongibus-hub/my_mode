package com.gigongibus.hungrycows.client;

import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Шар снігу на дереві. На зрубі (Fij, 28.12: «більш по-майнкрафтськи: плаский, просто трохи під форму пня») — одна рівна шапка: верх плаский, знизу
 * вона доходить до дерева, хоч яке воно нерівне. Нема снігу лише там, де дерево вирубане зовсім глибоко.
 */
public final class SnowShape {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (пікселі) =================
    static final float THICK = 2;                 // шар — як звичайний у грі
    static final float CAP = 1;                   // на зрубі: на скільки шапка вища за дерево
    static final float ABOVE = 5;                 // шапка не вища за середину зрубу більш ніж на стільки (вищі тріски стирчать)
    static final float END_DEEP = 9;              // дерево глибше під шапкою — снігу там немає
    static final float SIDE_DEEP = 2.5F;          // те саме на боці колоди
    static final float OUT = 0.06F;               // шар ледь виступає за кору — щоб край не блимав
    static final float INTO = 0.3F;               // краї шару трохи заходять у дерево — щоб не було щілин

    private SnowShape() {}

    /** Прямокутник шару: бік d, від lo до hi (пікс.) */
    public record Face(Direction d, float[] lo, float[] hi) {}

    /** Рівний брусок lo…hi. over — боки, на яких теж сніг: шар загортається за ребро, щоб на ньому не було щілини */
    static List<Face> flat(float[] lo, float[] hi, Direction up, List<Direction> over) {
        float[] a = lo.clone(), b = hi.clone();
        int n = up.getAxis().ordinal();
        if (positive(up)) { a[n] = hi[n]; b[n] = hi[n] + THICK; } else { b[n] = lo[n]; a[n] = lo[n] - THICK; }
        for (Direction o : over) { int i = o.getAxis().ordinal(); if (positive(o)) b[i] += THICK; else a[i] -= THICK; }
        List<Face> out = new ArrayList<>(5);
        for (Direction d : Direction.values()) if (d != up.getOpposite()) out.add(new Face(d, a, b));
        return out;
    }

    /** Нерівна поверхня: quads — грані дерева, lo…hi — брусок, у якому воно лежить; end — це торець (зруб, пень), а не бік колоди */
    public static List<Face> rough(List<float[][]> quads, int[] lo, int[] hi, Direction up, List<Direction> over, boolean end) {
        int n = up.getAxis().ordinal(), u = n == 0 ? 1 : 0, v = n == 2 ? 1 : 2, sg = positive(up) ? 1 : -1;
        int e = (int) THICK, nu = hi[u] - lo[u] + 2 * e, nv = hi[v] - lo[v] + 2 * e;
        float u0 = lo[u] - e, v0 = lo[v] - e;
        float[] at = new float[nu * nv * 4];                           // найвища точка в чотирьох місцях кожного пікселя
        Arrays.fill(at, Float.NEGATIVE_INFINITY);
        for (float[][] q : quads) for (int t = 0; t < 2; t++) {
            float[] a = q[0], b = q[1 + t], c = q[2 + t];
            float det = (b[u] - a[u]) * (c[v] - a[v]) - (c[u] - a[u]) * (b[v] - a[v]);
            if (Math.abs(det) < 1e-5) continue;                        // стінка — згори її не видно
            int i0 = Math.max(0, (int) Math.floor(Math.min(a[u], Math.min(b[u], c[u])) - u0)), i1 = Math.min(nu - 1, (int) Math.floor(Math.max(a[u], Math.max(b[u], c[u])) - u0));
            int j0 = Math.max(0, (int) Math.floor(Math.min(a[v], Math.min(b[v], c[v])) - v0)), j1 = Math.min(nv - 1, (int) Math.floor(Math.max(a[v], Math.max(b[v], c[v])) - v0));
            for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) for (int s = 0; s < 4; s++) {
                float x = u0 + i + ((s & 1) == 0 ? 0.13F : 0.87F) - a[u], y = v0 + j + (s < 2 ? 0.17F : 0.83F) - a[v];
                float k = (x * (c[v] - a[v]) - (c[u] - a[u]) * y) / det, m = ((b[u] - a[u]) * y - x * (b[v] - a[v])) / det;
                if (k < -1e-4 || m < -1e-4 || k + m > 1.0001F) continue;
                float h = sg * (a[n] + (b[n] - a[n]) * k + (c[n] - a[n]) * m);
                int o = (j * nu + i) * 4 + s;
                if (h > at[o]) at[o] = h;
            }
        }
        float none = Float.NEGATIVE_INFINITY;
        float[] top = new float[nu * nv], base = new float[nu * nv];
        Arrays.fill(top, none);
        float[] wood = new float[top.length];                          // висота дерева в пікселі (none — його там немає)
        float[] all = new float[top.length];
        int count = 0;
        for (int c = 0; c < top.length; c++) {
            float min = Float.MAX_VALUE, sum = 0;
            int got = 0;
            for (int s = 0; s < 4; s++) { float h = at[c * 4 + s]; if (h == none) continue; min = Math.min(min, h); sum += h; got++; }
            wood[c] = got < 2 ? none : sum / got;
            base[c] = min - INTO;
            if (got >= 2) all[count++] = wood[c];
        }
        if (count == 0) return List.of();
        Arrays.sort(all, 0, count);
        int high = Math.round(Math.min(all[count - 1], all[count / 2] + ABOVE));
        float deep = end ? END_DEEP : SIDE_DEEP, level = high + (end ? CAP : THICK) + 0.02F;
        boolean[] lies = new boolean[top.length];
        for (int c = 0; c < top.length; c++) lies[c] = wood[c] != none && high - wood[c] <= deep;
        for (int pass = 0; pass < 2; pass++) lies = calm(lies, wood, nu, nv);
        for (int c = 0; c < top.length; c++) if (lies[c] && high - wood[c] <= deep + 2 && base[c] < level) top[c] = level;
        float full = positive(up) ? hi[n] : -lo[n];
        for (Direction o : over) {                                     // загорнути за ребро — лише там, де дерево доходить до нього
            boolean plus = positive(o), alongU = o.getAxis().ordinal() == u;
            for (int k = 0; k < (alongU ? nv : nu); k++) {
                int last = plus ? (alongU ? nu : nv) - 1 - e : e, from = alongU ? k * nu + last : last * nu + k;
                if (top[from] == none || top[from] < full + THICK - 1) continue;
                for (int i = 1; i <= e; i++) {
                    int c = from + (plus ? i : -i) * (alongU ? 1 : nu);
                    top[c] = top[from];
                    base[c] = full;
                }
            }
        }
        List<Face> out = new ArrayList<>();
        boolean[] done = new boolean[top.length];
        for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) {
            int c = j * nu + i;
            if (top[c] == none) continue;
            for (int s = 0; s < 4; s++) {                              // боки сходинок
                int ni = i + (s == 0 ? -1 : s == 1 ? 1 : 0), nj = j + (s == 2 ? -1 : s == 3 ? 1 : 0);
                float near = ni < 0 || nj < 0 || ni >= nu || nj >= nv ? none : top[nj * nu + ni], from = Math.max(base[c], near);
                if (from >= top[c]) continue;
                Direction d = Direction.fromAxisAndDirection(Direction.Axis.values()[s < 2 ? u : v], s % 2 == 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
                out.add(face(d, n, u, v, sg, u0 + i, v0 + j, u0 + i + 1, v0 + j + 1, from, top[c]));
            }
            if (done[c]) continue;                                     // верх: однакові сусідні — одним прямокутником (не довше текстури)
            int w = 1, h = 1;
            while (i + w < nu && w < 16 && !done[c + w] && top[c + w] == top[c]) w++;
            grow:
            while (j + h < nv && h < 16) {
                for (int k = 0; k < w; k++) if (done[c + h * nu + k] || top[c + h * nu + k] != top[c]) break grow;
                h++;
            }
            for (int y = 0; y < h; y++) for (int k = 0; k < w; k++) done[c + y * nu + k] = true;
            out.add(face(up, n, u, v, sg, u0 + i, v0 + j, u0 + i + w, v0 + j + h, base[c], top[c]));
        }
        for (Face f : out) for (int a : new int[]{ u, v }) {
            if (f.lo()[a] == lo[a]) f.lo()[a] -= OUT;
            if (f.hi()[a] == lo[a]) f.hi()[a] -= OUT;
            if (f.hi()[a] == hi[a]) f.hi()[a] += OUT;
            if (f.lo()[a] == hi[a]) f.lo()[a] += OUT;
        }
        return out;
    }

    /** Кожен піксель стає таким, яких довкола більше: край шару рівний, поодиноких плям немає */
    private static boolean[] calm(boolean[] lies, float[] wood, int nu, int nv) {
        boolean[] out = lies.clone();
        for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) {
            if (wood[j * nu + i] == Float.NEGATIVE_INFINITY) continue;
            int votes = 0;
            int e = (int) THICK;                                       // запас сітки поза бруском не рахуємо, а вирубане — «без снігу»
            for (int y = Math.max(e, j - 2); y <= Math.min(nv - 1 - e, j + 2); y++) for (int x = Math.max(e, i - 2); x <= Math.min(nu - 1 - e, i + 2); x++)
                votes += lies[y * nu + x] ? 1 : -1;
            if (votes != 0) out[j * nu + i] = votes > 0;
        }
        return out;
    }

    private static Face face(Direction d, int n, int u, int v, int sg, float a0, float b0, float a1, float b1, float from, float to) {
        float[] lo = new float[3], hi = new float[3];
        lo[u] = a0; hi[u] = a1; lo[v] = b0; hi[v] = b1;
        lo[n] = sg > 0 ? from : -to;
        hi[n] = sg > 0 ? to : -from;
        return new Face(d, lo, hi);
    }

    static boolean positive(Direction d) { return d.getAxisDirection() == Direction.AxisDirection.POSITIVE; }
}
