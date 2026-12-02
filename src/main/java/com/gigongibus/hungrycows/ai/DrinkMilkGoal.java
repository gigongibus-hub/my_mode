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
    private final HungryCow cow;
    private HungryCow mother;
    private int drinkTicks = 0;
    private int runTicks = 0;
    private int cooldown = 0;
    private boolean refused = false;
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
        if (!cow.isBaby() || cow.ragdollPhase != 0) return false;   // лежить тілом (новонароджене) — ще не встало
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
    }

    @Override
    public void tick() {
        if (mother == null) return;
        cow.getLookControl().setLookAt(mother, 30.0F, 30.0F);
        if (cow.distanceToSqr(mother) > REACH * REACH) {
            runTicks++;
            if (runTicks == 1 || runTicks % 10 == 0) cow.getNavigation().moveTo(mother, 1.2);
            return;
        }
        // новонароджене вперше шукає вим'я: обнюхує живіт, тицяється з різних боків (3–7 с), потім знаходить
        if (!cow.foundUdder) {
            if (udderSearch == 0) udderSearch = com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MIN
                    + cow.getRandom().nextInt(com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MAX - com.gigongibus.hungrycows.CowCalfhood.UDDER_SEARCH_MIN);
            mother.nurseUntil = mother.tickCount + 10;
            if (--udderSearch <= 0) { cow.foundUdder = true; return; }
            if (udderSearch % 25 == 0) {
                double a = cow.getRandom().nextDouble() * Math.PI * 2;
                cow.getNavigation().moveTo(mother.getX() + Math.cos(a) * 0.9, mother.getY(), mother.getZ() + Math.sin(a) * 0.9, 0.6);
                cow.sniff();
            }
            return;
        }
        cow.getNavigation().stop();
        // відлучення (Fij, 01.12): підліток і старше — мати дедалі частіше не дає смоктати (рішення одне на підхід)
        if (drinkTicks == 0 && cow.getRandom().nextDouble() < com.gigongibus.hungrycows.CowCalfhood.refuseChance(cow, mother)) {
            refuse();
            return;
        }
        mother.nurseUntil = mother.tickCount + 10;   // мати стоїть, поки теля п'є
        drinkTicks++;
        if (drinkTicks % 40 == 0) cow.playSound(SoundEvents.GENERIC_DRINK, 0.5F, 1.2F);
        if (drinkTicks >= DRINK_TICKS && mother.milk.take(drinkUnits())) {
            cow.hunger = Math.max(0, cow.hunger - (int) Math.round(DRINK_HUNGER * cow.gene(CowGenes.Gene.CALF_DRINK)));
            cow.thirst = Math.max(0, cow.thirst - HungryCow.CALF_MILK_THIRST);   // молоко гасить і спрагу
            cow.chem.onNursing();
            cow.drankColostrum(mother);   // молозиво: перші доби — захист від хвороб
            cow.onAte();
            mother.chem.onNursing();
            cow.tell("Теля " + cow.family.name + " попило молока в " + mother.family.name
                    + " (лишилось " + mother.milk.amount() + ")");
        }
    }

    /** Мати відвертається й легенько відганяє теля головою; теля пів хвилини не пробує */
    private void refuse() {
        refused = true;
        cooldown = com.gigongibus.hungrycows.CowCalfhood.REFUSE_COOLDOWN;
        mother.getLookControl().setLookAt(cow, 30F, 30F);
        net.minecraft.world.phys.Vec3 push = cow.position().subtract(mother.position());
        push = new net.minecraft.world.phys.Vec3(push.x, 0, push.z);
        if (push.lengthSqr() > 1e-4) cow.setDeltaMovement(cow.getDeltaMovement().add(push.normalize().scale(0.3)).add(0, 0.1, 0));
        // мати робить крок геть (відвертається)
        net.minecraft.world.phys.Vec3 away = mother.position().subtract(cow.position()).normalize().scale(2.5).add(mother.position());
        mother.getNavigation().moveTo(away.x, away.y, away.z, 0.8);
        mother.playSound(SoundEvents.COW_AMBIENT, 0.6F, 0.7F);   // невдоволене низьке мукання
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
