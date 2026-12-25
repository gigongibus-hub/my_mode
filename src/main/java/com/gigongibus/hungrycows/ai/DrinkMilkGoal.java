package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowFamily;
import com.gigongibus.hungrycows.CowGenes;
import com.gigongibus.hungrycows.CowMilk;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

// Голодне теля йде до матері і 10 секунд п'є молоко, поки вона стоїть і відпочиває
public class DrinkMilkGoal extends Goal {
    // з якого голоду теля йде пити: HungryCow.hungryAt() (30, ген ±30%)
    private static final int DRINK_TICKS = 200;       // скільки п'є (10 сек)
    private static final int DRINK_HUNGER = 35;       // скільки голоду знімає один раз (5 одиниць молока)
    private static final double REACH = 2.0;          // з якої відстані п'є
    private static final int MAX_RUN_TICKS = 600;     // скільки максимум іти до матері (30 сек)
    // Fij (02.12: «теля п'є надто далеко від вим'я»): вим'я — під животом, ближче до задніх ніг; теля стає збоку,
    // головою до вимені (ПРОПОЗИЦІЯ, бл. для дорослої корови, × ген розміру матері)
    private static final double UDDER_BACK = 0.45;    // вим'я — на 0,45 бл. позаду середини матері
    private static final double UDDER_Y = 0.55;       // і на 0,55 бл. над землею
    private static final double SIDE = 0.65;          // теля стоїть збоку на 0,65 бл. від вимені (ближче не пускає тіло матері)
    private static final float TURN_STEP = 8F;         // біля вимені повертається до нього на 8° за тік
    private static final double AT_UDDER = 0.25;      // ближче 0,25 бл. до свого місця — п'є
    private final HungryCow cow;
    private HungryCow mother;
    private int drinkTicks = 0;
    private int runTicks = 0;
    private int cooldown = 0;
    private boolean refused = false;
    /** Мати вже вирішила за цей підхід, чи дасть смоктати */
    private boolean weanDecided = false;
    /** Мати не приймає теля, але стоїть на повідку — терпить (крок 5) */
    private boolean forced = false;
    private int udderSearch = 0;   // мати не дала смоктати (відлучення, Fij 01.12)

    public DrinkMilkGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private boolean motherOk() {
        return mother != null && mother.isAlive()
                && mother.milk.amount() >= drinkUnits() && mother.milk.isLactating()
                && cow.distanceToSqr(mother) <= Math.min(cow.family.knowRange(), 64) * Math.min(cow.family.knowRange(), 64);
    }

    // скільки одиниць випиває за раз: 5 × ген теляти «скільки випиває теля»
    private int drinkUnits() {
        return Math.max(1, (int) Math.round(CowMilk.CALF_DRINK * cow.gene(CowGenes.Gene.CALF_DRINK)));
    }

    @Override
    public boolean canUse() {
        if (!cow.isBaby() || cow.ragdollPhase != 0 || cow.newbornBusy()) return false;   // лежить тілом (новонароджене) — ще не встало
        // новонароджене, що ще не знайшло вим'я, шукає його одразу, щойно хоч трохи голодне (не чекає мозку)
        boolean firstMeal = !cow.foundUdder && com.gigongibus.hungrycows.CowCalfhood.stage(cow) == com.gigongibus.hungrycows.CowCalfhood.Stage.NEWBORN
                && cow.hunger >= 15;
        if (!firstMeal && !cow.shouldSeekFood()) return false;   // лежить тілом (новонароджене) — ще не встало
        if (cooldown > 0) { cooldown--; return false; }
        cooldown = 20;
        mother = cow.family.findMother();
        // заховане теля (Fij, 01.12) само до матері не йде — п'є, коли вона прийшла
        if (mother != null && com.gigongibus.hungrycows.CowCalfhood.stage(cow) == com.gigongibus.hungrycows.CowCalfhood.Stage.HIDING
                && cow.distanceTo(mother) > 3.5) return false;
        return motherOk();
    }

    @Override
    public boolean canContinueToUse() {
        return !refused && motherOk() && drinkTicks < DRINK_TICKS && runTicks < MAX_RUN_TICKS;
    }

    @Override
    public void start() {
        drinkTicks = 0;
        runTicks = 0;
        refused = false;
        weanDecided = false;
        forced = false;
    }

    @Override
    public void tick() {
        if (mother == null) return;
        if (cow.distanceToSqr(mother) > REACH * REACH) {
            cow.getLookControl().setLookAt(mother, 30.0F, 30.0F);
            runTicks++;
            if (runTicks == 1 || runTicks % 10 == 0) cow.getNavigation().moveTo(mother, 1.2);
            return;
        }
        // відлучення (Fij, 01.12): підліток і старше — мати дедалі частіше не дає смоктати; вирішує, щойно теля підійшло
        // (раніше — коли вже стоїть під вименем: велике теля часом туди не протискалось, і мати так і не відмовляла)
        if (!weanDecided) {
            weanDecided = true;
            // відкинуте теля (крок 5): мати не дає смоктати, хіба що вона на повідку — тоді терпить
            if (mother.bond.rejects(cow)) {
                if (mother.isLeashed()) forced = true;
                else { refuse(); cow.bond.refusedByMother++; return; }
            }
            if (cow.getRandom().nextDouble() < com.gigongibus.hungrycows.CowCalfhood.refuseChance(cow, mother)) { refuse(); return; }
        }
        net.minecraft.world.phys.Vec3 udder = udder(), spot = spot(udder);
        cow.getLookControl().setLookAt(udder.x, udder.y, udder.z, 20.0F, 40.0F);
        if (cow.foundUdder && horiz(cow.position(), spot) > AT_UDDER) {   // уже знає, де вим'я, — підходить під нього
            runTicks++;
            mother.nurseUntil = mother.tickCount + 10;
            if (runTicks % 10 == 1) cow.getNavigation().moveTo(spot.x, mother.getY(), spot.z, 0.6);
            if (cow.getNavigation().isDone()) cow.getMoveControl().setWantedPosition(spot.x, mother.getY(), spot.z, 0.4);
            return;
        }
        // новонароджене вперше шукає вим'я: обнюхує живіт, тицяється з різних боків (3–7 с), потім знаходить
        if (!cow.foundUdder) {
            if (udderSearch == 0) udderSearch = com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MIN
                    + cow.getRandom().nextInt(com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MAX - com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MIN);
            mother.nurseUntil = mother.tickCount + 10;
            if (--udderSearch <= 0) { cow.foundUdder = true; return; }
            if (udderSearch % 25 == 0) {
                // тицяється вздовж живота матері — то ближче до передніх ніг, то до вимені
                net.minecraft.world.phys.Vec3 back = back(mother).scale((cow.getRandom().nextDouble() - 0.3) * mother.sizeScale());
                cow.getNavigation().moveTo(spot.x - back.x, mother.getY(), spot.z - back.z, 0.6);
                cow.sniff();
            }
            return;
        }
        cow.getNavigation().stop();
        // повертається мордою до вимені (тулубом, потроху)
        float want = (float) Math.toDegrees(Math.atan2(-(udder.x - cow.getX()), udder.z - cow.getZ()));
        float turn = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(want - cow.getYRot()), -TURN_STEP, TURN_STEP);
        if (Math.abs(turn) > 0.5F) { float y = cow.getYRot() + turn; cow.setYRot(y); cow.yBodyRot = y; cow.bodyYaw = y; }
        mother.nurseUntil = mother.tickCount + 10;   // мати стоїть, поки теля п'є
        drinkTicks++;
        cow.suckleUntil = cow.tickCount + 5;   // хвостик метляє (гравцю)
        // смоктання: тихе «плямкання» часто, іноді теля штурхає вим'я головою (Fij прийняв ідею)
        if (drinkTicks % 12 == 0) cow.playSound(SoundEvents.GENERIC_DRINK, 0.3F, 1.5F + cow.getRandom().nextFloat() * 0.2F);
        if (drinkTicks >= DRINK_TICKS && mother.milk.take(drinkUnits())) {
            cow.hunger = Math.max(0, cow.hunger - (int) Math.round(DRINK_HUNGER * cow.gene(CowGenes.Gene.CALF_DRINK)));
            cow.thirst = Math.max(0, cow.thirst - HungryCow.CALF_MILK_THIRST);   // молоко гасить і спрагу
            cow.chem.onNursing();
            cow.drankColostrum(mother);
            cow.lastDrankTick = cow.tickCount;
            net.minecraft.world.phys.Vec3 u = udder();
            double r = Math.toRadians(cow.yHeadRot), mouth = 0.45 * cow.sizeScale() * cow.ageScale();
            cow.lastDrinkUdder = Math.hypot(cow.getX() - Math.sin(r) * mouth - u.x, cow.getZ() + Math.cos(r) * mouth - u.z);   // молозиво: перші доби — захист від хвороб
            cow.onAte();
            mother.chem.onNursing();
            if (forced) mother.bond.onForcedFeed(cow);
            cow.tell("Теля " + cow.family.name + " попило молока в " + mother.family.name
                    + " (лишилось " + mother.milk.amount() + ")");
        }
    }

    /** Напрям «назад» від морди матері (горизонтально) */
    private static net.minecraft.world.phys.Vec3 back(HungryCow m) {
        double r = Math.toRadians(m.yBodyRot);
        return new net.minecraft.world.phys.Vec3(Math.sin(r), 0, -Math.cos(r));
    }

    private net.minecraft.world.phys.Vec3 udder() {
        double k = mother.sizeScale();
        return mother.position().add(back(mother).scale(UDDER_BACK * k)).add(0, UDDER_Y * k, 0);
    }

    /** Де стати: збоку від вимені, з того боку, де теля зараз */
    private net.minecraft.world.phys.Vec3 spot(net.minecraft.world.phys.Vec3 udder) {
        net.minecraft.world.phys.Vec3 b = back(mother), side = new net.minecraft.world.phys.Vec3(-b.z, 0, b.x);
        net.minecraft.world.phys.Vec3 to = cow.position().subtract(udder);
        if (to.x * side.x + to.z * side.z < 0) side = side.scale(-1);
        return udder.add(side.scale(SIDE * mother.sizeScale()));
    }

    private static double horiz(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** Мати відвертається й легенько відганяє теля головою; теля пів хвилини не пробує */
    private void refuse() {
        refused = true;
        cooldown = com.gigongibus.hungrycows.CowCalfhood.REFUSE_COOLDOWN;
        mother.getLookControl().setLookAt(cow, 30F, 30F);
        net.minecraft.world.phys.Vec3 push = cow.position().subtract(mother.position());
        push = new net.minecraft.world.phys.Vec3(push.x, 0, push.z);
        double force = mother.bond.rejects(cow) ? com.gigongibus.hungrycows.CowBond.REJECT_PUSH : 0.3;   // відкинуте відштовхує сильніше
        if (push.lengthSqr() > 1e-4) cow.setDeltaMovement(cow.getDeltaMovement().add(push.normalize().scale(force)).add(0, 0.1, 0));
        // мати робить крок геть (відвертається)
        net.minecraft.world.phys.Vec3 away = mother.position().subtract(cow.position()).normalize().scale(2.5).add(mother.position());
        mother.getNavigation().moveTo(away.x, away.y, away.z, 0.8);
        mother.playSound(com.gigongibus.hungrycows.ModSounds.MOO.get(), 0.6F, 0.7F);   // невдоволене низьке мукання
        cow.tell(mother.family.name + " не дала " + cow.family.name + " смоктати");
        weanRefusals++;
    }

    /** Скільки разів матері відмовляли (для тестів) */
    public static int weanRefusals = 0;

    @Override
    public void stop() {
        mother = null;
        drinkTicks = 0;
        runTicks = 0;
        cow.getNavigation().stop();
    }
}
