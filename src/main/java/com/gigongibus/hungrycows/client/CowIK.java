package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * IK — НОГИ ДО ЗЕМЛІ (Fij, 28.11: «ноги стають на сходинки й схили»; для всіх корів і бика). Лише вигляд, у грі гравця.
 * Під кожним копитом шукаємо землю (форма блоків: сходинки, півблоки, стежки). Різниця «передні — задні» нахиляє тулуб уздовж
 * (корова стоїть на сходинці передніми ногами — задирається перед), середня висота трохи опускає тіло, а що лишилось — кожна нога
 * видовжується до землі або вкорочується. Ноги при нахилі тулуба лишаються прямовисними. Усе плавно, щоб не смикалось.
 * У воді, у стрибку, без тями чи мертва — нічого (тіло рівне).
 */
public final class CowIK {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double SEARCH_UP = 0.6;       // земля під копитом шукається від 0,6 бл. вище ніг …
    public static final double SEARCH_DOWN = 1.1;     // … до 1,1 бл. нижче
    public static final float MAX_PITCH = 25F;        // тулуб нахиляється не більше 25° …
    public static final double PITCH_SHARE = 0.6;     // … і лише на 60% схилу — решту беруть ноги (як справжня корова колінами)
    public static final double MAX_DROP = 0.6;        // опустити тіло не більше ніж на 0,6 бл. …
    public static final double MAX_RISE = 0.25;       // … підняти — на 0,25
    public static final double MAX_STRETCH = 0.6;     // нога видовжується до +60% …
    public static final double MAX_SHRINK = 0.35;     // … вкорочується до −35%
    public static final float SMOOTH = 0.2F;          // за кадр доходить на 20% до потрібного (плавно)

    private CowIK() {}

    /** Стан IK однієї корови (лише в грі гравця) */
    public static final class State {
        public float pitch;             // нахил тулуба, градуси (+ — перед вище)
        public float drop;              // на скільки опустити тіло, бл. (− — нижче)
        public final float[] stretch = new float[4];   // видовження ніг, частка довжини: 0 правий перед, 1 лівий перед, 2 правий зад, 3 лівий зад
        long frame = -1;
    }

    /**
     * Порахувати: копита на відстані front (уперед) / hind (назад) і side (убік) від середини, у блоках; leg — довжина ноги в блоках.
     */
    public static State update(HungryCow cow, float partial, double front, double hind, double side, double leg) {
        State s = cow.ik;
        long now = cow.level().getGameTime() * 1000 + (long) (partial * 999);
        if (s.frame == now) return s;
        s.frame = now;
        boolean off = cow.isInWater() || cow.isUnconsciousVisual() || cow.deathTime > 0 || cow.isPassenger();
        float tPitch = 0, tDrop = 0;
        float[] tStretch = new float[4];
        if (!off) {
            Vec3 p = cow.getPosition(partial);
            double yaw = Math.toRadians(Mth.rotLerp(partial, cow.yBodyRotO, cow.yBodyRot));
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // уперед
            double rx = -fz, rz = fx;                          // праворуч
            double[] dy = new double[4];
            for (int i = 0; i < 4; i++) {
                double along = i < 2 ? front : -hind;
                double across = (i % 2 == 0 ? 1 : -1) * side;
                double x = p.x + fx * along + rx * across, z = p.z + fz * along + rz * across;
                dy[i] = ground(cow.level(), x, p.y, z) - p.y;
            }
            boolean any = false;                              // жодне копито не над землею (летить, стрибає) — рівно
            for (double d : dy) any |= d > -SEARCH_DOWN + 0.01;
            if (!any) dy = new double[4];
            double f = (dy[0] + dy[1]) / 2, h = (dy[2] + dy[3]) / 2;
            double len = front + hind;
            double pitch = Math.toDegrees(Math.atan2((f - h) * PITCH_SHARE, len));
            pitch = Mth.clamp(pitch, -MAX_PITCH, MAX_PITCH);
            double sin = Math.sin(Math.toRadians(pitch));
            double mid = Mth.clamp((f + h) / 2, -MAX_DROP, MAX_RISE);
            tPitch = (float) pitch;
            tDrop = (float) mid;
            for (int i = 0; i < 4; i++) {
                // де копито опинилось після нахилу й опускання тіла (середина — посередині між ногами)
                double foot = mid + (i < 2 ? 1 : -1) * (len / 2) * sin;
                double need = foot - dy[i];                  // + — копито над землею: ногу видовжити
                tStretch[i] = (float) Mth.clamp(need / leg, -MAX_SHRINK, MAX_STRETCH);
            }
        }
        s.pitch += (tPitch - s.pitch) * SMOOTH;
        s.drop += (tDrop - s.drop) * SMOOTH;
        for (int i = 0; i < 4; i++) s.stretch[i] += (tStretch[i] - s.stretch[i]) * SMOOTH;
        return s;
    }

    /** Верх землі під точкою (x, z) біля висоти y (за формою зіткнення блоків); не знайшли — y (як є) */
    static double ground(Level level, double x, double y, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        int top = Mth.floor(y + SEARCH_UP), bottom = Mth.floor(y - SEARCH_DOWN);
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
        for (int by = top; by >= bottom; by--) {
            bp.set(bx, by, bz);
            VoxelShape shape = level.getBlockState(bp).getCollisionShape(level, bp);
            if (shape.isEmpty()) continue;
            double best = Double.NEGATIVE_INFINITY;
            for (AABB b : shape.toAabbs()) {
                double lx = x - bx, lz = z - bz;
                if (lx >= b.minX && lx <= b.maxX && lz >= b.minZ && lz <= b.maxZ) best = Math.max(best, by + b.maxY);
            }
            if (best == Double.NEGATIVE_INFINITY) continue;
            if (best > y + SEARCH_UP) continue;          // над головою копита (стеля) — шукати нижче
            return best;
        }
        return y - SEARCH_DOWN;
    }
}
