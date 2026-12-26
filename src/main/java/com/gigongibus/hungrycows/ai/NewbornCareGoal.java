package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Мати й новонароджене (Fij, 01.12, крок 2): мати стоїть біля теляти, обнюхує його (від голови до хвоста), вилизує (теля сохне
 * швидше) і тихо мукає; пастися не йде, доки теля новонароджене (хіба що сама дуже голодна).
 */
public class NewbornCareGoal extends Goal {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final double FIND = 16;          // своє новонароджене — у 16 бл.
    // Fij (02.12, відео: «мати стоїть на теляті, лиже землю»): стає МОРДОЮ ДО ТЕЛЯТИ — так, щоб опущена голова діставала до нього
    // Перевірка в грі (10.12): з 1,05 бл. передні ноги матері (0,85 бл. від її середини) стояли КРІЗЬ лежаче теля — мати «над» ним.
    // Тепер середина матері — за ногами + пів теляти вздовж лінії між ними + запас: копита поза телям, опущена морда над його краєм
    private static final double FRONT_HOOF = 0.85;  // передні копита — 0,85 бл. попереду середини матері (× ген розміру; як у CowEdge)
    private static final double CALF_HALF_LEN = 1.05, CALF_HALF_WIDTH = 0.4;   // пів довжини / ширини лежачого теляти (× ріст `ageScale`)
    private static final double HOOF_GAP = 0.1;     // між копитами й телям
    private static final double AT_SPOT = 0.15;     // ближче 0,15 бл. до свого місця — стоїть
    private static final double NAV_FROM = 2.0;     // далі «свого кола + 2 бл.» від теляти — іде дорогою, ближче — сама, дугою по колу
    private static final float BACK_ANGLE = 100F;   // точка позаду (понад 100° від морди) і ближче BACK_MAX — відступає задом
    private static final double ARC_STEP_DEG = 20;  // обходячи, ціль — на 20° далі по колу
    private static final double BACK_MAX = 1.0, BACK_SPEED = 0.035;   // бл. / бл. за тік
    private static final float TURN_STEP = 4F;      // тулубом до теляти — до 4° за тік (повертається поволі)
    private static final int SWITCH_MIN = 40, SWITCH_MAX = 100;   // нюхає / лиже по 2–5 с по черзі
    private static final int MOO_EVERY = 300;       // тихо мукає раз на ~15 с
    // Fij (09.12: «усі корови з телятами померли»): мати кидала вилизувати лише з голоду 70, а урон від голоду — вже з 60
    // (`HungryCow.STARVE_AT`), і спраги не зважала — вмирала біля теляти. Тепер голодна / спрагла йде їсти й пити
    private static final int HUNGRY_BREAK = 35;     // голод 35+ — іде поїсти (повернеться, поки теля ще новонароджене)
    private static final int THIRSTY_BREAK = 35;    // спрага 35+ — іде попити
    private static final int CONTINUE_EXTRA = 10;   // почавши вилизувати, ще до +10 (щоб не смикалась туди-сюди)
    // Fij (02.12: «мати, вилизуючи, час від часу різко повертає голову»): голова водить уздовж теляти від голови до хвоста й назад
    // Fij (03.12: «мати надто часто повертає голову»): лиже ОДНЕ місце 3–6 с, потім повільно переводить голову на інше
    // (раніше точка весь час бігала від голови до хвоста й назад за 6 с)
    private int nextSpot = 0;
    private static final int LICK_SPOT_MIN = 60, LICK_SPOT_MAX = 120;
    // Fij (04.12: «вона повертається до нього і потихеньку, обходячи його, вилизує»): лиже одне місце 3–6 с, потім робить кілька
    // кроків довкола теляти — на 30–70° по колу (здебільшого в один бік) — і лиже далі
    private static final float ORBIT_STEP_MIN = 30F, ORBIT_STEP_MAX = 70F;   // наскільки обходить за раз (градусів довкола теляти)
    private static final double ORBIT_FLIP = 0.2;                           // 20% — змінює бік обходу
    private static final double WALK_SPEED = 0.4;                           // обходить повільно
    private double orbit;      // кут (довкола теляти), де стоїть мати
    private int orbitDir = 1;
    private static final float LICK_POINT_SMOOTH = 0.05F;  // точка, куди дивиться, наздоганяє на 5% за тік (повільно, без ривків)

    private final HungryCow cow;
    private HungryCow calf;
    private int ticks, nextSwitch, mooAt;
    private boolean licking;
    private net.minecraft.world.phys.Vec3 lookPoint;

    public NewbornCareGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (cow.isBaby() || cow.hunger >= HUNGRY_BREAK || cow.thirst >= THIRSTY_BREAK || cow.tickCount < cow.nurseUntil || cow.sleeping) return false;
        calf = CowCalfhood.ownCalf(cow, FIND, CowCalfhood.Stage.NEWBORN);
        return calf != null;
    }

    @Override
    public boolean canContinueToUse() {
        return calf != null && calf.isAlive() && CowCalfhood.stage(calf) == CowCalfhood.Stage.NEWBORN
                && cow.hunger < HUNGRY_BREAK + CONTINUE_EXTRA && cow.thirst < THIRSTY_BREAK + CONTINUE_EXTRA && cow.tickCount >= cow.nurseUntil;
    }

    @Override
    public void start() {
        ticks = 0;
        nextSwitch = 0;
        nextSpot = 0;
        lookPoint = null;
        mooAt = cow.tickCount + 40;
        orbit = calf == null ? 0 : Math.atan2(cow.getZ() - calf.getZ(), cow.getX() - calf.getX());   // починає звідти, де стоїть
        orbitDir = cow.getRandom().nextBoolean() ? 1 : -1;
    }

    /** Де стати від середини теляти: передні копита поза ним (теля вздовж лінії — довше, боком — коротше). */
    private double lickReach() {
        double along = Math.toRadians(calf.yBodyRot + 90) - orbit;   // кут між тулубом теляти й лінією «теля → мати»
        double extent = (Math.abs(Math.cos(along)) * CALF_HALF_LEN + Math.abs(Math.sin(along)) * CALF_HALF_WIDTH) * calf.ageScale();
        return FRONT_HOOF * cow.sizeScale() + extent + HOOF_GAP;
    }

    @Override
    public void tick() {
        if (calf == null) return;
        ticks++;
        if (ticks >= nextSpot) {   // полизала одне місце — обходить далі довкола теляти (перший раз — стоїть, де стала)
            if (ticks > 1) {
                if (cow.getRandom().nextDouble() < ORBIT_FLIP) orbitDir = -orbitDir;
                orbit += orbitDir * Math.toRadians(ORBIT_STEP_MIN + cow.getRandom().nextFloat() * (ORBIT_STEP_MAX - ORBIT_STEP_MIN));
            }
            nextSpot = ticks + LICK_SPOT_MIN + cow.getRandom().nextInt(LICK_SPOT_MAX - LICK_SPOT_MIN + 1);
        }
        // своє місце: на колі довкола теляти, копитами поза ним
        double reach = lickReach();
        net.minecraft.world.phys.Vec3 spot = calf.position().add(Math.cos(orbit) * reach, 0, Math.sin(orbit) * reach);
        // лиже той бік теляти, що до неї (плавно; точка йде за нею, поки обходить)
        net.minecraft.world.phys.Vec3 toCow = new net.minecraft.world.phys.Vec3(cow.getX() - calf.getX(), 0, cow.getZ() - calf.getZ());
        if (toCow.lengthSqr() < 1e-4) toCow = new net.minecraft.world.phys.Vec3(Math.cos(orbit), 0, Math.sin(orbit));
        net.minecraft.world.phys.Vec3 want = calf.position().add(toCow.normalize().scale(calf.getBbWidth() * 0.3))
                .add(0, calf.lyingLow() ? 0.2 * calf.ageScale() : calf.getBbHeight() * 0.6, 0);
        lookPoint = lookPoint == null ? want : lookPoint.add(want.subtract(lookPoint).scale(LICK_POINT_SMOOTH));
        cow.graze(lookPoint);   // голова до теляти весь час (і поки підходить — без стрибка нахилу)
        // лиже й на ходу, поки теля поруч (обходить, не відриваючись від нього)
        boolean near = cow.distanceTo(calf) < reach * 1.5;
        if (ticks >= nextSwitch) {
            licking = !licking || cow.getRandom().nextFloat() < 0.4F;
            nextSwitch = ticks + SWITCH_MIN + cow.getRandom().nextInt(SWITCH_MAX - SWITCH_MIN);
            if (!licking) cow.sniff();   // обнюхує (ніс сіпається)
        }
        if (licking && ticks % 20 == 0 && near) {
            calf.lickedByMother();
            if (cow.level() instanceof ServerLevel s)
                s.sendParticles(ParticleTypes.SPLASH, lookPoint.x, lookPoint.y, lookPoint.z, 2, 0.05, 0.03, 0.05, 0);   // слина там, де лиже
        }
        double toSpot = Math.hypot(cow.getX() - spot.x, cow.getZ() - spot.z);
        if (cow.distanceTo(calf) > reach + NAV_FROM) {   // далеко від теляти — дорогою
            if (ticks % 10 == 1) cow.getNavigation().moveTo(spot.x, cow.getY(), spot.z, WALK_SPEED);
            return;
        }
        cow.getNavigation().stop();
        if (toSpot > AT_SPOT) {
            // поруч — прямо в точку (дорога гри веде лише до середини блока, і мати ставала ближче, ніж треба — над телям)
            float to = (float) Math.toDegrees(Math.atan2(-(spot.x - cow.getX()), spot.z - cow.getZ()));
            if (Math.abs(net.minecraft.util.Mth.wrapDegrees(to - cow.yBodyRot)) > BACK_ANGLE && toSpot < BACK_MAX) {
                // точка позаду, близько — відступає задом, не розвертаючись (мордою й далі до теляти)
                net.minecraft.world.phys.Vec3 back = new net.minecraft.world.phys.Vec3(spot.x - cow.getX(), 0, spot.z - cow.getZ()).normalize().scale(BACK_SPEED);
                cow.setDeltaMovement(back.x, cow.getDeltaMovement().y, back.z);
            } else {
                // обходить ДУГОЮ (навпростець — по хорді — зрізала коло й ставала над телям): точка на колі трохи далі за нею
                double cur = Math.atan2(cow.getZ() - calf.getZ(), cow.getX() - calf.getX());
                double step = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(Math.toDegrees(orbit - cur)), -ARC_STEP_DEG, ARC_STEP_DEG);
                double a = cur + Math.toRadians(step);
                cow.getMoveControl().setWantedPosition(calf.getX() + Math.cos(a) * reach, cow.getY(), calf.getZ() + Math.sin(a) * reach, WALK_SPEED);
                return;
            }
        }
        // тулубом — мордою до теляти, потроху
        float face = (float) Math.toDegrees(Math.atan2(-(calf.getX() - cow.getX()), calf.getZ() - cow.getZ()));
        float turn = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(face - cow.getYRot()), -TURN_STEP, TURN_STEP);
        if (Math.abs(turn) > 0.5F) { float y = cow.getYRot() + turn; cow.setYRot(y); cow.yBodyRot = y; cow.bodyYaw = y; }
        if (cow.tickCount >= mooAt) {
            mooAt = cow.tickCount + MOO_EVERY + cow.getRandom().nextInt(MOO_EVERY);
            cow.playSound(com.gigongibus.hungrycows.ModSounds.HUM.get(), 0.6F, 0.95F + cow.getRandom().nextFloat() * 0.15F);   // тихе низьке мукання
        }
        if (ticks == 1) cow.status("вилизує новонароджене " + calf.family.name);
    }

    @Override
    public void stop() {
        calf = null;
        cow.getNavigation().stop();
    }
}
