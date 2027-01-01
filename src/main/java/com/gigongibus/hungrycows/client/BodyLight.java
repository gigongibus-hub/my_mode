package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.Arrays;

/**
 * Світло фізичного дерева — таке саме, як у звичайних блоків (Fij, 25.12: «стають надто світлими, а хотілось би того самого кольору»).
 * Гра малює блоки світу з трьома речами, яких у сутностей немає: бокові грані темніші, у кутках між блоками м'яка тінь, а всередині й під
 * кроною менше світла неба. Тут усе це рахується для тіла за тими самими правилами: тіло — сітка клітинок (свої колоди й листя), і для кожної
 * клітинки відомо, чи вона зайнята (тілом або світом) і скільки в ній світла. Тіло нахиляється — тінь плавно переходить на інший бік.
 */
public final class BodyLight {
    public static final float SHADOW = 0.8F;         // наскільки темніший куток біля зайнятої клітинки (як у грі: 1 → 0,2)
    public static final float EASE = 0.35F;          // за тік світло клітинки зсувається на стільки до нового (щоб не блимало в польоті)
    public static final int REST_EVERY = 10;         // тіло лежить — світ довкола перечитує раз на стільки тіків

    private static final Direction[] DIRS = Direction.values();

    private final RigidBody body;
    private final int goneCount;
    private double refX, refY, refZ;                 // центр клітинки (0,0,0) у системі тіла
    private int mx, my, mz, nx, ny, nz;              // найменша клітинка й розмір сітки (з запасом 1)
    private boolean[] full, opaque;                  // зайнято тілом: цілим блоком / непрозорим (колода)
    private final java.util.Map<Part, Integer> covered = new java.util.IdentityHashMap<>();   // які боки частини закриті сусідньою колодою (біти)
    private int[] need;                              // клітинки, що торкаються тіла
    private final float[][] skyUp = new float[6][];  // світло неба в кроні, якщо «вгору» — цей бік тіла
    private float[] sky, block, open, worldFull;     // що є зараз: світло 0–15, пускає світло 0–1, зайнято світом 0–1
    private float brightestSky, brightestBlock;
    private int lastTick = Integer.MIN_VALUE;
    /** Відбиток світла (змінився — `WoodMesh` перемалювати) і скільки тіків тіло вже не рухається */
    int stamp, restTicks;
    private int movedTick = Integer.MIN_VALUE;
    private final Vector3d lastPos = new Vector3d();
    private final Quaternionf lastQ = new Quaternionf();

    /** Світло тіла на цей кадр (пам'ятається на самому тілі, перераховується раз на тік) */
    static BodyLight of(WoodBodyEntity e) {
        int gone = 0;
        for (Part p : e.body.parts) if (p.gone) gone++;
        BodyLight l = e.clientLight instanceof BodyLight b && b.body == e.body && b.goneCount == gone ? b : null;
        if (l == null) {
            BodyLight old = e.clientLight instanceof BodyLight b && b.body == e.body ? b : null;
            l = new BodyLight(e.body, gone);
            if (l.need.length > 0 && old != null && old.full.length == l.full.length && old.mx == l.mx && old.my == l.my && old.mz == l.mz) {
                l.sky = old.sky; l.block = old.block; l.open = old.open; l.worldFull = old.worldFull;   // листок зник — без стрибка
                l.lastTick = old.lastTick;
            }
            e.clientLight = l;
        }
        l.update(e);
        return l;
    }

    private BodyLight(RigidBody body, int goneCount) {
        this.body = body;
        this.goneCount = goneCount;
        Part ref = null;
        for (Part p : body.parts) if (!p.gone && (ref == null || ref.kind == Part.PIECE && p.kind == Part.BLOCK)) ref = p;
        if (ref != null) { refX = cx(ref); refY = cy(ref); refZ = cz(ref); }
        int ax = 0, ay = 0, az = 0;
        for (Part p : body.parts) {
            if (p.gone) continue;
            int x = cellX(p), y = cellY(p), z = cellZ(p);
            mx = Math.min(mx, x); my = Math.min(my, y); mz = Math.min(mz, z);
            ax = Math.max(ax, x); ay = Math.max(ay, y); az = Math.max(az, z);
        }
        mx--; my--; mz--;
        nx = ax - mx + 2; ny = ay - my + 2; nz = az - mz + 2;
        int n = nx * ny * nz;
        full = new boolean[n];
        opaque = new boolean[n];
        boolean[] near = new boolean[n];
        int count = 0;
        for (Part p : body.parts) {
            if (p.gone) continue;
            int x = cellX(p), y = cellY(p), z = cellZ(p), i = at(x, y, z);
            if (isFull(p)) {
                full[i] = true;
                opaque[i] |= p.state.canOcclude();
            }
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                int k = at(x + dx, y + dy, z + dz);
                if (!near[k]) { near[k] = true; count++; }
            }
        }
        Part[] log = new Part[n];
        for (Part p : body.parts) if (!p.gone && isFull(p) && p.state.canOcclude()) log[at(cellX(p), cellY(p), cellZ(p))] = p;
        for (Part p : body.parts) {
            if (p.gone || p.state == null) continue;
            int i = at(cellX(p), cellY(p), cellZ(p)), bits = 0;
            for (Direction d : DIRS) {                // саме впритул: зсунута хоч на піксель закриває не весь бік (Fij, 1.01, фото: крізь колоду було видно)
                Part o = log[i + d.getStepX() + d.getStepZ() * nx + d.getStepY() * nx * nz];
                if (o != null && Math.abs(o.c.x - p.c.x - d.getStepX()) < 0.01 && Math.abs(o.c.y - p.c.y - d.getStepY()) < 0.01 && Math.abs(o.c.z - p.c.z - d.getStepZ()) < 0.01) bits |= 1 << d.ordinal();
            }
            covered.put(p, bits);
        }
        need = new int[count];
        for (int i = 0, k = 0; i < n; i++) if (near[i]) need[k++] = i;
        sky = new float[n]; block = new float[n]; open = new float[n]; worldFull = new float[n];
    }

    static boolean isFull(Part p) {
        return p.state != null && p.state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    // центр клітинки частини: блок — він сам, шматок — середина блока, у пікселях якого він лежить
    private static double cx(Part p) { return p.piece == null ? p.c.x : p.c.x - (p.piece.x + p.piece.sx / 2.0) / 16 + 0.5; }
    private static double cy(Part p) { return p.piece == null ? p.c.y : p.c.y - (p.piece.y + p.piece.sy / 2.0) / 16 + 0.5; }
    private static double cz(Part p) { return p.piece == null ? p.c.z : p.c.z - (p.piece.z + p.piece.sz / 2.0) / 16 + 0.5; }
    private int cellX(Part p) { return (int) Math.round(cx(p) - refX); }
    private int cellY(Part p) { return (int) Math.round(cy(p) - refY); }
    private int cellZ(Part p) { return (int) Math.round(cz(p) - refZ); }

    private int at(int x, int y, int z) { return ((y - my) * nz + z - mz) * nx + x - mx; }

    /** Світло неба всередині тіла, як рахує гра: прямо згори — 15, листок і кожен крок убік — на 1 менше, колода не пускає */
    private float[] skyFor(Direction up) {
        float[] s = skyUp[up.ordinal()];
        if (s != null) return s;
        int n = full.length;
        int[] size = { nx, ny, nz }, step = { 1, nx * nz, nx };
        byte[] l = new byte[n];
        int[] queue = new int[n * 4];
        int tail = 0;
        int a = up.getAxis().ordinal(), b = (a + 1) % 3, c = (a + 2) % 3;
        boolean pos = up.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        for (int u = 0; u < size[b]; u++) for (int v = 0; v < size[c]; v++)
            for (int k = 0; k < size[a]; k++) {
                int i = u * step[b] + v * step[c] + (pos ? size[a] - 1 - k : k) * step[a];
                if (full[i]) break;
                l[i] = 15;
                queue[tail++] = i;
            }
        for (int head = 0; head < tail; head++) {     // рівні йдуть за спаданням — кожна клітинка в черзі раз
            int i = queue[head];
            int[] co = { i % nx, i / (nx * nz), i / nx % nz };
            int next = l[i] - 1;
            if (next <= 0) continue;
            for (int k = 0; k < 6; k++) {
                int ax = k / 2, d = (k & 1) == 0 ? 1 : -1;
                if (co[ax] + d < 0 || co[ax] + d >= size[ax]) continue;
                int j = i + d * step[ax];
                if (opaque[j] || l[j] >= next) continue;
                l[j] = (byte) next;
                queue[tail++] = j;
            }
        }
        s = new float[n];
        for (int i = 0; i < n; i++) s[i] = l[i];
        return skyUp[up.ordinal()] = s;
    }

    private void update(WoodBodyEntity e) {
        int tick = e.tickCount;
        if (tick == lastTick) return;
        boolean first = lastTick == Integer.MIN_VALUE;
        Vector3d pos = new Vector3d(e.getX(), e.getY(), e.getZ());
        boolean still = !first && pos.distanceSquared(lastPos) < 1e-6 && Math.abs(lastQ.dot(e.curQ)) > 0.999999F;
        if (!still) movedTick = tick;
        restTicks = tick - movedTick;
        if (still && tick - lastTick < REST_EVERY && tick > lastTick) return;
        float k = first ? 1 : 1 - (float) Math.pow(1 - EASE, Math.max(1, tick - lastTick));
        lastTick = tick;
        lastPos.set(pos);
        lastQ.set(e.curQ);
        Level level = e.level();
        // куди «вгору» в системі тіла: частки шести боків (квадрати складових — разом рівно 1)
        Vector3f up = new Quaternionf(e.curQ).conjugate().transform(new Vector3f(0, 1, 0));
        float[] share = new float[6];
        for (Direction d : DIRS) {
            float s = up.x * d.getStepX() + up.y * d.getStepY() + up.z * d.getStepZ();
            share[d.ordinal()] = s > 0.1F ? s * s : 0;
        }
        float sum = 0;
        for (float s : share) sum += s;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        Vector3f v = new Vector3f();
        brightestSky = brightestBlock = 0;
        int hash = goneCount;
        for (Part part : body.parts) hash = hash * 7 + part.snow + Math.round(part.burn() * com.gigongibus.hungrycows.phys.Burning.LEVELS) * 389;
        for (int i : need) {
            v.set((float) (refX + mx + i % nx), (float) (refY + my + i / (nx * nz)), (float) (refZ + mz + i / nx % nz));
            e.curQ.transform(v);
            p.set(Mth.floor(pos.x + v.x), Mth.floor(pos.y + v.y), Mth.floor(pos.z + v.z));
            BlockState st = level.getBlockState(p);
            boolean solid = st.isSolidRender(level, p);
            float o = solid ? 0 : 1, f = st.isCollisionShapeFullBlock(level, p) ? 1 : 0;
            if (!solid) {
                float in = 0;
                for (Direction d : DIRS) if (share[d.ordinal()] > 0) in += skyFor(d)[i] * share[d.ordinal()] / sum;
                float s = Math.min(in, level.getBrightness(LightLayer.SKY, p)), b = level.getBrightness(LightLayer.BLOCK, p);
                float kk = open[i] < 0.05F ? 1 : k;      // щойно вийшла з землі — одразу своє світло, а не поволі з темряви
                sky[i] += (s - sky[i]) * kk;
                block[i] += (b - block[i]) * kk;
                if (!opaque[i]) {
                    brightestSky = Math.max(brightestSky, sky[i]);
                    brightestBlock = Math.max(brightestBlock, block[i]);
                }
            }
            open[i] += (o - open[i]) * k;
            worldFull[i] += (f - worldFull[i]) * k;
            hash = hash * 31 + Math.round(sky[i] * 8) + Math.round(block[i] * 8) * 131 + Math.round(open[i] * 8) * 17161 + Math.round(worldFull[i] * 8) * 2248091;
        }
        stamp = hash;
    }

    /** Світло однієї частини: `set` — чия, `face` — котра грань, `at` — точка на ній */
    final class Lit extends FaceLight {
        private int cell, covers;
        private boolean world;
        private float turned;
        private final float[] ao = new float[4], ls = new float[4], lb = new float[4];
        private int ua, va;

        Lit set(Part p) {
            cell = BodyLight.this.at(cellX(p), cellY(p), cellZ(p));
            covers = covered.getOrDefault(p, 0);
            world = p.piece == null;                  // шматок у купі гра малює без тіней від землі — так само й тут
            return this;
        }

        /** Грань d закрита сусідньою колодою тіла — її не видно */
        boolean hidden(Direction d) {
            return (covers >> d.ordinal() & 1) != 0;
        }

        private int step(Direction d) {
            return d.getStepX() + d.getStepZ() * nx + d.getStepY() * nx * nz;
        }

        /** Грань d частини, повернутої в світі на turn */
        @Override
        void face(Level level, Direction d, Quaternionf turn) {
            Vector3f w = turn.transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ()));
            // затінення боку — те саме, що в блоків, плавно між напрямками
            turned = w.x * w.x * level.getShade(Direction.EAST, true) + w.z * w.z * level.getShade(Direction.NORTH, true)
                    + w.y * w.y * level.getShade(w.y > 0 ? Direction.UP : Direction.DOWN, true);
            int a = d.getAxis().ordinal(), f = cell + step(d);
            ua = a == 0 ? 1 : 0;
            va = a == 2 ? 1 : 2;
            int su = ua == 0 ? 1 : nx * nz, sv = va == 1 ? nx * nz : nx;
            boolean smooth = Minecraft.useAmbientOcclusion();
            for (int c = 0; c < 4; c++) {
                float w0 = weight(f), s = sky[f] * w0, b = block[f] * w0, sum = w0, dark = shut(f);
                if (smooth) {
                    int i1 = f + ((c & 1) == 0 ? -su : su), i2 = f + ((c & 2) == 0 ? -sv : sv), i3 = i1 + i2 - f;
                    float w1 = weight(i1), w2 = weight(i2), w3 = weight(i3) * Math.max(w1, w2);   // куток за двома колодами не світить
                    s += sky[i1] * w1 + sky[i2] * w2 + sky[i3] * w3;
                    b += block[i1] * w1 + block[i2] * w2 + block[i3] * w3;
                    sum += w1 + w2 + w3;
                    dark = (dark + shut(i1) + shut(i2) + Math.max(shut(i3), 1 - Math.max(w1, w2))) / 4;
                } else dark = 0;
                ao[c] = 1 - SHADOW * dark;
                ls[c] = sum > 0.01F ? s / sum : brightestSky;
                lb[c] = sum > 0.01F ? b / sum : brightestBlock;
            }
        }

        /** Не цілий блок (ліана, какао): світло своєї клітинки, без тіней у кутках */
        void flat(Level level, Direction d, Quaternionf turn, boolean shade) {
            face(level, d, turn);
            if (!shade) turned = 1;
            Arrays.fill(ao, 1);
            Arrays.fill(ls, sky[cell]);
            Arrays.fill(lb, block[cell]);
        }

        /** Поверхня всередині вирубаної частини (зарубка): світло — найсвітліше з сусідніх клітинок, без тіней у кутках */
        @Override
        void carved(Level level, Direction d, Quaternionf turn) {
            face(level, d, turn);
            turned = 1;                              // нахил уже враховано у формі зарубки (`CarvedLog`)
            float s = 0, b = 0;
            for (Direction o : Direction.values()) {
                int i = cell + step(o);
                if (opaque[i]) continue;
                s = Math.max(s, sky[i]);
                b = Math.max(b, block[i]);
            }
            Arrays.fill(ao, 1);
            Arrays.fill(ls, s > 0 ? s : brightestSky);
            Arrays.fill(lb, b);
        }

        private float weight(int i) { return opaque[i] ? 0 : open[i]; }

        private float shut(int i) { return full[i] ? 1 : world ? worldFull[i] : 0; }

        /** Точка грані, координати 0–1 у клітинці */
        @Override
        void at(float x, float y, float z) {
            float u = Mth.clamp(ua == 0 ? x : y, 0, 1), v = Mth.clamp(va == 1 ? y : z, 0, 1);
            bright = turned * mix(ao, u, v);
            light = Math.round(mix(lb, u, v) * 16) | Math.round(mix(ls, u, v) * 16) << 16;
        }

        private static float mix(float[] c, float u, float v) {
            return (c[0] * (1 - u) + c[1] * u) * (1 - v) + (c[2] * (1 - u) + c[3] * u) * v;
        }
    }
}
