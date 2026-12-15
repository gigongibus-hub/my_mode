package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * ХВОРОБИ (Fij, 22.11: «скільки реальні, стільки й наші»). Ящур і вузликова хвороба шкіри. Старий «кашель» (`CowDisease`) лишився.
 * Перебіг: зараження → тихий час (ознак немає, ще не заразна) → хворіє (жар, кволість, кульгає, менше молока; заражає інших) →
 * наприкінці один кидок: помре чи одужає. Шанс смерті — за таблицею Fij: вік (теля / доросла / стара) і догляд гравця
 * (добрий — поганий; лікар — окремо, крок 5). Догляд рахується весь час хвороби: ізольована, не спрагла, не голодна, спокійна.
 * Одужала: молоко вдвічі менше ще 10 діб. Самі пухирі й вузлики видно лише лупою (крок 2), у світі — лише поведінка й комахи.
 * Ящур: від корови поруч, із тієї ж води чи сіна, і на руках гравця (торкнувся хворої — заніс здоровій). Вузликову носять комахи
 * (видно над хворою коровою): лише в теплі, без дощу, біля води — більше.
 */
public class CowInfection {
    public enum Kind {
        FMD("ящур"), LSD("вузликова хвороба шкіри");
        public final String title;
        Kind(String t) { title = t; }
    }

    public enum Phase { NONE, HIDDEN, ILL }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // Тривалість (доби гри; справжні — так і в грі, Fij). Ящур: тихий час 2–14 діб (найчастіше 2–8), пухирі гояться ~2 тижні.
    public static final double FMD_HIDDEN_MIN = 2, FMD_HIDDEN_MAX = 8;
    public static final double FMD_ILL_MIN = 10, FMD_ILL_MAX = 15;
    // Вузликова: тихий час 4–14 діб, хворіє 2–4 тижні
    public static final double LSD_HIDDEN_MIN = 4, LSD_HIDDEN_MAX = 14;
    public static final double LSD_ILL_MIN = 14, LSD_ILL_MAX = 28;

    // Шанс смерті наприкінці (Fij): {лікар, добрий догляд гравця, поганий} для теляти / дорослої / старої
    public static final double[][] FMD_DEATH = { { 0.12, 0.13, 0.24 }, { 0.05, 0.07, 0.14 }, { 0.15, 0.19, 0.25 } };
    public static final double[][] LSD_DEATH = { { 0.07, 0.09, 0.25 }, { 0.03, 0.06, 0.16 }, { 0.11, 0.16, 0.20 } };

    // Що хвороба робить
    public static final double FEVER = 1.5;            // жар +1,5 °C (нездужання → менше їсть, мозок відчуває)
    public static final double FMD_SLOW = 0.25;        // ящур: кульгає (пухирі між копитами) −25%
    public static final double LSD_SLOW = 0.15;        // вузликова: набряки −15%
    public static final double MILK_ILL = 0.5;         // хворіє — молока вдвічі менше …
    public static final double MILK_AFTER = 0.5;       // … і після одужання ще 10 діб (Fij) — теж удвічі
    public static final double MILK_AFTER_DAYS = 10;
    // Після одужання не хворіє тим самим (ПРОПОЗИЦІЯ: ящур ~пів року, вузликова — усе життя)
    public static final double FMD_IMMUNE_DAYS = 180;

    // Ящур: як заражає (ПРОПОЗИЦІЯ, Fij погодився з видами)
    public static final double FMD_RANGE = 3;          // корова ближче 3 бл. …
    public static final double FMD_NEAR_CHANCE = 0.10; // … раз на 10 с 10%
    public static final double FMD_SPOT_CHANCE = 0.30; // пила/їла там, де пила/їла хвора (за добу), — 30%
    public static final double SPOT_RADIUS = 3;        // «те саме місце» — ближче 3 бл.
    public static final int SPOT_TICKS = 24000;        // місце заразне 1 добу
    public static final double HAND_CHANCE = 0.25;     // гравець торкнувся хворої, потім здорової — 25%
    public static final int HAND_TICKS = 20 * 60 * 5;  // «заразні руки» 5 хв (вода змиває)
    // Вузликова: комахи
    public static final double LSD_RANGE = 12;         // комахи долітають до 12 бл. …
    public static final double LSD_CHANCE = 0.04;      // … раз на 10 с 4% …
    public static final double LSD_WATER_BONUS = 2;    // … біля води (8 бл.) — удвічі частіше
    public static final float WARM_FROM = 0.5F;        // комахи лише там, де тепло (рівнини 0,8 — так, тайга 0,25 — ні)
    public static final int SPREAD_EVERY = 10;         // перевірка раз на 10 с
    // Звідки береться (ПРОПОЗИЦІЯ — спитати Fij): раз на добу гри шанс на кожну корову
    public static final double FMD_OUTBREAK = 0.001;   // ящур — 0,1% (принесли з села, від торговця)
    public static final double LSD_OUTBREAK = 0.003;   // вузликова — 0,3%, лише в теплі біля води
    // Догляд (раз на хв гри): частка «добрих» хвилин; від неї шанс між «добрим» і «поганим»
    public static final double ISOLATED_RANGE = 8;     // ізольована — інших корів ближче 8 бл. немає
    public static final int CARE_FEAR_MAX = 20;        // спокійна — страх менше 20
    public static final int CARE_HUNGER_MAX = 50;      // нагодована — голод менше 50
    public static final int CARE_EVERY = 60;           // догляд перевіряється раз на 60 с

    /** Для тестів: множник шансів зараження; шанс смерті (−1 — за таблицею) */
    public static double TEST_SPREAD = 1;
    public static double TEST_DEATH = -1;

    private static final UUID SLOW_ID = UUID.fromString("4c8e2a51-7d3b-4f6a-9e21-5b7c0d9a3e14");

    private final HungryCow cow;
    public Kind kind;
    public Phase phase = Phase.NONE;
    private double left;                 // скільки ще (секунди гри × TIME_SPEED)
    private double careGood, careAll;    // догляд: хвилин добрих / усього
    public boolean vetCare;              // лікує тваринний лікар (крок 5)
    private double afterSeconds;         // скільки ще молоко після хвороби вдвічі менше
    private double fmdImmune;            // скільки ще не хворіти ящуром
    private boolean lsdImmune;           // вузликовою вже хворіла — більше ні
    private boolean slowApplied;
    private int secondCount;

    public CowInfection(HungryCow cow) {
        this.cow = cow;
    }

    public boolean ill() { return phase == Phase.ILL; }

    public boolean has(Kind k) { return phase != Phase.NONE && kind == k; }

    /** Заразна (у тихий час ще ні) */
    public boolean contagious() { return phase == Phase.ILL; }

    /** Заразитись; true — заразилась */
    public boolean infect(Kind k) {
        if (phase != Phase.NONE || !cow.isAlive()) return false;
        if (k == Kind.FMD && fmdImmune > 0) return false;
        if (k == Kind.LSD && lsdImmune) return false;
        kind = k;
        phase = Phase.HIDDEN;
        left = days(k == Kind.FMD ? FMD_HIDDEN_MIN : LSD_HIDDEN_MIN, k == Kind.FMD ? FMD_HIDDEN_MAX : LSD_HIDDEN_MAX);
        careGood = careAll = 0;
        vetCare = false;
        cow.tell(cow.family.name + " заразилась (" + k.title + "), поки без ознак");
        return true;
    }

    /** Одразу хворіє (для команди й тестів) */
    public void startIll(Kind k) {
        if (phase == Phase.NONE && !infect(k)) return;
        kind = k;
        left = 0;
        phase = Phase.HIDDEN;
        advance();
    }

    /** Для тестів: хвороба скінчиться за секунду */
    public void finishSoon() {
        left = 1;
    }

    private double days(double min, double max) {
        return (min + cow.getRandom().nextDouble() * (max - min)) * CowCycle.SECONDS_PER_DAY;
    }

    public double fever() {
        return ill() ? FEVER * cow.gene(CowGenes.Gene.FEVER) : 0;
    }

    /** Множник молока (хворіє і ще 10 діб після) */
    public double milkFactor() {
        if (ill()) return MILK_ILL;
        return afterSeconds > 0 ? MILK_AFTER : 1;
    }

    // ---------- раз на секунду ----------

    public void secondTick() {
        secondCount++;
        double step = CowCycle.TIME_SPEED;
        if (afterSeconds > 0) afterSeconds = Math.max(0, afterSeconds - step);
        if (fmdImmune > 0) fmdImmune = Math.max(0, fmdImmune - step);
        if (phase == Phase.NONE) {
            outbreak();
        } else {
            left -= step;
            if (phase == Phase.ILL) {
                if (secondCount % CARE_EVERY == 0) care();
                if (secondCount % SPREAD_EVERY == 0) spread();
                if (kind == Kind.LSD && secondCount % 2 == 0) insects();
            }
            if (left <= 0) advance();
            if (!cow.isAlive()) return;
        }
        applySlow();
    }

    private void advance() {
        if (phase == Phase.HIDDEN) {
            phase = Phase.ILL;
            left = days(kind == Kind.FMD ? FMD_ILL_MIN : LSD_ILL_MIN, kind == Kind.FMD ? FMD_ILL_MAX : LSD_ILL_MAX)
                    * cow.genes.inverse(CowGenes.Gene.RECOVERY_SPEED);
            cow.tell(cow.family.name + " захворіла: " + kind.title);
            applySlow();
            return;
        }
        // кінець хвороби — один кидок
        double death = TEST_DEATH >= 0 ? TEST_DEATH : deathChance(kind, ageGroup(), vetCare, care01()) * cow.genes.inverse(CowGenes.Gene.IMMUNITY);
        Kind was = kind;
        phase = Phase.NONE;
        kind = null;
        if (cow.getRandom().nextDouble() < death) {
            cow.tell(cow.family.name + " померла від хвороби (" + was.title + ")");
            applySlow();
            cow.kill();
            return;
        }
        afterSeconds = MILK_AFTER_DAYS * CowCycle.SECONDS_PER_DAY;
        if (was == Kind.FMD) fmdImmune = FMD_IMMUNE_DAYS * CowCycle.SECONDS_PER_DAY;
        else lsdImmune = true;
        cow.tell(cow.family.name + " одужала (" + was.title + ")");
    }

    /** 0 — теля, 1 — доросла, 2 — стара */
    public int ageGroup() {
        if (cow.isBaby()) return 0;
        return cow.aging.old() ? 2 : 1;
    }

    /** Шанс смерті: лікар — свій стовпчик; гравець — між «поганим» (догляд 0) і «добрим» (догляд 1) */
    public static double deathChance(Kind k, int age, boolean vet, double care) {
        double[] row = (k == Kind.FMD ? FMD_DEATH : LSD_DEATH)[age];
        if (vet) return row[0];
        care = Math.max(0, Math.min(1, care));
        return row[2] + (row[1] - row[2]) * care;
    }

    /** Догляд за час хвороби, 0…1 (ще не рахувався — 0,5) */
    public double care01() {
        return careAll <= 0 ? 0.5 : careGood / careAll;
    }

    private void care() {
        boolean isolated = cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(ISOLATED_RANGE),
                o -> o != cow && o.isAlive() && !cow.getUUID().equals(o.family.motherIdOrNull())).isEmpty();   // своє теля — можна
        boolean water = cow.thirst < HungryCow.THIRSTY_AT;
        boolean food = cow.hunger < CARE_HUNGER_MAX;
        boolean calm = cow.fear < CARE_FEAR_MAX;
        double score = ((isolated ? 1 : 0) + (water ? 1 : 0) + (food ? 1 : 0) + (calm ? 1 : 0)) / 4.0;
        careGood += score;
        careAll += 1;
    }

    // ---------- як передається ----------

    private void spread() {
        if (kind == Kind.FMD) {
            for (HungryCow o : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(FMD_RANGE),
                    o -> o != cow && o.isAlive() && o.infection.phase == Phase.NONE)) {
                double c = FMD_NEAR_CHANCE * TEST_SPREAD * o.infectionFactor()
                        * o.genes.inverse(CowGenes.Gene.CONTACT_INFECTION_RESIST) * o.psyche.sicknessFactor();
                if (o.getRandom().nextDouble() < c) o.infection.infect(Kind.FMD);
            }
        } else if (insectsActive(cow.level(), cow.blockPosition())) {
            double bonus = nearWater(cow.level(), cow.blockPosition()) ? LSD_WATER_BONUS : 1;
            for (HungryCow o : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(LSD_RANGE),
                    o -> o != cow && o.isAlive() && o.infection.phase == Phase.NONE)) {
                double c = LSD_CHANCE * bonus * TEST_SPREAD * o.infectionFactor() * o.psyche.sicknessFactor();
                if (o.getRandom().nextDouble() < c) o.infection.infect(Kind.LSD);
            }
        }
    }

    /** Комахи літають: тепло й без дощу */
    public static boolean insectsActive(Level level, BlockPos pos) {
        if (level.isRainingAt(pos.above())) return false;
        return level.getBiome(pos).value().getBaseTemperature() >= WARM_FROM;
    }

    static boolean nearWater(Level level, BlockPos pos) {
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-8, -2, -8), pos.offset(8, 2, 8)))
            if (level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)) return true;
        return false;
    }

    private static final DustParticleOptions INSECT = new DustParticleOptions(new Vector3f(0.12F, 0.1F, 0.08F), 0.6F);

    /** Рій дрібних комах над хворою (видно здалеку, Fij) */
    private void insects() {
        if (!(cow.level() instanceof ServerLevel s) || !insectsActive(s, cow.blockPosition())) return;
        s.sendParticles(INSECT, cow.getX(), cow.getY() + cow.getBbHeight() + 0.3, cow.getZ(), 4, 0.6, 0.35, 0.6, 0.02);
    }

    /** Новий випадок без джерела поруч (раз на добу кидок; ПРОПОЗИЦІЯ) */
    private void outbreak() {
        int perDay = CowCycle.SECONDS_PER_DAY / Math.max(1, CowCycle.TIME_SPEED);
        if ((secondCount + cow.getId()) % perDay != 0) return;
        if (cow.getRandom().nextDouble() < FMD_OUTBREAK * cow.infectionFactor()) { infect(Kind.FMD); return; }
        if (insectsActive(cow.level(), cow.blockPosition()) && nearWater(cow.level(), cow.blockPosition())
                && cow.getRandom().nextDouble() < LSD_OUTBREAK * cow.infectionFactor()) infect(Kind.LSD);
    }

    // ---------- спільна вода й сіно, руки гравця (ящур) ----------

    private static final Map<Level, Map<Long, Long>> SPOTS = new java.util.WeakHashMap<>();
    /** Світ закрився — забути його (інакше старий світ лишається в пам'яті; ModForgeEvents.onLevelUnload) */
    public static void forget(Level level) { SPOTS.remove(level); }

    /** Корова пила чи їла сіно тут: хвора — лишає заразу, здорова — може підхопити */
    public void atSharedSpot(boolean water) {
        Level level = cow.level();
        long now = level.getGameTime();
        Map<Long, Long> m = SPOTS.computeIfAbsent(level, k -> new HashMap<>());
        if (has(Kind.FMD) && contagious()) { m.put(cow.blockPosition().asLong(), now + SPOT_TICKS); return; }
        if (phase != Phase.NONE) return;
        BlockPos here = cow.blockPosition();
        for (Iterator<Map.Entry<Long, Long>> it = m.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Long> e = it.next();
            if (e.getValue() < now) { it.remove(); continue; }
            if (BlockPos.of(e.getKey()).distSqr(here) > SPOT_RADIUS * SPOT_RADIUS) continue;
            double c = FMD_SPOT_CHANCE * TEST_SPREAD * cow.infectionFactor()
                    * cow.genes.inverse(water ? CowGenes.Gene.WATER_INFECTION_RESIST : CowGenes.Gene.HAY_INFECTION_RESIST);
            if (cow.getRandom().nextDouble() < c) infect(Kind.FMD);
            return;
        }
    }

    /** Гравець торкнувся корови (будь-яке ПКМ): від хворої — «заразні руки», здоровій — може занести */
    public void touchedBy(Player p) {
        CompoundTag d = p.getPersistentData();
        long now = cow.level().getGameTime();
        if (p.isInWater()) d.remove("HcFmdHands");
        if (has(Kind.FMD) && contagious()) { d.putLong("HcFmdHands", now + HAND_TICKS); return; }
        if (phase != Phase.NONE || d.getLong("HcFmdHands") < now) return;
        double c = HAND_CHANCE * TEST_SPREAD * cow.infectionFactor() * cow.genes.inverse(CowGenes.Gene.CONTACT_INFECTION_RESIST);
        if (cow.getRandom().nextDouble() < c) infect(Kind.FMD);
    }

    // ---------- вигляд ----------

    private void applySlow() {
        boolean slow = ill();
        double amount = !slow ? 0 : kind == Kind.FMD ? FMD_SLOW : LSD_SLOW;
        AttributeInstance inst = cow.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst == null) return;
        AttributeModifier m = inst.getModifier(SLOW_ID);
        if (slow == slowApplied && (m == null ? 0 : -m.getAmount()) == amount) return;
        inst.removeModifier(SLOW_ID);
        if (slow) inst.addTransientModifier(new AttributeModifier(SLOW_ID, "Infection", -amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
        slowApplied = slow;
    }

    /** Рядок для книги (творчий режим) */
    public String line() {
        if (phase == Phase.HIDDEN) return "Заражена: " + kind.title + " (ще без ознак, ~" + Math.max(1, Math.round(left / CowCycle.SECONDS_PER_DAY)) + " діб)";
        if (phase == Phase.ILL) return "Хворіє: " + kind.title + " (ще ~" + Math.max(1, Math.round(left / CowCycle.SECONDS_PER_DAY))
                + " діб; догляд " + Math.round(care01() * 100) + "%, смерть ~" + Math.round(deathChance(kind, ageGroup(), vetCare, care01()) * 100) + "%)";
        if (afterSeconds > 0) return "Одужала, молоко вдвічі менше ще ~" + Math.round(afterSeconds / CowCycle.SECONDS_PER_DAY) + " діб";
        return null;
    }

    public void save(CompoundTag tag) {
        CompoundTag t = new CompoundTag();
        t.putString("Phase", phase.name());
        if (kind != null) t.putString("Kind", kind.name());
        t.putDouble("Left", left);
        t.putDouble("CareGood", careGood);
        t.putDouble("CareAll", careAll);
        t.putBoolean("Vet", vetCare);
        t.putDouble("After", afterSeconds);
        t.putDouble("FmdImmune", fmdImmune);
        t.putBoolean("LsdImmune", lsdImmune);
        tag.put("Infection", t);
    }

    public void load(CompoundTag tag) {
        if (!tag.contains("Infection")) return;
        CompoundTag t = tag.getCompound("Infection");
        try { phase = Phase.valueOf(t.getString("Phase")); } catch (IllegalArgumentException e) { phase = Phase.NONE; }
        try { kind = t.contains("Kind") ? Kind.valueOf(t.getString("Kind")) : null; } catch (IllegalArgumentException e) { kind = null; }
        if (kind == null) phase = Phase.NONE;
        left = t.getDouble("Left");
        careGood = t.getDouble("CareGood");
        careAll = t.getDouble("CareAll");
        vetCare = t.getBoolean("Vet");
        afterSeconds = t.getDouble("After");
        fmdImmune = t.getDouble("FmdImmune");
        lsdImmune = t.getBoolean("LsdImmune");
    }
}
