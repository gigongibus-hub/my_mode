package com.gigongibus.hungrycows.ai;

import com.gigongibus.hungrycows.CowCalfhood;
import com.gigongibus.hungrycows.CowCharacter;
import com.gigongibus.hungrycows.HungryCow;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Гра телят (етап 9; Fij, 08.12, крок 3 «дитсадок і гра»). Чотири ігри:
 * НАЗДОГАНЯЛКИ — одне тікає, друге доганяє, догнало — міняються; БОДАННЯ — лоб у лоб, легенько штовхаються (без шкоди);
 * КОЗЛИКИ — само по собі підстрибує й пробігає кілька кроків; ДО ГРАВЦЯ — допитливе теля підходить до спокійного гравця,
 * нюхає й відскакує, і знову.
 * Як часто — за віком (`CowCalfhood.playEvery`): найбільше в дитсадку; лише сите, спокійне, вдень і не під дощем.
 * Парну гру починає одне теля й «запрошує» товариша (`playMate`/`playKind` на ньому) — обидва грають ту саму гру.
 * Числа — у `CowCalfhood` («Крок 3»).
 */
public class PlayGoal extends Goal {
    public static final int CHASE = 0, BUTT = 1, FROLIC = 2, PLAYER = 3;
    private static final int CHECK_EVERY = 100;
    private static final int ACCEPT_TICKS = 20;   // товариш не прийняв запрошення за 1 с (зайнятий) — гри немає
    private static final int TAG_PAUSE = 30;
    /** Для тестів: > 0 — грається в середньому раз на стільки секунд (замість віку) */
    public static double TEST_EVERY = -1;
    /** Для тестів: скільки разів почалась кожна гра (CHASE, BUTT, FROLIC, PLAYER) */
    public static final int[] STARTED = new int[4];
    public static int tags = 0, butts = 0;       // після «догнало» 1,5 с не можна догнати назад    // раз на 5 с кидає кубик (шанс = 5 с / «у середньому раз на»)

    private final HungryCow cow;
    private HungryCow mate;
    private Player player;
    private int kind, ticks, until, nextCheck = 0, nextAction, count, rounds;
    private static final double BUTT_SLACK = 0.6;   // тіла не дають зійтись ближче ~1,1 бл. — «лоб у лоб» з запасом
    private static final int MEET_GIVE_UP = 160;    // за 8 с не зійшлись — кидають
    private boolean met;
    private boolean chaser, backing;   // chaser — роль на початку (далі — cow.playChaser)
    private Vec3 runTo;

    public PlayGoal(HungryCow cow) {
        this.cow = cow;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.JUMP, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    private static final boolean DEBUG = System.getenv("HC_PLAY_DEBUG") != null;   // налагодження: стан телят у журнал раз на 10 с

    private static boolean ready(HungryCow c) {
        return c.isBaby() && c.isAlive() && CowCalfhood.playEvery(c) > 0 && c.fear < CowCalfhood.PLAY_FEAR_MAX
                && c.hunger < CowCalfhood.PLAY_HUNGER_MAX && !c.sleeping && !c.isNightTime() && !c.newbornBusy()
                && !HungryCow.rainReaches(c.level(), c.blockPosition()) && !c.isInWater();
    }

    private boolean playerOk(Player p) {
        return p.isAlive() && !p.isSpectator() && !HungryCow.hidden(p) && !p.isSprinting() && cow.trustOf(p) >= 0;
    }

    @Override
    public boolean canUse() {
        if (DEBUG && cow.isBaby() && cow.tickCount % 200 < 2) org.slf4j.LoggerFactory.getLogger("play").info("[play] {} етап {} голод {} страх {} сон {} ніч {} готове {} цілі {}",
                cow.family.name, CowCalfhood.stage(cow), cow.hunger, cow.fear, cow.sleeping, cow.isNightTime(), ready(cow),
                cow.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).toList());
        // запросив товариш — граємо одразу
        if (cow.playKind >= 0 && cow.playMate != null && cow.tickCount < cow.playUntil && ready(cow) && cow.playMate.isAlive()) {
            mate = cow.playMate;
            kind = cow.playKind;
            chaser = cow.playChaser;
            until = cow.playUntil;
            return true;
        }
        if (!ready(cow) || cow.tickCount < nextCheck) return false;
        nextCheck = cow.tickCount + CHECK_EVERY;
        double every = TEST_EVERY > 0 ? TEST_EVERY : CowCalfhood.playEvery(cow);
        if (cow.getRandom().nextDouble() >= CHECK_EVERY / 20.0 / every) return false;
        if (DEBUG) org.slf4j.LoggerFactory.getLogger("play").info("[play] {} кубик випав (кожні {} с)", cow.family.name, every);
        mate = null;
        double best = Double.MAX_VALUE;
        for (HungryCow c : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(CowCalfhood.PLAY_MATE_RANGE),
                c -> c != cow && ready(c) && c.playKind < 0)) {
            double d = c.distanceToSqr(cow);
            if (d < best) { best = d; mate = c; }
        }
        player = null;
        if (cow.character.fraction(CowCharacter.Trait.CURIOSITY) >= CowCalfhood.PLAY_PLAYER_CURIOSITY) {
            Player p = cow.level().getNearestPlayer(cow, CowCalfhood.PLAY_PLAYER_RANGE);
            if (p != null && playerOk(p)) player = p;
        }
        double r = cow.getRandom().nextDouble();
        if (mate != null) {
            kind = r < CowCalfhood.PLAY_CHASE ? CHASE : r < CowCalfhood.PLAY_CHASE + CowCalfhood.PLAY_BUTT ? BUTT
                    : r < CowCalfhood.PLAY_CHASE + CowCalfhood.PLAY_BUTT + CowCalfhood.PLAY_FROLIC || player == null ? FROLIC : PLAYER;
        } else {
            kind = player != null && r < 0.3 ? PLAYER : FROLIC;
        }
        if (kind == CHASE || kind == BUTT) {
            until = cow.tickCount + (kind == CHASE
                    ? CowCalfhood.CHASE_MIN + cow.getRandom().nextInt(CowCalfhood.CHASE_MAX - CowCalfhood.CHASE_MIN + 1)
                    : CowCalfhood.BUTT_MIN + cow.getRandom().nextInt(CowCalfhood.BUTT_MAX - CowCalfhood.BUTT_MIN + 1));
            chaser = cow.getRandom().nextBoolean();
            mate.playMate = cow;           // запрошує товариша
            mate.playKind = kind;
            mate.playChaser = !chaser;
            mate.playUntil = until;
        } else {
            mate = null;
            until = cow.tickCount + 200;   // козлики / до гравця — щонайдовше 10 с
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (cow.tickCount >= until || !cow.isAlive() || cow.fear >= CowCalfhood.PLAY_FEAR_MAX || cow.sleeping) return false;
        return switch (kind) {
            // товариш вийшов із гри (його покликала мати, злякалось…) — і це кидає (перевірка в грі: одне теля 8 с бодалось саме)
            case CHASE, BUTT -> mate != null && mate.isAlive() && mate.playMate == cow
                    && !(ticks > ACCEPT_TICKS && mate.playKind >= 0) && mate.distanceTo(cow) < CowCalfhood.PLAY_MATE_RANGE * 1.5;
            case FROLIC -> count > 0;
            case PLAYER -> player != null && playerOk(player) && rounds > 0 && player.distanceTo(cow) < CowCalfhood.PLAY_PLAYER_RANGE * 1.5;
            default -> false;
        };
    }

    @Override
    public void start() {
        ticks = 0;
        nextAction = 0;
        backing = false;
        met = false;
        runTo = null;
        cow.playKind = -1;   // запрошення прийнято
        if (mate != null) cow.playMate = mate;   // обидва знають, з ким грають (вийшов один — виходить і другий)
        cow.playChaser = chaser;
        cow.playTagAt = cow.tickCount;
        STARTED[kind]++;
        if (DEBUG) org.slf4j.LoggerFactory.getLogger("play").info("[play] {} ПОЧАЛО гру {} з {}", cow.family.name, kind, mate == null ? "—" : mate.family.name);
        switch (kind) {
            case CHASE -> cow.status("грається в наздоганялки з " + mate.family.name);
            case BUTT -> cow.status("бодається з " + mate.family.name);
            case FROLIC -> {
                count = CowCalfhood.FROLIC_HOPS_MIN + cow.getRandom().nextInt(CowCalfhood.FROLIC_HOPS_MAX - CowCalfhood.FROLIC_HOPS_MIN + 1);
                cow.status("бавиться");
            }
            case PLAYER -> {
                rounds = CowCalfhood.PLAYER_ROUNDS_MIN + cow.getRandom().nextInt(CowCalfhood.PLAYER_ROUNDS_MAX - CowCalfhood.PLAYER_ROUNDS_MIN + 1);
                cow.status("цікавиться гравцем");
            }
        }
        cow.psyche.stimulate(0.3);
    }

    @Override
    public void tick() {
        ticks++;
        switch (kind) {
            case CHASE -> chase();
            case BUTT -> butt();
            case FROLIC -> frolic();
            case PLAYER -> towardPlayer();
        }
    }

    /** Наздоганялки: доганяє — біжить до товариша; тікає — від нього; догнало — міняються ролями (роль — `cow.playChaser`, спільна для обох) */
    private void chase() {
        if (mate == null) return;
        if (cow.playChaser) {
            if (ticks % 5 == 1) cow.getNavigation().moveTo(mate, CowCalfhood.CHASE_SPEED);
            if (cow.distanceTo(mate) < CowCalfhood.CHASE_TAG && cow.tickCount - cow.playTagAt > TAG_PAUSE) {   // догнало!
                cow.playChaser = false;
                mate.playChaser = true;
                cow.playTagAt = mate.playTagAt = cow.tickCount;
                tags++;
                runTo = null;
                if (cow.onGround()) cow.setDeltaMovement(cow.getDeltaMovement().add(0, CowCalfhood.FROLIC_JUMP * 0.7, 0));
                cow.playSound(com.gigongibus.hungrycows.ModSounds.MOO.get(), 0.3F, 1.8F);   // тоненько мукнуло
            }
        } else if (runTo == null || ticks % 15 == 1 || cow.getNavigation().isDone()) {
            runTo = DefaultRandomPos.getPosAway(cow, 6, 3, mate.position());
            if (runTo != null) cow.getNavigation().moveTo(runTo.x, runTo.y, runTo.z, CowCalfhood.RUN_SPEED);
        }
    }

    /** Бодання: підходить лоб у лоб, стоїть, раз на 1–1,6 с легенько штовхаються */
    private void butt() {
        if (mate == null) return;
        double reach = CowCalfhood.BUTT_DIST * Math.max(0.6, cow.ageScale());
        double d = cow.distanceTo(mate);
        cow.getLookControl().setLookAt(mate, 30F, 30F);
        if (d > reach + BUTT_SLACK) {
            if (ticks % 10 == 1) cow.getNavigation().moveTo(mate, 0.8);
            if (!met && ticks > MEET_GIVE_UP) until = cow.tickCount;   // так і не зійшлись — кидає
            return;
        }
        if (!met) {   // зійшлись — бодаються 4–8 с відтепер
            met = true;
            until = Math.max(until, cow.tickCount + CowCalfhood.BUTT_MIN + cow.getRandom().nextInt(CowCalfhood.BUTT_MAX - CowCalfhood.BUTT_MIN + 1));
        }
        cow.getNavigation().stop();
        float face = (float) Math.toDegrees(Math.atan2(-(mate.getX() - cow.getX()), mate.getZ() - cow.getZ()));
        float turn = net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(face - cow.getYRot()), -10F, 10F);
        if (Math.abs(turn) > 0.5F) { float y = cow.getYRot() + turn; cow.setYRot(y); cow.yBodyRot = y; }
        cow.anim(HungryCow.Anim.PREPARE);   // голова донизу
        if (ticks >= nextAction) {
            nextAction = ticks + CowCalfhood.BUTT_EVERY_MIN + cow.getRandom().nextInt(CowCalfhood.BUTT_EVERY_MAX - CowCalfhood.BUTT_EVERY_MIN + 1);
            Vec3 dir = new Vec3(mate.getX() - cow.getX(), 0, mate.getZ() - cow.getZ());
            if (dir.lengthSqr() > 1e-4) {
                dir = dir.normalize().scale(CowCalfhood.BUTT_PUSH);
                mate.setDeltaMovement(mate.getDeltaMovement().add(dir));
                cow.setDeltaMovement(cow.getDeltaMovement().subtract(dir.scale(0.5)));   // відштовхує й саме
                cow.playSound(SoundEvents.GOAT_RAM_IMPACT, 0.25F, 1.6F);   // легенький стук лобами
                butts++;
            }
        }
    }

    /** Козлики: стрибок — трохи вперед і вбік — ще стрибок */
    private void frolic() {
        if (ticks < nextAction || !cow.onGround()) return;
        nextAction = ticks + CowCalfhood.FROLIC_HOP_EVERY_MIN + cow.getRandom().nextInt(CowCalfhood.FROLIC_HOP_EVERY_MAX - CowCalfhood.FROLIC_HOP_EVERY_MIN + 1);
        float yaw = cow.getYRot() + (cow.getRandom().nextFloat() - 0.5F) * 120F;
        cow.setYRot(yaw);
        cow.yBodyRot = yaw;
        double r = Math.toRadians(yaw);
        cow.setDeltaMovement(cow.getDeltaMovement().add(-Math.sin(r) * CowCalfhood.FROLIC_FORWARD, CowCalfhood.FROLIC_JUMP, Math.cos(r) * CowCalfhood.FROLIC_FORWARD));
        count--;
    }

    /** До гравця: підходить, нюхає ~1 с, відскакує на кілька блоків, постоїть — і знову */
    private void towardPlayer() {
        if (player == null) return;
        cow.getLookControl().setLookAt(player, 30F, 30F);
        if (backing) {
            if (cow.getNavigation().isDone() && ticks >= nextAction) { backing = false; ticks = 0; }
            return;
        }
        if (cow.distanceTo(player) > CowCalfhood.PLAYER_NEAR) {
            if (ticks % 10 == 1) cow.getNavigation().moveTo(player, 0.7);
            nextAction = ticks + CowCalfhood.PLAYER_SNIFF;
            return;
        }
        cow.getNavigation().stop();
        if (ticks == nextAction - CowCalfhood.PLAYER_SNIFF + 1) cow.sniff();
        if (ticks >= nextAction) {   // понюхало — відскакує
            Vec3 away = DefaultRandomPos.getPosAway(cow, 4, 2, player.position());
            if (away != null) cow.getNavigation().moveTo(away.x, away.y, away.z, CowCalfhood.RUN_SPEED);
            if (cow.onGround()) cow.setDeltaMovement(cow.getDeltaMovement().add(0, CowCalfhood.FROLIC_JUMP, 0));
            backing = true;
            nextAction = ticks + 30;
            rounds--;
        }
    }

    @Override
    public void stop() {
        if (DEBUG) org.slf4j.LoggerFactory.getLogger("play").info("[play] {} кінець гри {} через {} тіків", cow.family.name, kind, ticks);
        if (mate != null && mate.playMate == cow) { mate.playKind = -1; }
        cow.playKind = -1;
        cow.playMate = null;
        mate = null;
        player = null;
        count = 0;
        rounds = 0;
        cow.getNavigation().stop();
    }
}
