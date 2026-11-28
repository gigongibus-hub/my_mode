package com.gigongibus.hungrycows;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * КОРОВА НЕ ВИСИТЬ НАД ПОРОЖНЕЧЕЮ (Fij, 28.11: «щоб корови не вміли в повітрі, як у простому майні, коли стоять на одному блоці
 * й просто висять — хай падають»). Гра тримає корову, поки хоч край її рамки стоїть на блоці. Тепер: під серединою корови (центр
 * ваги) порожнеча глибша за сходинку — щотіку легенько штовхає її геть від того, на чому вона тримається, вона зісковзує й падає.
 * Нахил у польоті малює `client/CowIK` (лише вигляд).
 */
public final class CowEdge {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double CENTER = 0.15;        // «середина» — квадрат 0,3 × 0,3 бл. під центром корови …
    public static final double DEPTH = 0.6;          // … і під ним до 0,6 бл. нічого (глибше за півблок/сходинку) — центр ваги в повітрі
    public static final int HANG_TICKS = 6;          // так 0,3 с поспіль (не чіпати корову, що просто переступає край по дорозі) …
    public static final double SLIDE = 0.06;         // … тоді щотіку штовхає на 0,06 бл./тік геть від опори (зісковзує за ~0,5 с)
    public static final int GRID = 4;                // опору шукаємо в 4 × 4 точках під рамкою

    private CowEdge() {}

    /** Щотіку на сервері (з `HungryCow.aiStep`) */
    public static void tick(HungryCow cow) {
        if (!cow.onGround() || cow.isInWater() || cow.isPassenger() || cow.isLeashed() || cow.isNoAi()) { cow.hangTicks = 0; return; }
        Vec3 p = cow.position();
        AABB under = new AABB(p.x - CENTER, p.y - DEPTH, p.z - CENTER, p.x + CENTER, p.y - 0.001, p.z + CENTER);
        if (!cow.level().noCollision(cow, under)) { cow.hangTicks = 0; return; }   // під серединою є на чому стояти
        if (++cow.hangTicks < HANG_TICKS) return;
        // де опора: середина тих точок під рамкою, під якими є блок
        AABB box = cow.getBoundingBox();
        double sx = 0, sz = 0;
        int n = 0;
        for (int i = 0; i < GRID; i++) for (int j = 0; j < GRID; j++) {
            double x = box.minX + (box.maxX - box.minX) * (i + 0.5) / GRID, z = box.minZ + (box.maxZ - box.minZ) * (j + 0.5) / GRID;
            if (!cow.level().noCollision(cow, new AABB(x - 0.02, p.y - 0.1, z - 0.02, x + 0.02, p.y - 0.001, z + 0.02))) { sx += x; sz += z; n++; }
        }
        if (n == 0) return;
        double dx = p.x - sx / n, dz = p.z - sz / n, len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-4) return;
        Vec3 v = cow.getDeltaMovement();
        cow.setDeltaMovement(v.x + dx / len * SLIDE, v.y, v.z + dz / len * SLIDE);
        cow.hasImpulse = true;
    }
}
