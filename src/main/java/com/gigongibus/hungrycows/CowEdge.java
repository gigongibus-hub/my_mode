package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * ТІЛО КОРОВИ — НЕ КВАДРАТ (Fij, 28.11). Рамка корови в грі — квадрат ~0,9 × 0,9 бл., а модель довша (~1,5 бл., бик ~2,8):
 * 1) КРАЙ (Fij: «щоб не висіли в повітрі — хай падають», «за копитами»): гра тримає корову, поки хоч край квадрата на блоці.
 *    Тепер дивимось під кожне з 4 копит моделі: обидва передні, обидва задні чи обидва з одного боку над порожнечею (глибше за
 *    сходинку) 0,3 с поспіль — корова зісковзує в той бік і падає. Нахил у польоті малює `client/CowIK` (лише вигляд).
 * 2) М'ЯКИЙ ПОШТОВХ (Fij, варіант «м'який поштовх»): морда й зад виступають за квадрат і залазили в блоки. Тепер щотіку
 *    перевіряються точки справжнього тіла (морда, груди, зад); точка в блоці — корову легенько штовхає від нього вздовж тіла.
 *    Пошук шляху й повороти — як були (заборона повертатись у тісноті заперла б корів у проходах в 1 блок).
 */
public final class CowEdge {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // де копита (бл. від середини, до гена розміру): корова — як у ванільній моделі; бик — модель Fij × 0,95
    // корова — модель Fij ×0,85 (28.11; стара ванільна була 0,375 / 0,44 / 0,25)
    public static final double COW_FRONT = 0.85, COW_HIND = 0.74, COW_SIDE = 0.35;
    public static final double BULL_FRONT = 0.95, BULL_HIND = 0.9, BULL_SIDE = 0.47;
    public static final double DEPTH = 0.6;          // під копитом до 0,6 бл. нічого (глибше за півблок/сходинку) — копито «в повітрі»
    // Fij (28.11: «залазить на блок — і падає з нього»): передні вже на блоці, задні ще над землею на блок нижче — це СХОДИНКА, не
    // обрив; задні копита тримає земля до 1,1 бл. нижче (обрив 2+ бл. — як було, зісковзує)
    public static final double HIND_STEP_DEPTH = 1.1;
    public static final double WATER_BELOW = 1.6;    // Fij (28.11, коліна): передні копита над водою до 1,6 бл. нижче — берег, не обрив
    public static final double HOOF = 0.06;          // копито — квадратик 0,12 × 0,12 бл.
    public static final int HANG_TICKS = 6;          // так 0,3 с поспіль (не чіпати корову, що просто переступає край по дорозі) …
    public static final int GRID = 6;                // опору під квадратом шукаємо в 6 × 6 точках (і по краях)
    public static final double SLIDE = 0.06;         // … тоді щотіку штовхає на 0,06 бл./тік у бік порожнечі (зісковзує за ~0,5 с)
    // тіло: морда попереду, зад позаду (бл. від середини, до гена розміру) і на якій висоті (частка висоти рамки)
    public static final double COW_NOSE = 1.25, COW_REAR = 0.85;
    public static final double BULL_NOSE = 1.75, BULL_REAR = 1.0;
    public static final double NOSE_H = 0.7, CHEST_H = 0.55, REAR_H = 0.6;
    public static final double PUSH = 0.04;          // точка тіла в блоці — поштовх 0,04 бл./тік від неї вздовж тіла (лише коли не йде шляхом)

    private CowEdge() {}

    /** Щотіку на сервері (з `HungryCow.aiStep`) */
    public static void tick(HungryCow cow) {
        if (cow.isPassenger() || cow.isNoAi() || cow.isUnconsciousVisual()) { cow.hangTicks = 0; return; }
        double k = cow.sizeScale() * (cow.isBaby() ? 0.5 : 1);
        boolean bull = cow.bullModel();
        double yaw = Math.toRadians(cow.yBodyRot);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // уперед
        double rx = -fz, rz = fx;                          // праворуч
        Vec3 p = cow.position();
        Level level = cow.level();
        // (м'який поштовх морди й заду тепер робить `CowBody` — справжнє зіткнення тіла з блоками)
        // ---- 1) край: копита над порожнечею ----
        if (!cow.onGround() || cow.isInWater() || cow.isLeashed()) { cow.hangTicks = 0; return; }
        double front = (bull ? BULL_FRONT : COW_FRONT) * k, hind = (bull ? BULL_HIND : COW_HIND) * k, side = (bull ? BULL_SIDE : COW_SIDE) * k;
        boolean[] held = new boolean[4];                  // 0 правий перед, 1 лівий перед, 2 правий зад, 3 лівий зад
        double ax = 0, az = 0, hx = 0, hz = 0;             // середнє «повислих» копит і тих, що стоять
        int loose = 0, hold = 0;
        for (int i = 0; i < 4; i++) {
            double along = i < 2 ? front : -hind, across = (i % 2 == 0 ? 1 : -1) * side;
            double x = p.x + fx * along + rx * across, z = p.z + fz * along + rz * across;
            held[i] = !level.noCollision(cow, new AABB(x - HOOF, p.y - DEPTH, z - HOOF, x + HOOF, p.y - 0.001, z + HOOF))
                    || waterBelow(level, x, p.y, z);   // над водою (п'є з берега на колінах) — не зісковзує в неї
            if (!held[i]) { ax += x - p.x; az += z - p.z; loose++; } else { hx += x - p.x; hz += z - p.z; hold++; }
        }
        boolean stable = (held[0] || held[1]) && (held[2] || held[3]) && (held[0] || held[2]) && (held[1] || held[3]);
        // залазить на блок: обидва передні на блоці, обидва задні — над землею на сходинку нижче → стоїть (не обрив)
        if (!stable && held[0] && held[1] && !held[2] && !held[3]) {
            boolean step = true;
            for (int i = 2; i < 4 && step; i++) {
                double across = (i % 2 == 0 ? 1 : -1) * side;
                double x = p.x - fx * hind + rx * across, z = p.z - fz * hind + rz * across;
                step = !level.noCollision(cow, new AABB(x - HOOF, p.y - HIND_STEP_DEPTH, z - HOOF, x + HOOF, p.y - 0.001, z + HOOF));
            }
            stable = step;
        }
        if (stable || loose == 0) { cow.hangTicks = 0; return; }
        if (++cow.hangTicks < HANG_TICKS) return;
        // штовхати від опори до порожнечі: від копит, що стоять, до повислих; усі повисли (тримає край рамки) — від того, що під рамкою
        double dx, dz;
        if (hold > 0) { dx = ax / loose - hx / hold; dz = az / loose - hz / hold; }
        else {
            AABB box = cow.getBoundingBox();
            double sx = 0, sz = 0;
            int n = 0;
            // і по самих краях квадрата: висить на вузенькому краї (0,02 бл.) — точки всередині його не бачили, і корова висіла
            for (int i = 0; i < GRID; i++) for (int j = 0; j < GRID; j++) {
                double x = box.minX + 0.001 + (box.maxX - box.minX - 0.002) * i / (GRID - 1), z = box.minZ + 0.001 + (box.maxZ - box.minZ - 0.002) * j / (GRID - 1);
                if (!level.noCollision(cow, new AABB(x - 0.02, p.y - 0.1, z - 0.02, x + 0.02, p.y - 0.001, z + 0.02))) { sx += x; sz += z; n++; }
            }
            if (n == 0) return;
            dx = p.x - sx / n; dz = p.z - sz / n;
        }
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-4) return;
        Vec3 v = cow.getDeltaMovement();
        cow.setDeltaMovement(v.x + dx / len * SLIDE, v.y, v.z + dz / len * SLIDE);
        cow.hasImpulse = true;
    }

    /** Під точкою вода не глибше WATER_BELOW (стоїть на березі, перед — над водою) */
    static boolean waterBelow(Level level, double x, double y, double z) {
        for (double d = 0.1; d <= WATER_BELOW; d += 0.5) {
            if (level.getFluidState(BlockPos.containing(x, y - d, z)).is(net.minecraft.tags.FluidTags.WATER)) return true;
        }
        return false;
    }

    /** Точка всередині твердого блока (за формою зіткнення) */
    static boolean inBlock(net.minecraft.world.level.BlockGetter level, double x, double y, double z) {
        BlockPos bp = BlockPos.containing(x, y, z);
        VoxelShape s = level.getBlockState(bp).getCollisionShape(level, bp);
        if (s.isEmpty()) return false;
        double lx = x - bp.getX(), ly = y - bp.getY(), lz = z - bp.getZ();
        for (AABB b : s.toAabbs()) if (lx > b.minX && lx < b.maxX && ly > b.minY && ly < b.maxY && lz > b.minZ && lz < b.maxZ) return true;
        return false;
    }
}
