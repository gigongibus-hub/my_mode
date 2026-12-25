package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * МАТИ Й ТЕЛЯ (Fij, 08.12: «доробити все» — план дитинства, кроки 4 і 5 + прийняті ідеї).
 * Крок 4 — загубилось і розлука: теля, що відбилося далі своєї межі, «губиться» (кличе частіше, тривожиться, іде туди, де
 * востаннє бачило матір); мати помічає, що теля надовго зникло, — шукає (іде до нього, а за парканом стоїть якомога ближче й
 * мукає). Зустрілись — обом окситоцин, серця, тихе мукання.
 * Крок 5 — відкидання: мати після пологів часом не приймає теля (перше теля, слабкий материнський інстинкт, друге з двійні):
 * не вилизує, не дає смоктати; прив'язана на повідку — терпить, і після кількох годувань приймає. Таке теля може піти до іншої
 * самки (як сирота). Чуже теля: самка, що щойно втратила своє, приймає охочіше, а та, що має своє, — неохоче.
 * Ще: друге теля з двійні слабше; мати прощається з мертвим телям (стоїть на місці, нюхає, тихо мукає).
 * Усі числа — ПРОПОЗИЦІЯ (Fij може змінити).
 */
public class CowBond {

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // --- теля загубилось ---
    public static final double LOST_EXTRA = 4;             // далі межі свого віку ще на 4 бл. …
    public static final int LOST_AFTER = 10;               // … 10 с поспіль — «загубилось»
    public static final int LOST_CALL_EVERY = 3;           // загублене кличе раз на 3 с (звичайно 5)
    public static final double LOST_CORTISOL = 0.5;        // тривога: кортизол +0,5/с
    public static final double FOUND_NEAR = 4;             // ближче 4 бл. — знайшлись
    // --- мати шукає ---
    public static final double MISSING_EXTRA = 8;          // теля далі межі свого віку ще на 8 бл. (або його не видно в 96 бл.) …
    public static final int MISSING_AFTER = 20;            // … 20 с — мати починає шукати
    public static final double MISSING_SCAN = 96;          // де мати шукає своє теля (бл.)
    public static final int SEARCH_TICKS = 2400;           // шукає до 2 хв …
    public static final int SEARCH_PAUSE = 1200;           // … потім хвилину пасеться й знову
    public static final int SEARCH_MOO_EVERY = 80;         // мукає раз на 4 с
    public static final double SEARCH_CORTISOL = 0.4;      // кортизол +0,4/с (молока менше)
    public static final double REUNION_OXYTOCIN = 15;      // зустріч — окситоцин обом
    // --- відкидання ---
    public static final double REJECT_BASE = 0.03;         // будь-яка мати 3% …
    public static final double REJECT_FIRST_CALF = 0.05;   // … перше теля +5%
    public static final double REJECT_LOW_MATERNAL = 0.08; // … слабкий материнський інстинкт до +8%
    public static final double REJECT_TWIN = 0.10;         // … друге з двійні +10%
    public static final int ACCEPT_FEEDS = 3;              // на повідку дала смоктати 3 рази — прийняла
    public static final double ACCEPT_PER_DAY = 0.10;      // або сама: 10% на добу
    public static final int REJECT_REFUSALS_FOR_FOSTER = 2;// відігнала двічі — теля шукає іншу самку
    public static final double REJECT_PUSH = 0.45;         // відштовхує сильніше, ніж при відлученні
    // --- чуже теля (FindFosterGoal) ---
    public static final float FOSTER_REJECT_GRIEVING = 0.15F;   // щойно втратила своє теля — майже завжди приймає
    public static final float FOSTER_REJECT_HAS_OWN = 0.85F;    // має своє теля — майже завжди відганяє
    public static final int GRIEVING_DAYS = 5;                  // «щойно» = 5 діб
    // --- слабше теля з двійні ---
    public static final float WEAK_TWIN_HEALTH = 0.8F;     // здоров'я ×0,8
    public static final double WEAK_TWIN_LIE = 1.3;        // перший раз лежить довше
    public static final double WEAK_TWIN_STUMBLE = 0.6;    // спотикається частіше (відстань між падіннями ×0,6)
    public static final double WEAK_TWIN_HUNGER = 1.2;     // голодніє швидше
    // --- прощання з мертвим телям ---
    public static final double FAREWELL_RANGE = 32;        // мати була ближче 32 бл.
    public static final int FAREWELL_MIN = 400, FAREWELL_MAX = 800;   // стоїть 20–40 с

    private final HungryCow cow;

    // теля
    private int lostSeconds = 0;
    public boolean lost = false;
    public BlockPos lastMotherPos = null;   // де востаннє бачило / чуло матір
    public boolean weakTwin = false;
    public int refusedByMother = 0;          // скільки разів відкинула мати

    // мати
    private int missingSeconds = 0;
    public boolean searching = false;
    public BlockPos lastCalfPos = null;
    private int searchUntil = 0, searchPauseUntil = 0;
    public UUID rejected = null;             // теля, яке мати не прийняла
    public int acceptFeeds = 0;
    private int rejectSeconds = 0;
    public long calfLostAt = -1;             // коли (час світу) померло її теля
    public BlockPos farewellPos = null;
    public int farewellUntil = 0;

    public CowBond(HungryCow cow) {
        this.cow = cow;
    }

    // ---------- раз на секунду (з HungryCow) ----------
    public void secondTick() {
        if (cow.isBaby()) calfSecond();
        else motherSecond();
        if (DEBUG && (cow.tickCount / 20) % 5 == 0) debugLine();
    }

    /** Налагодження (змінна середовища HC_BOND_DEBUG): раз на 5 с у журнал — де корова, з ким, що робить */
    public static final boolean DEBUG = System.getenv("HC_BOND_DEBUG") != null;

    private void debugLine() {
        StringBuilder b = new StringBuilder("[bond] ").append(cow.family.name)
                .append(cow.isBaby() ? " теля " + CowCalfhood.stage(cow) : " доросла")
                .append(String.format(" @%.1f,%.1f", cow.getX(), cow.getZ()));
        HungryCow m = cow.isBaby() ? cow.family.findMother() : null;
        if (m != null) b.append(String.format(" мати %s %.1f бл. межа %.0f", m.family.name, cow.distanceTo(m), CowCalfhood.maxDistance(cow)));
        if (lost) b.append(" ЗАГУБИЛОСЬ");
        if (searching) b.append(" ШУКАЄ");
        if (rejected != null) b.append(" НЕ ПРИЙМАЄ (" + acceptFeeds + ")");
        if (refusedByMother > 0) b.append(" відганяли " + refusedByMother);
        if (cow.nanny) b.append(" НЯНЬКА");
        if (cow.isLeashed()) b.append(" на повідку");
        b.append(" голод ").append(cow.hunger).append(" цілі ")
                .append(cow.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName().replace("Goal", ""))
                        .collect(java.util.stream.Collectors.joining(",")));
        com.mojang.logging.LogUtils.getLogger().info(b.toString());
    }

    private void calfSecond() {
        HungryCow m = cow.family.findMother();
        double far = CowCalfhood.maxDistance(cow);
        CowCalfhood.Stage st = CowCalfhood.stage(cow);
        if (m == null || far < 0 || st == CowCalfhood.Stage.HIDING || st == CowCalfhood.Stage.NEWBORN) {
            setLost(false, m);
            lostSeconds = 0;
            return;
        }
        double d = cow.distanceTo(m);
        if (d <= far || cow.vision.canSee(m)) lastMotherPos = m.blockPosition();
        if (d > far + LOST_EXTRA && !cow.vision.canSee(m)) {
            if (++lostSeconds >= LOST_AFTER) setLost(true, m);
        } else {
            lostSeconds = 0;
            if (lost && d <= far) setLost(false, d <= FOUND_NEAR && cow.vision.canSee(m) ? m : null);   // повернулось у свою межу; впритул і бачить — зустріч
        }
        if (lost) cow.chem.addStress(LOST_CORTISOL);
    }

    private void setLost(boolean v, HungryCow m) {
        if (v == lost) return;
        lost = v;
        if (v) cow.tell("Теля " + cow.family.name + " загубилось");
        else if (m != null) reunion(m, cow);
    }

    private void motherSecond() {
        if (farewellPos != null && cow.tickCount > farewellUntil) farewellPos = null;
        // відкинуте теля — сама потроху приймає
        if (rejected != null && ++rejectSeconds % 1200 == 0 && cow.getRandom().nextDouble() < ACCEPT_PER_DAY) accept();
        if (!cow.repro.isFemale()) return;
        HungryCow calf = null;
        double best = Double.MAX_VALUE;
        for (HungryCow c : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(MISSING_SCAN),
                c -> c.isAlive() && c.isBaby() && cow.isMotherOf(c) && !rejects(c))) {
            double d = c.distanceToSqr(cow);
            if (d < best) { best = d; calf = c; }
        }
        if (calf == null) { missingSeconds = 0; stopSearch(); return; }
        CowCalfhood.Stage st = CowCalfhood.stage(calf);
        double far = CowCalfhood.maxDistance(calf);
        if (far < 0 || st == CowCalfhood.Stage.HIDING || st == CowCalfhood.Stage.NEWBORN) { missingSeconds = 0; stopSearch(); return; }
        double d = Math.sqrt(best);
        boolean sees = cow.vision.canSee(calf);
        if (d <= far || sees) lastCalfPos = calf.blockPosition();
        if (d > far + MISSING_EXTRA && !sees) {
            missingSeconds++;
        } else {
            missingSeconds = 0;
            // знайшлись — лише впритул І бачать одне одного (перевірка в грі 15.12: через кам'яну стіну за 3 бл. «знаходились»,
            // мати заспокоювалась біля стіни, а теля лишалось замкненим; тепер мати шукає далі й мукає біля огорожі)
            if (searching && d <= FOUND_NEAR && sees) { stopSearch(); reunion(cow, calf); }
        }
        if (!searching && missingSeconds >= MISSING_AFTER && cow.tickCount >= searchPauseUntil) {
            searching = true;
            searchUntil = cow.tickCount + SEARCH_TICKS;
            lastCalfPos = calf.blockPosition();   // чує й чує запах — приблизно знає, куди йти
            cow.tell(cow.family.name + " шукає теля " + calf.family.name);
        }
        if (searching) {
            cow.chem.addStress(SEARCH_CORTISOL);
            if (cow.tickCount >= searchUntil) {
                searching = false;
                searchPauseUntil = cow.tickCount + SEARCH_PAUSE;
            }
        }
    }

    private void stopSearch() {
        searching = false;
    }

    /** Зустрілись: окситоцин обом, серця, тихе мукання матері */
    public static void reunion(HungryCow mother, HungryCow calf) {
        mother.chem.onPetted(REUNION_OXYTOCIN, 5);
        calf.chem.onPetted(REUNION_OXYTOCIN, 5);
        mother.playSound(com.gigongibus.hungrycows.ModSounds.HUM.get(), 1.0F, 1.0F);
        if (mother.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.HEART, calf.getX(), calf.getEyeY() + 0.3, calf.getZ(), 2, 0.3, 0.2, 0.3, 0);
            sl.sendParticles(ParticleTypes.HEART, mother.getX(), mother.getEyeY() + 0.3, mother.getZ(), 1, 0.3, 0.2, 0.3, 0);
        }
        mother.tell(mother.family.name + " знайшла теля " + calf.family.name);
        reunions++;
    }

    /** Скільки разів зустрілись (для тестів) */
    public static int reunions = 0;

    // ---------- відкидання ----------

    /** Після пологів: чи прийме мати це теля */
    public void maybeReject(HungryCow calf, boolean secondTwin) {
        double maternal = cow.character.fraction(CowCharacter.Trait.MATERNAL);
        double chance = REJECT_BASE + (cow.repro.births() <= 1 ? REJECT_FIRST_CALF : 0)
                + REJECT_LOW_MATERNAL * (1 - maternal) + (secondTwin ? REJECT_TWIN : 0);
        if (cow.getRandom().nextDouble() < chance * testRejectFactor) reject(calf);
    }

    /** Для тестів: множник шансу відкинути (0 — ніколи, великий — завжди) */
    public static double testRejectFactor = 1;

    public void reject(HungryCow calf) {
        rejected = calf.getUUID();
        acceptFeeds = 0;
        rejectSeconds = 0;
        cow.tell(cow.family.name + " не приймає теля " + calf.family.name);
    }

    public boolean rejects(HungryCow calf) {
        return rejected != null && rejected.equals(calf.getUUID());
    }

    /** Теля попило, поки мати на повідку: ще крок до того, щоб прийняла */
    public void onForcedFeed(HungryCow calf) {
        if (++acceptFeeds >= ACCEPT_FEEDS) accept();
        else cow.tell(cow.family.name + " терпить теля " + calf.family.name + " (" + acceptFeeds + "/" + ACCEPT_FEEDS + ")");
    }

    private void accept() {
        if (rejected == null) return;
        if (cow.level() instanceof ServerLevel sl && sl.getEntity(rejected) instanceof HungryCow calf && calf.isAlive()) {
            calf.bond.refusedByMother = 0;
            reunion(cow, calf);
            cow.tell(cow.family.name + " прийняла своє теля " + calf.family.name);
        }
        rejected = null;
        acceptFeeds = 0;
    }

    /** Теля відкинуте своєю матір'ю (і вже кілька разів відганяла) — можна шукати іншу самку */
    public boolean needsFoster() {
        HungryCow m = cow.family.findMother();
        return m != null && m.bond.rejects(cow) && refusedByMother >= REJECT_REFUSALS_FOR_FOSTER;
    }

    /** Щойно втратила теля (для чужого теляти) */
    public boolean grieving() {
        return calfLostAt >= 0 && cow.level().getGameTime() - calfLostAt < GRIEVING_DAYS * 24000L;
    }

    /** Її теля померло: запам'ятати й піти попрощатись, якщо була поруч */
    public void onCalfDied(HungryCow calf) {
        calfLostAt = cow.level().getGameTime();
        if (cow.distanceTo(calf) <= FAREWELL_RANGE) {
            farewellPos = calf.blockPosition();
            farewellUntil = cow.tickCount + FAREWELL_MIN + cow.getRandom().nextInt(FAREWELL_MAX - FAREWELL_MIN);
        }
    }

    public Vec3 lastMother() {
        return lastMotherPos == null ? null : Vec3.atBottomCenterOf(lastMotherPos);
    }

    // ---------- збереження ----------
    public void save(CompoundTag tag) {
        CompoundTag c = new CompoundTag();
        c.putBoolean("WeakTwin", weakTwin);
        c.putInt("Refused", refusedByMother);
        if (lastMotherPos != null) c.putLong("LastMother", lastMotherPos.asLong());
        if (lastCalfPos != null) c.putLong("LastCalf", lastCalfPos.asLong());
        if (rejected != null) c.putUUID("Rejected", rejected);
        c.putInt("AcceptFeeds", acceptFeeds);
        c.putLong("CalfLostAt", calfLostAt);
        tag.put("Bond", c);
    }

    public void load(CompoundTag tag) {
        if (!tag.contains("Bond")) return;
        CompoundTag c = tag.getCompound("Bond");
        weakTwin = c.getBoolean("WeakTwin");
        refusedByMother = c.getInt("Refused");
        lastMotherPos = c.contains("LastMother") ? BlockPos.of(c.getLong("LastMother")) : null;
        lastCalfPos = c.contains("LastCalf") ? BlockPos.of(c.getLong("LastCalf")) : null;
        rejected = c.hasUUID("Rejected") ? c.getUUID("Rejected") : null;
        acceptFeeds = c.getInt("AcceptFeeds");
        calfLostAt = c.contains("CalfLostAt") ? c.getLong("CalfLostAt") : -1;
    }
}
