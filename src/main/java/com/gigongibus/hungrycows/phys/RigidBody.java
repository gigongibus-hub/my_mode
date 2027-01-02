package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.Ponds;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Тверде тіло (Fij, 20.11): набір брусків (`Part`) у своїй системі координат; рухається й обертається як ціле. Маса й момент
 * інерції — з усіх брусків (колода важка, листок легкий). Стан: де початок системи тіла (pos), поворот (q), швидкість центру
 * мас (v) і кутова швидкість (w). Чиста математика — світ і удари рахує `PhysicsWorld`.
 */
public final class RigidBody {
    public final List<Part> parts = new ArrayList<>();
    public final Vector3d pos = new Vector3d();       // початок системи тіла у світі
    public final Quaterniond q = new Quaterniond();
    public final Vector3d v = new Vector3d(), w = new Vector3d();

    public final Vector3d com = new Vector3d();       // центр мас у системі тіла
    public double mass, invMass, radius, leafMass;
    final Matrix3d iLocal = new Matrix3d(), iLocalInv = new Matrix3d();
    public final Matrix3d rot = new Matrix3d();
    final Matrix3d iWorldInv = new Matrix3d();

    // сон: лежить нерухомо — не рахується
    public boolean asleep;
    public boolean inWater;                             // хоч трохи у воді (рахує PhysicsWorld раз на тік)
    public int still, asleepTicks;
    public boolean landed;                              // уже вдарилось об землю (далі не відскакує, м'якше виштовхує)

    // шарнір (дерево хилиться на пні): точка pivot (світ) нерухома, обертання лише довкола axis
    public boolean hinged;
    public final Vector3d pivot = new Vector3d(), anchor = new Vector3d(), axis = new Vector3d(), fallDir = new Vector3d();
    public double hingeRelease;
    double peak = Double.NEGATIVE_INFINITY;             // найвище, де була середина ваги, відколи тіло рухається (падіння на лід)
    public boolean falling;                             // дерево падає вперше: крона гасить перекид через себе (`PhysicsWorld.settleCrown`)
    double kickOmega;
    int hingeTicks;
    // зруб поволі відкривається (Fij, 1.01, відео): скільки це триває, до якого нахилу, скільки вже минуло, ривок від тріснутого волокна
    public double openFor, openTo, hingeHalf = 0.5;
    double openTime, jerk;

    // зв'язки між частинами (де можна зламатися)
    int[] ea = new int[0], eb = new int[0];
    boolean[] weak = new boolean[0];
    int[] owner = new int[0];                           // листок → його колода
    boolean dirty = true;

    /** Власний пень (і з нього вже зірвалось): тримає лише знизу (`PhysicsWorld.ownStump`) — частини й перероблене тіло мусять це пам'ятати */
    void keepStump(RigidBody o) {
        pivot.set(o.pivot);
        fallDir.set(o.fallDir);
    }

    /** Далі хилиться на тому самому пні (тіло складено наново після удару сокирою; система координат та сама) */
    void keepHinge(RigidBody o) {
        hinged = true;
        falling = o.falling;
        pivot.set(o.pivot);
        anchor.set(o.anchor);
        axis.set(o.axis);
        fallDir.set(o.fallDir);
        hingeRelease = o.hingeRelease;
        kickOmega = o.kickOmega;
        hingeTicks = o.hingeTicks;
        openFor = o.openFor;
        openTo = o.openTo;
        openTime = o.openTime;
        hingeHalf = o.hingeHalf;
    }

    public RigidBody() {
    }

    // ---------- маса, інерція, зв'язки ----------

    // рідина у видовбаному (`chop/Ponds`, Fij, 2.01)
    public List<com.gigongibus.hungrycows.chop.Ponds.Pond> ponds = new ArrayList<>();
    public List<com.gigongibus.hungrycows.chop.Ponds.Tank> tanks, settled;       // порожнини (null — перерахувати); за яких і якого нахилу вода вже знайшла рівень
    public com.gigongibus.hungrycows.chop.Basin.Slope slope;
    public long settledAt, settleCost;                 // коли й за скільки наносекунд пораховано
    List<com.gigongibus.hungrycows.chop.Ponds.Pond> sunk = List.of();            // що витісняє порожнина на воді
    public float spilled;                              // витекло, ще не показано бризками
    public String spilledKind;
    public Vector3d spilledAt;

    private List<Part> hard;
    private int hardParts;

    /** Усе тверде в тілі (і листя): замість зрубаної частини — її справжні бруски (`Part.solids`); номер частини — `Part.of` */
    public List<Part> hard() {
        List<Part> l = hard;
        if (l == null || hardParts != parts.size()) {
            l = new ArrayList<>(parts.size() + 8);
            for (int i = 0; i < parts.size(); i++) for (Part p : parts.get(i).solids()) { p.of = i; l.add(p); }
            hardParts = parts.size();
            hard = l;
        }
        for (Part p : l) if (p.base != null) p.gone = p.base.gone;
        return l;
    }

    /** Ковзає по льоду від удару (`Trunk.nudge`) — поки не спиниться */
    boolean slick;

    public void recompute() {
        hard = null;
        tanks = null;
        grain = -1;
        dirty = false;
        weigh();
        if (mass <= 1e-9) return;
        buildSamples();
        buildGraph();
        updateWorld();
    }

    /** Лише вага, її середина й інерція (деревина підсохла чи намокла) */
    public void weigh() {
        box = null;
        mass = 0;
        leafMass = 0;
        com.zero();
        for (Part p : parts) {
            if (p.gone) continue;
            mass += p.mass;
            if (p.leaf) leafMass += p.mass;
            com.fma(p.mass, p.c);
        }
        if (mass <= 1e-9) { invMass = 0; return; }
        for (var p : ponds) { mass += p.mass(); com.fma(p.mass(), p.mid); }
        com.div(mass);
        invMass = 1 / mass;
        double xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
        radius = 0;
        for (Part p : parts) {
            if (p.gone) continue;
            double m = p.mass, dx = p.c.x - com.x, dy = p.c.y - com.y, dz = p.c.z - com.z;
            xx += m / 3 * (p.hy * p.hy + p.hz * p.hz) + m * (dy * dy + dz * dz);
            yy += m / 3 * (p.hx * p.hx + p.hz * p.hz) + m * (dx * dx + dz * dz);
            zz += m / 3 * (p.hx * p.hx + p.hy * p.hy) + m * (dx * dx + dy * dy);
            xy -= m * dx * dy;
            xz -= m * dx * dz;
            yz -= m * dy * dz;
            radius = Math.max(radius, Math.sqrt(dx * dx + dy * dy + dz * dz) + Math.sqrt(p.hx * p.hx + p.hy * p.hy + p.hz * p.hz));
        }
        for (var p : ponds) {
            double m = p.mass(), dx = p.mid.x - com.x, dy = p.mid.y - com.y, dz = p.mid.z - com.z;
            xx += m * (dy * dy + dz * dz);
            yy += m * (dx * dx + dz * dz);
            zz += m * (dx * dx + dy * dy);
            xy -= m * dx * dy;
            xz -= m * dx * dz;
            yz -= m * dy * dz;
        }
        iLocal.set(xx, xy, xz, xy, yy, yz, xz, yz, zz);
        iLocalInv.set(iLocal).invert();
        updateWorld();
    }

    /** Точки дотику кожного бруска: кути, середини ребер і граней, крім тих, що всередині сусідніх брусків */
    private void buildSamples() {
        List<Part> hard = hard();
        for (Part p : hard) {
            if (p.gone || p.leaf) { p.samples = null; continue; }
            double[] tmp = new double[26 * 3];
            int n = 0;
            for (int i = -1; i <= 1; i++)
                for (int j = -1; j <= 1; j++)
                    for (int k = -1; k <= 1; k++) {
                        if (i == 0 && j == 0 && k == 0) continue;
                        double x = p.c.x + i * p.hx, y = p.c.y + j * p.hy, z = p.c.z + k * p.hz;
                        boolean inside = false;
                        for (Part o : hard) if (o != p && !o.gone && !o.leaf && o.contains(x, y, z, 0.01)) { inside = true; break; }
                        if (inside) continue;
                        tmp[n++] = x;
                        tmp[n++] = y;
                        tmp[n++] = z;
                    }
            p.samples = java.util.Arrays.copyOf(tmp, n);
        }
    }

    /** Хто з ким з'єднаний: гранню — міцно, ребром чи кутом (гілка навскіс) — слабко; листок належить найближчій колоді */
    private int grain = -1;

    /** Уздовж якої осі тіла йде стовбур (0 — X, 1 — Y, 2 — Z): волокна, яких найбільше */
    int grain() {
        if (grain >= 0) return grain;
        double[] sum = new double[3];
        for (Part p : parts) {
            if (p.gone || p.leaf) continue;
            if (p.piece != null) sum[p.piece.grain.ordinal()] += p.vol;
            else if (p.state != null && p.state.hasProperty(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)) sum[p.state.getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS).ordinal()] += p.vol;
        }
        return grain = sum[1] >= sum[0] && sum[1] >= sum[2] ? 1 : sum[0] >= sum[2] ? 0 : 2;
    }

    /** Дві частини торкаються саме розрубом: вони одна одну вже не тримають (товстий стовбур 2×2 перерубують по колоді — Fij, 1.01) */
    static boolean severed(Part a, Part b) {
        if (a.piece == null || b.piece == null) return false;
        for (net.minecraft.core.Direction.Axis ax : net.minecraft.core.Direction.Axis.values()) {
            double d = b.c(ax.ordinal()) - a.c(ax.ordinal());
            if (Math.abs(Math.abs(d) - a.h(ax.ordinal()) - b.h(ax.ordinal())) > 0.02) continue;
            int s = d > 0 ? 1 : -1;
            if (WholeLogs.cut(a.piece, ax, s) && WholeLogs.cut(b.piece, ax, -s)) return true;
        }
        return false;
    }

    private void buildGraph() {
        List<int[]> edges = new ArrayList<>();
        List<Boolean> wk = new ArrayList<>();
        int n = parts.size();
        for (int i = 0; i < n; i++) {
            Part a = parts.get(i);
            if (a.gone || a.leaf) continue;
            for (int j = i + 1; j < n; j++) {
                Part b = parts.get(j);
                if (b.gone || b.leaf) continue;
                int overlap = 0, touch = 0;
                boolean apart = false;
                for (int ax = 0; ax < 3; ax++) {
                    double gap = Math.abs(a.c(ax) - b.c(ax)) - a.h(ax) - b.h(ax);
                    if (gap > 0.02) { apart = true; break; }
                    if (gap < -0.02) overlap++; else touch++;
                }
                if (apart || severed(a, b)) continue;
                edges.add(new int[]{ i, j });
                wk.add(overlap < 2);
            }
        }
        ea = new int[edges.size()];
        eb = new int[edges.size()];
        weak = new boolean[edges.size()];
        for (int k = 0; k < edges.size(); k++) { ea[k] = edges.get(k)[0]; eb[k] = edges.get(k)[1]; weak[k] = wk.get(k); }
        owner = new int[n];
        for (int i = 0; i < n; i++) {
            owner[i] = i;
            Part p = parts.get(i);
            if (!p.leaf || p.gone) continue;
            double best = Double.MAX_VALUE;
            for (int j = 0; j < n; j++) {
                Part o = parts.get(j);
                if (o.leaf || o.gone) continue;
                double d = o.c.distanceSquared(p.c);
                if (d < best) { best = d; owner[i] = j; }
            }
        }
    }

    // ---------- перетворення ----------

    public void updateWorld() {
        box = null;
        rot.set(q);
        Matrix3d t = new Matrix3d(rot).transpose();
        iWorldInv.set(rot).mul(iLocalInv).mul(t);
    }

    public Vector3d comWorld(Vector3d out) {
        return rot.transform(out.set(com)).add(pos);
    }

    public Vector3d toWorld(double x, double y, double z, Vector3d out) {
        return rot.transform(out.set(x, y, z)).add(pos);
    }

    public Vector3d toLocal(Vector3d world, Vector3d out) {
        out.set(world).sub(pos);
        return rot.transformTranspose(out);
    }

    public Vector3d velAt(Vector3d world, Vector3d comW, Vector3d out) {
        double rx = world.x - comW.x, ry = world.y - comW.y, rz = world.z - comW.z;
        return out.set(v.x + w.y * rz - w.z * ry, v.y + w.z * rx - w.x * rz, v.z + w.x * ry - w.y * rx);
    }

    /** Поштовх J у точці (світ) */
    public void impulse(Vector3d j, Vector3d point, Vector3d comW) {
        if (invMass == 0) return;
        v.fma(invMass, j);
        Vector3d r = new Vector3d(point).sub(comW);
        Vector3d t = r.cross(j);
        iWorldInv.transform(t);
        w.add(t);
    }

    /** Наскільки важко штовхнути точку (r від центру мас) уздовж n: 1/m + (r×n)·I⁻¹(r×n) */
    public double invMassAlong(Vector3d r, Vector3d n) {
        if (invMass == 0) return 0;
        Vector3d rn = new Vector3d(r).cross(n);
        Vector3d t = iWorldInv.transform(new Vector3d(rn));
        return invMass + rn.dot(t);
    }

    /** Крок руху: центр мас за швидкістю, поворот за кутовою швидкістю */
    public void integrate(double dt) {
        Vector3d cw = comWorld(new Vector3d());
        cw.fma(dt, v);
        Quaterniond dq = new Quaterniond(w.x * dt * 0.5, w.y * dt * 0.5, w.z * dt * 0.5, 0).mul(q);
        q.add(dq).normalize();
        updateWorld();
        Vector3d rc = rot.transform(new Vector3d(com));
        pos.set(cw).sub(rc);
    }

    private final Vector3d boxAt = new Vector3d();
    private double[] box;                               // межі пам'ятаються, поки тіло не зсунулось (їх питає кожен крок кожної істоти)

    void boxDirty() {
        box = null;
    }

    /** Межі тіла у світі */
    public double[] aabb() {
        double[] had = box;
        if (had != null) {
            double x = pos.x - boxAt.x, y = pos.y - boxAt.y, z = pos.z - boxAt.z;
            return new double[]{ had[0] + x, had[1] + y, had[2] + z, had[3] + x, had[4] + y, had[5] + z };
        }
        double[] b = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
        Vector3d c = new Vector3d();
        for (Part p : hard()) {
            if (p.gone) continue;
            toWorld(p.c.x, p.c.y, p.c.z, c);
            for (int a = 0; a < 3; a++) {
                double e = Math.abs(rot.get(0, a)) * p.hx + Math.abs(rot.get(1, a)) * p.hy + Math.abs(rot.get(2, a)) * p.hz;
                double cc = a == 0 ? c.x : a == 1 ? c.y : c.z;
                b[a] = Math.min(b[a], cc - e);
                b[a + 3] = Math.max(b[a + 3], cc + e);
            }
        }
        boxAt.set(pos);
        box = b;
        return b.clone();
    }

    public int alive() {
        int n = 0;
        for (Part p : parts) if (!p.gone) n++;
        return n;
    }

    public boolean onlyLeaves() {
        for (Part p : parts) if (!p.gone && !p.leaf) return false;
        return true;
    }

    /** Відділити частини idx у нове тіло (та сама система координат, ті самі швидкості точок) */
    public RigidBody split(BitSet idx) {
        Vector3d oldCom = comWorld(new Vector3d());
        RigidBody b = new RigidBody();
        for (int i = idx.nextSetBit(0); i >= 0; i = idx.nextSetBit(i + 1)) {
            Part p = parts.get(i);
            if (p.gone) continue;
            b.parts.add(p.copy());
            p.gone = true;
        }
        b.pos.set(pos);
        b.q.set(q);
        b.w.set(w);
        b.keepStump(this);
        b.recompute();
        Vector3d nc = b.comWorld(new Vector3d());
        b.v.set(v).add(new Vector3d(w).cross(new Vector3d(nc).sub(oldCom)));
        recompute();
        Ponds.share(this, List.of(this, b));
        b.weigh();
        weigh();
        Vector3d mc = comWorld(new Vector3d());
        v.add(new Vector3d(w).cross(new Vector3d(mc).sub(oldCom)));
        return b;
    }
}
