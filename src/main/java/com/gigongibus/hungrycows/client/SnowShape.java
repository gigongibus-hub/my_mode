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

    /** Купа шматків: на відкритому верху кожного засніженого; сусідні однієї висоти — одним шаром. Зрубані (`carve`) — окремо, за своєю поверхнею */
    public static List<Face> pile(List<com.gigongibus.hungrycows.chop.WoodPiece> pieces) {
        int n = com.gigongibus.hungrycows.chop.WoodPiece.FULL;
        com.gigongibus.hungrycows.chop.WoodPiece[] top = new com.gigongibus.hungrycows.chop.WoodPiece[n * n];
        for (var p : pieces) for (int z = Math.max(0, p.z); z < Math.min(n, p.z + p.sz); z++) for (int x = Math.max(0, p.x); x < Math.min(n, p.x + p.sx); x++)
            if (top[z * n + x] == null || top[z * n + x].y + top[z * n + x].sy < p.y + p.sy) top[z * n + x] = p;
        int[] high = new int[n * n];
        for (int c = 0; c < high.length; c++) high[c] = top[c] != null && top[c].snow && top[c].plain() ? top[c].y + top[c].sy : -1;
        List<Face> out = new ArrayList<>();
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            int h = high[z * n + x], w = 1, d = 1;
            if (h < 0) continue;
            while (x + w < n && high[z * n + x + w] == h) w++;
            grow:
            while (z + d < n) {
                for (int k = 0; k < w; k++) if (high[(z + d) * n + x + k] != h) break grow;
                d++;
            }
            for (int j = 0; j < d; j++) Arrays.fill(high, (z + j) * n + x, (z + j) * n + x + w, -1);
            out.addAll(flat(new float[]{ x, 0, z }, new float[]{ x + w, h, z + d }, Direction.UP, List.of()));
        }
        for (var p : pieces) {
            if (!p.snow || p.plain()) continue;
            boolean free = true;
            for (int z = Math.max(0, p.z); z < Math.min(n, p.z + p.sz); z++) for (int x = Math.max(0, p.x); x < Math.min(n, p.x + p.sx); x++) free &= top[z * n + x] == p;
            if (free) out.addAll(snow(p, Direction.UP, List.of()));
        }
        return out;
    }

    /** Шар снігу на боці up шматка: зі зрубом — за справжньою поверхнею */
    public static List<Face> snow(com.gigongibus.hungrycows.chop.WoodPiece w, Direction up, List<Direction> over) {
        if (w.plain()) return flat(new float[]{ w.x, w.y, w.z }, new float[]{ w.x + w.sx, w.y + w.sy, w.z + w.sz }, up, over);
        List<float[][]> q = new ArrayList<>();
        if (w.carve == null) for (DugMesh.Quad f : DugMesh.of(w)) q.add(f.on(w, false));
        else for (Cut c : cuts(w)) for (CarvedLog.Quad f : c.mesh) q.add(new float[][]{ c.of.point(w, f.v()[0]), c.of.point(w, f.v()[1]), c.of.point(w, f.v()[2]), c.of.point(w, f.v()[3]) });
        return rough(q, new int[]{ w.x, w.y, w.z }, new int[]{ w.x + w.sx, w.y + w.sy, w.z + w.sz }, up, over, up.getAxis() == w.grain);
    }

    record Cut(com.gigongibus.hungrycows.chop.Carve of, List<CarvedLog.Quad> mesh) {}

    /** Грані зрубаного шматка: зруби з тієї самої колоди — разом (`CarvedLog.build`); складено з різних колод — кожен до середини між ними */
    static List<Cut> cuts(com.gigongibus.hungrycows.chop.WoodPiece w) {
        if (w.dug != null) return dugCuts(w);
        List<com.gigongibus.hungrycows.chop.Carve> all = new ArrayList<>();
        boolean one = true;
        for (var c = w.carve; c != null; c = c.other) { all.add(c); one &= Arrays.equals(c.box, w.carve.box) && Arrays.equals(c.m, w.carve.m); }
        if (one) {
            if (w.carve.mesh == null) w.carve.mesh = CarvedLog.build(all.stream().map(c -> new CarvedLog.Sec(c.lo, c.hi, c.at, c.quad)).toList(), w.carve.box);
            return List.of(new Cut(w.carve, w.carve.mesh));
        }
        List<Cut> out = new ArrayList<>();
        for (var c : all) {
            int[] box = c.shareAll(w.carve);
            if (c.mesh == null) c.mesh = box[1] >= box[4] ? List.of() : CarvedLog.build(List.of(new CarvedLog.Sec(c.lo, c.hi, c.at, c.quad)), box);
            out.add(new Cut(c, c.mesh));
        }
        return out;
    }

    /** Те саме, коли на шматку ще й вирізано зубилом: пам'ятається на самому вирізаному */
    @SuppressWarnings("unchecked")
    private static List<Cut> dugCuts(com.gigongibus.hungrycows.chop.WoodPiece w) {
        if (w.dug.mesh != null && w.dug.meshFor == w.carve) return (List<Cut>) w.dug.mesh;
        List<com.gigongibus.hungrycows.chop.Carve> all = new ArrayList<>();
        boolean one = true;
        for (var c = w.carve; c != null; c = c.other) { all.add(c); one &= Arrays.equals(c.box, w.carve.box) && Arrays.equals(c.m, w.carve.m); }
        List<Cut> out = new ArrayList<>();
        for (var c : one ? List.of(w.carve) : all) {
            boolean[] dug = new boolean[4096];
            byte[] slant = w.dug.slanted() ? new byte[4096] : null;
            int[] back = { c.m[0], c.m[3], c.m[6], c.m[1], c.m[4], c.m[7], c.m[2], c.m[5], c.m[8] };
            for (int y = 0; y < w.sy; y++) for (int z = 0; z < w.sz; z++) for (int x = 0; x < w.sx; x++) if (w.dug.gone(x, y, z) || w.dug.slant(x, y, z) != 0) {
                float[] o = c.log(x + 0.5F - w.sx / 2F, y + 0.5F - w.sy / 2F, z + 0.5F - w.sz / 2F);
                int a = (int) Math.floor(o[0]), b = (int) Math.floor(o[1]), e = (int) Math.floor(o[2]);
                if (a >= 0 && b >= 0 && e >= 0 && a < 16 && b < 16 && e < 16) {
                    if (w.dug.gone(x, y, z)) dug[(b * 16 + e) * 16 + a] = true;
                    else slant[(b * 16 + e) * 16 + a] = (byte) com.gigongibus.hungrycows.chop.Dig.turn(w.dug.slant(x, y, z), back);
                }
            }
            int[] box = one ? c.box : c.shareAll(w.carve);
            var secs = (one ? all : List.of(c)).stream().map(k -> new CarvedLog.Sec(k.lo, k.hi, k.at, k.quad)).toList();
            out.add(new Cut(c, box[1] >= box[4] ? List.of() : CarvedLog.build(secs, box, dug, slant)));
        }
        w.dug.mesh = out;
        w.dug.meshFor = w.carve;
        return out;
    }

    /** Форма шару для прицілу (пікс. → бл.): сніг під прицілом — такий самий, як видно */
    public static net.minecraft.world.phys.shapes.VoxelShape outline(List<Face> faces) {
        var out = net.minecraft.world.phys.shapes.Shapes.empty();
        for (Face f : faces) {
            float[] lo = f.lo().clone(), hi = f.hi().clone();
            int n = f.d().getAxis().ordinal();
            if (f.d() == Direction.UP) lo[1] = hi[1] - THICK;
            else if (n != 1) { if (positive(f.d())) lo[n] = hi[n] - 1; else hi[n] = lo[n] + 1; }       // край, що звисає нижче
            else continue;
            for (int i = 0; i < 3; i++) { lo[i] = Math.max(0, lo[i] / 16); hi[i] = i == 1 ? hi[i] / 16 : Math.min(1, hi[i] / 16); }
            if (lo[0] < hi[0] && lo[1] < hi[1] && lo[2] < hi[2]) out = net.minecraft.world.phys.shapes.Shapes.joinUnoptimized(out,
                    net.minecraft.world.phys.shapes.Shapes.box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]), net.minecraft.world.phys.shapes.BooleanOp.OR);
        }
        return out.optimize();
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
