package com.gigongibus.hungrycows;

import com.gigongibus.hungrycows.CowCharacter.Trait;
import com.gigongibus.hungrycows.CowGenes.Gene;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Мозок корови (крок 7; етап 8 плану — мозок із часток). Раз на пів секунди дивиться на відчуття й на те, що навколо,
 * дає кожній із 21 дії бал і вибирає дію з відповідним шансом.
 * Бал = інстинкт (як старі правила) + ген схильності + мозок із часток (LobeNet, ~500 нейронів; спершу майже нульовий, вчиться за життя).
 * Рефлекси (голодування, виснаження, паніка, пологи, подавлення, захист теляти, ворожа корова) — поза мозком.
 * Коли мозок вимкнено (BRAIN_ENABLED / команда), корова діє за старими правилами.
 * Усі числа зібрані на початку файлу.
 */
public class CowBrain {

    // ================= ПЕРЕМИКАЧ =================
    public static final boolean BRAIN_ENABLED = true;    // чи ввімкнений мозок після запуску гри
    public static boolean enabled = BRAIN_ENABLED;       // змінює команда /hungrycows brain on|off (до перезапуску)

    // ================= ЯК ЧАСТО =================
    public static final int DECIDE_EVERY_TICKS = 10;     // вибір дії раз на пів секунди
    public static final int SENSE_EVERY_TICKS = 20;      // огляд навколо раз на секунду
    // скільки тримати дію й коли перемикатись — тепер у life.Commitment (прихильність і накопичувачі; було «5 с, потім кубик»)
    public static final double TEMPERATURE = 1.0;        // більше = вибір випадковіший
    public static final int STUCK_TICKS = 40;            // якщо вибрана дія 2 с не виходить (немає їжі, друга тощо) ...
    public static final int BLOCK_TICKS = 200;           // ... мозок відкладає її на 10 с і вибирає іншу

    // ================= ДЕ ДИВИТЬСЯ =================
    public static final double COW_RANGE = 16;
    public static final double SCARY_RANGE = 10;
    public static final double PLAYER_RANGE = 12;
    public static final int RUMINATE_AFTER_MEAL_TICKS = 3600; // ремигає до 3 хв після їжі
    public static final int EAT_MIN_HUNGER = 5;          // зовсім сита не піде їсти, хоч би що вирішив мозок

    // ================= ГЕНИ СХИЛЬНОСТЕЙ =================
    public static final double GENE_BIAS = 1.0;          // ген 0 або 100 додає до балу дії −1 або +1

    // ================= НЕЙРОМЕРЕЖА =================
    // (етап 8: стара мережа 29→12→10 замінена на мозок із часток — LobeNet)

    // ================= НАВЧАННЯ (7б) =================
    // Спроба = одна дія від початку до кінця. Нагорода = наскільки корові стало краще (самопочуття після − до).
    public static final double LEARN_RATE = 0.02;        // швидкість навчання (повільно: помітно за кілька діб)
    public static final double LEARN_SLOW = 0.5;         // риса «здатність вчитися» 0 — ×0.5 ...
    public static final double LEARN_FAST = 1.5;         // ... 100 — ×1.5
    public static final double CALF_LEARN = 3.0;         // теля вчиться втричі швидше
    public static final int EPISODE_MAX_TICKS = 600;     // довга дія оцінюється щонайменше раз на 30 с
    public static final double REWARD_AVG_RATE = 0.05;   // як швидко звикає до «звичайної» нагороди
    public static final float WEIGHT_LIMIT = 3.0F;       // ваги не більші за це (щоб мозок не «зламався»)
    // самопочуття = комфорт − голод·0.5 − втома·0.5 − страх·0.7 − біль − нездужання·0.5 − самотність·0.3
    public static final double W_THIRST = 0.5;
    public static final double W_HUNGER = 0.5, W_TIRED = 0.5, W_FEAR = 0.7, W_PAIN = 1.0, W_UNWELL = 0.5, W_LONELY = 0.3;

    // ================= 4. ВІДКЛАДЕНІ НАСЛІДКИ =================
    public static final int TRACE_LENGTH = 3;            // нагорода частково дістається ще 3 попереднім діям ...
    public static final double TRACE_DECAY = 0.5;        // ... кожній наступній удвічі менше (½, ¼, ⅛)
    public static final int TRACE_WINDOW_TICKS = 1200;   // ... якщо вони були не давніше 1 хв тому

    // ================= 6. ЗАБУВАННЯ =================
    public static final double WEIGHT_DECAY = 0.0005;    // після кожної спроби всі ваги трохи слабшають (непідтверджене забувається)

    // ================= 5. ПАМ'ЯТЬ МІСЦЬ ВІД СПРОБ =================
    public static final double PLACE_GOOD_REWARD = 0.1;  // спроба з нагородою більше цього — місце «добре»
    public static final double PLACE_BAD_REWARD = -0.2;  // менше цього — «погане»
    public static final double PLACE_BAD_EPISODE = -0.1;

    // ================= 3. ВЧИТЬСЯ ВІД СТАДА =================
    public static final double HERD_IMITATE_RANGE = 6;   // доросла корова дивиться на найближчу корову
    public static final double HERD_IMITATE_BONUS = 0.3; // + до балу її дії (слабше, ніж теля від матері)
    public static final double HERD_IMITATE_RATE = 0.001;
    public static final double LEADER_IMITATE_RANGE = 16; // ватажок ближче цього — стадо робить те саме, що вона ...
    public static final double LEADER_IMITATE_BONUS = 0.6; // ... + до балу її дії
    public static final double LEADER_IMITATE_RATE = 0.002;

    // ================= ТЕЛЯ ПЕРЕЙМАЄ ЗВИЧКИ МАТЕРІ =================
    public static final double IMITATE_RANGE = 10;       // мати ближче цього — теля дивиться на неї
    public static final double IMITATE_BONUS = 1.0;      // + до балу тієї дії, яку зараз робить мати
    public static final double IMITATE_RATE = 0.005;     // і потроху запам'ятовує це (на кожне рішення)

    public enum Action {
        EAT("їсти", Gene.BRAIN_EAT),
        REST("відпочивати", Gene.BRAIN_REST),
        HERD("до стада", Gene.BRAIN_HERD),
        FRIEND("до друга", Gene.BRAIN_FRIEND),
        WANDER("гуляти", Gene.BRAIN_WANDER),
        WARY("стерегтися", Gene.BRAIN_WARY),
        MATE("шукати пару", Gene.BRAIN_MATE),
        FAMILY("до теляти/матері", Gene.BRAIN_FAMILY),
        RUMINATE("жує жуйку", Gene.BRAIN_RUMINATE),
        CURIOUS("цікавитися", Gene.BRAIN_CURIOUS),
        DRINK("пити", Gene.BRAIN_DRINK),
        // етап 8: нові дії
        SNIFF("нюхати", Gene.BRAIN_SNIFF),
        LISTEN("прислухатися", Gene.BRAIN_LISTEN),
        SCRATCH("чесатися", Gene.BRAIN_SCRATCH),
        GROOM("вилизувати подругу", Gene.BRAIN_GROOM),
        LICK_SALT("лизати сіль", Gene.BRAIN_SALT),
        MOO("мукати", Gene.BRAIN_MOO),
        CALL_CALF("кликати теля", Gene.BRAIN_CALL_CALF),
        SEEK_PETTING("підійти погладитися", Gene.BRAIN_PETTING),
        EXPLORE("дослідити нове", Gene.BRAIN_EXPLORE),
        GO_HOME("повернутися додому", Gene.BRAIN_HOME);

        public final String title;
        public final Gene gene;

        Action(String title, Gene gene) {
            this.title = title;
            this.gene = gene;
        }
    }

    private static final Action[] ACTIONS = Action.values();
    // Відчуття (входи мозку), згруповані за частками (етап 8)
    private static final String[] INPUT_NAMES = {
            // зір 0–9
            "бачить корів", "бачить гравців", "бачить друга", "бачить незнайомця", "страшне поруч", "бачить нове",
            "їжа поруч", "бачить рідних", "щось краєм ока", "дальність зору",
            // нюх 10–17
            "страшний запах", "приємні запахи", "чує їжу", "чує матір", "чує кров", "чує дим", "чує самку в тічці", "штиль",
            // слух 18–23
            "злякалась звуку", "приємний звук кличе", "чула клич теляти", "приємні звуки", "чула щось", "звикла до звуків",
            // смак і дотик 24–30
            "хоче солі", "трава набридла", "мокра", "холодно", "свербить", "гладили/вилизували", "смак трави",
            // тіло 31–50
            "голод", "спрага", "втома", "біль", "нездужання", "стрес", "адреналін", "окситоцин", "дофамін", "ендорфіни",
            "здоров'я", "вагітна", "тічка", "материнство", "бажання пари", "спека", "сонна", "теля", "комфорт", "страх",
            // пам'ять 51–66
            "добре місце тут", "нещодавно їла", "ніч", "дощ", "допитливість", "товариськість", "активність", "полохливість",
            "здатність вчитися", "самотність", "подруга поруч", "ворогиня поруч", "знає воду", "знає лизунець", "дім далеко",
            "свіжий поганий спогад"
    };
    private static final LobeNet.Groups GROUPS = new LobeNet.Groups(range(0, 10), range(10, 18), range(18, 24), range(24, 31),
            range(31, 51), range(51, 67));

    private static int[] range(int from, int to) {
        int[] r = new int[to - from];
        for (int i = 0; i < r.length; i++) r[i] = from + i;
        return r;
    }

    public static final int INPUTS = INPUT_NAMES.length;

    private final HungryCow cow;
    private Action current = Action.WANDER;
    private final com.gigongibus.hungrycows.life.Commitment commit =
            new com.gigongibus.hungrycows.life.Commitment(Action.values().length, Action.WANDER.ordinal());
    private int heldTicks = 0;
    private int lastDoingTick = 0;                       // коли востаннє справді виконувала вибрану дію
    private final int[] blockedUntil = new int[Action.values().length];
    private boolean stuck = false;                       // для налагодження: остання дія не виходила
    private final double[] probs = new double[ACTIONS.length];
    private final boolean[] possible = new boolean[ACTIONS.length];
    private final double[] input = new double[INPUTS];

    // що бачить (оновлюється раз на секунду)
    private double nearestCow = 0;           // 0 = немає, 1 = зовсім поруч
    private double scary = 0;
    private boolean friendNear = false;
    private Player stranger = null;
    private LivingEntity family = null;      // мати (для теляти) або власне теля (для матері)
    private double familyDist = 0;
    private boolean foodNear = false;
    private boolean estrusFemaleNear = false;

    // етап 8: мозок із часток (~500 нейронів) — будується, коли вже відомі гени (після завантаження)
    private LobeNet lobes = null;
    private long netSeed;
    private CompoundTag pendingNet = null;
    private double[] netOut = new double[ACTIONS.length];
    // що ще бачить / відчуває (етап 8)
    private int cowsSeen = 0, playersSeen = 0;
    private boolean friendSeen = false, novelSeen = false, familySeen = false, calmPartner = false, scratchPost = false;
    private double friendBond = 0, enemyBond = 0;
    private final double[] lastNet = new double[ACTIONS.length];   // що «підказує досвід» зараз (для книги)

    // поточна спроба
    private boolean epActive = false;
    private Action epAction = Action.WANDER;
    private final double[] epInput = new double[INPUTS];
    private final double[] epProbs = new double[ACTIONS.length];
    private double epStartWellbeing = 0;
    private int epStartTick = 0;
    private double avgReward = 0;
    private double lastReward = 0;
    private int episodes = 0;
    private Action imitated = null;   // що теля зараз переймає від матері (або доросла — від сусідки)
    private boolean imitatingMother = false;
    private boolean imitatingLeader = false;
    private HungryCow nearestCowEntity = null;

    // попередні спроби (для відкладених наслідків)
    private static class Past {
        final double[] x;
        final double[] p;
        final int action;
        final int tick;

        Past(double[] x, double[] p, int action, int tick) {
            this.x = x;
            this.p = p;
            this.action = action;
            this.tick = tick;
        }
    }

    private final java.util.ArrayDeque<Past> past = new java.util.ArrayDeque<>();

    public CowBrain(HungryCow cow) {
        this.cow = cow;
        netSeed = cow.getRandom().nextLong();
    }

    // ---------- для цілей ----------

    // Чи можна зараз робити цю дію (якщо мозок вимкнено — так, діють старі правила)
    public boolean allows(Action a) {
        return !enabled || current == a;
    }

    public boolean is(Action a) {
        return enabled && current == a;
    }

    public Action current() {
        return current;
    }

    public Player stranger() {
        return stranger;
    }

    public LivingEntity family() {
        return family;
    }

    // ---------- щотіку ----------

    public void tick() {
        if (!enabled) return;
        heldTicks++;
        commit.tick();
        if (cow.tickCount % SENSE_EVERY_TICKS == 0) sense();
        if (cow.tickCount % DECIDE_EVERY_TICKS == 0) decide();
    }

    private void sense() {
        double r = COW_RANGE;
        double best = r * r;
        estrusFemaleNear = false;
        nearestCowEntity = null;
        for (HungryCow c : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(r),
                c -> c != cow && c.isAlive())) {
            double d = cow.distanceToSqr(c);
            if (d < best) {
                best = d;
                nearestCowEntity = c;
            }
            if (!cow.repro.isFemale() && c.repro.isFemale() && c.cycle.inEstrus() && !c.cycle.matedThisEstrus()) {
                estrusFemaleNear = true;
            }
        }
        nearestCow = best < r * r ? 1.0 - Math.sqrt(best) / r : 0;

        LivingEntity s = cow.findScary(SCARY_RANGE);
        scary = s != null ? 1.0 - Math.sqrt(cow.distanceToSqr(s)) / SCARY_RANGE : 0;

        friendNear = false;
        stranger = null;
        double strangerDist = PLAYER_RANGE * PLAYER_RANGE;
        for (Player p : cow.level().players()) {
            if (p.isSpectator() || p.hasEffect(MobEffects.INVISIBILITY)) continue;
            double d = cow.distanceToSqr(p);
            if (d > PLAYER_RANGE * PLAYER_RANGE) continue;
            int t = cow.trustOf(p);
            if (t >= CowTrust.FRIEND_FROM) friendNear = true;
            else if (t >= 0 && d < strangerDist) {
                strangerDist = d;
                stranger = p;
            }
        }

        // рідні: для теляти — мати; для матері — найближче власне теля
        family = null;
        familyDist = 0;
        double fr = CowFamily.MOTHER_RANGE;
        if (cow.isBaby()) {
            LivingEntity m = cow.family.findMother();
            if (m == null) m = cow.family.findPlayerMother();
            if (m != null && cow.distanceToSqr(m) < fr * fr) family = m;
        } else if (cow.repro.isFemale()) {
            double bd = fr * fr;
            for (HungryCow calf : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(fr),
                    c -> c.isBaby() && cow.getUUID().equals(c.family.motherIdOrNull()))) {
                double d = cow.distanceToSqr(calf);
                if (d < bd) {
                    bd = d;
                    family = calf;
                }
            }
        }
        if (family != null) familyDist = Math.sqrt(cow.distanceToSqr(family));

        // етап 8: що бачить, з ким дружить, що пам'ятає
        cowsSeen = cow.vision.count(e -> e instanceof HungryCow);
        playersSeen = cow.vision.count(e -> e instanceof Player);
        friendSeen = cow.vision.count(e -> e instanceof Player p && cow.trustOf(p) >= CowTrust.FRIEND_FROM) > 0;
        novelSeen = cow.vision.count(e -> !(e instanceof HungryCow) && !(e instanceof Player) && !cow.isScary(e) && cow.memory.isNovel(e)) > 0;
        familySeen = family != null && cow.vision.canSee(family);
        friendBond = 0;
        enemyBond = 0;
        calmPartner = false;
        for (HungryCow c : cow.level().getEntitiesOfClass(HungryCow.class, cow.getBoundingBox().inflate(8), c -> c != cow && c.isAlive())) {
            double b = cow.touch.bond(c);
            friendBond = Math.max(friendBond, b);
            enemyBond = Math.min(enemyBond, b);
            if (c.fear < 10 && !c.sleeping && c.touch.canGroom() && cow.vision.canSee(c)) calmPartner = true;
        }
        knowsWater = cow.episodes.nearest(CowEpisodes.Place.WATER, p -> true) != null;
        knowsSalt = cow.episodes.nearest(CowEpisodes.Place.SALT, p -> true) != null;
        BlockPos home = cow.home.home();
        homeFar = home == null ? 0 : Math.min(1, Math.sqrt(home.distSqr(cow.blockPosition())) / 32.0);
        recentBad = 0;
        double today = cow.level().getDayTime() / 24000.0;
        for (CowEpisodes.Episode e : cow.episodes.episodes()) {
            if ((e.kind == CowEpisodes.Kind.HIT || e.kind == CowEpisodes.Kind.ATTACK) && today - e.day < 1) recentBad = Math.max(recentBad, e.strength);
        }
        scratchPost = cow.touch.itch > SCRATCH_ITCH && cow.touch.findScratchPost() != null;

        // їжа поруч: трава під ногами й навколо (дешева перевірка 5×5)
        foodNear = false;
        BlockPos o = cow.blockPosition();
        for (int dx = -2; dx <= 2 && !foodNear; dx++) {
            for (int dz = -2; dz <= 2 && !foodNear; dz++) {
                BlockState below = cow.level().getBlockState(o.offset(dx, -1, dz));
                BlockState at = cow.level().getBlockState(o.offset(dx, 0, dz));
                foodNear = below.is(Blocks.GRASS_BLOCK) || at.is(Blocks.GRASS) || at.is(Blocks.TALL_GRASS)
                        || at.is(BlockTags.SMALL_FLOWERS);
            }
        }
    }

    private void fillInputs() {
        CowChemistry ch = cow.chem;
        double[] x = input;
        // зір
        x[0] = Math.min(1, cowsSeen / 5.0);
        x[1] = Math.min(1, playersSeen / 3.0);
        x[2] = friendSeen ? 1 : 0;
        x[3] = stranger != null ? 1 : 0;
        x[4] = scary;
        x[5] = novelSeen ? 1 : 0;
        x[6] = foodNear ? 1 : 0;
        x[7] = familySeen ? 1 : 0;
        x[8] = cow.vision.glance() != null ? 1 : 0;
        x[9] = cow.vision.range() / CowVision.RANGE_DAY;
        // нюх
        x[10] = cow.smell.scariest();
        x[11] = Math.min(1, cow.smell.pleasant() / 3.0);
        x[12] = cow.tickCount - cow.smelledFoodTick < 100 ? 1 : 0;
        x[13] = family != null && cow.isBaby() && cow.smell.smellsMother(family) ? 1 : 0;
        x[14] = cow.smell.smellsKey("blood") ? 1 : 0;
        x[15] = cow.smell.smellsKey("smoke") ? 1 : 0;
        x[16] = estrusFemaleNear ? 1 : 0;
        x[17] = Wind.of(cow.level()).calm() ? 1 : 0;
        // слух
        x[18] = cow.tickCount < cow.hearing.startleUntil ? 1 : 0;
        x[19] = cow.hearing.comeTo != null && cow.tickCount < cow.hearing.comeUntil ? 1 : 0;
        x[20] = x[19] > 0 && cow.hearing.comeWhy.contains("клич") ? 1 : 0;
        x[21] = Math.min(1, cow.hearing.pleasantNow() / 3.0);
        x[22] = cow.tickCount - cow.hearing.lastHeardTick() < 100 ? 1 : 0;
        x[23] = cow.hearing.maxHabit();
        // смак і дотик
        x[24] = cow.taste.salt / 100.0;
        x[25] = cow.taste.boredom(net.minecraft.world.item.Items.GRASS) * 2;
        x[26] = cow.touch.wet ? 1 : 0;
        x[27] = cow.touch.cold ? 1 : 0;
        x[28] = cow.touch.itch / 100.0;
        x[29] = cow.tickCount - cow.touch.lastTouchedTick < 600 ? 1 : 0;
        x[30] = (cow.taste.tastiness(net.minecraft.world.item.Items.GRASS) + 1) / 2;
        // тіло
        x[31] = ch.hungerFelt() / 100.0;
        x[32] = cow.thirst / 100.0;
        x[33] = ch.fatigueFelt() / 100.0;
        x[34] = ch.feelPain() / 100.0;
        x[35] = ch.feelUnwell() / 100.0;
        x[36] = ch.feelStress() / 100.0;
        x[37] = ch.adrenalineLevel() / 100.0;
        x[38] = ch.oxytocinLevel() / 100.0;
        x[39] = ch.dopamineLevel() / 100.0;
        x[40] = ch.endorphinLevel() / 100.0;
        x[41] = cow.getHealth() / cow.getMaxHealth();
        x[42] = cow.repro.isPregnant() ? 1 : 0;
        x[43] = cow.repro.isFemale() && cow.cycle.inEstrus() ? 1 : 0;
        x[44] = ch.feelMotherhood() / 100.0;
        x[45] = ch.feelMating() / 100.0;
        x[46] = cow.heat.heat / 100.0;
        x[47] = cow.sleep.sleepiness / 100.0;
        x[48] = cow.isBaby() ? 1 : 0;
        x[49] = ch.feelComfort() / 100.0;
        x[50] = ch.fearFelt() / 100.0;
        // пам'ять
        x[51] = (cow.memory.placeValue(cow.blockPosition()) + 1) / 2;
        x[52] = cow.recentlyAte(RUMINATE_AFTER_MEAL_TICKS) ? 1 : 0;
        x[53] = cow.isNightTime() ? 1 : 0;   // «ніч» корови (у жаркому біомі зсунута)
        x[54] = cow.level().isRainingAt(cow.blockPosition()) ? 1 : 0;
        x[55] = cow.character.fraction(Trait.CURIOSITY);
        x[56] = cow.character.fraction(Trait.SOCIABILITY);
        x[57] = cow.character.fraction(Trait.ACTIVITY);
        x[58] = cow.character.fraction(Trait.FEARFULNESS);
        x[59] = cow.character.fraction(Trait.LEARNING);
        x[60] = ch.loneliness() / 100.0;
        x[61] = Math.max(0, friendBond) / 100.0;
        x[62] = Math.max(0, -enemyBond) / 100.0;
        x[63] = knowsWater ? 1 : 0;
        x[64] = knowsSalt ? 1 : 0;
        x[65] = homeFar;
        x[66] = recentBad;
    }

    private boolean knowsWater, knowsSalt;
    private double homeFar = 0, recentBad = 0;

    // Що взагалі можливо зараз
    private void fillPossible() {
        boolean adult = !cow.isBaby();
        possible[Action.EAT.ordinal()] = cow.hunger >= EAT_MIN_HUNGER && !cow.choking;
        possible[Action.REST.ordinal()] = cow.fatigue > 5 && !cow.cycle.inEstrus();
        possible[Action.HERD.ordinal()] = nearestCow > 0;
        possible[Action.FRIEND.ordinal()] = friendNear;
        possible[Action.WANDER.ordinal()] = true;
        possible[Action.WARY.ordinal()] = scary > 0;
        possible[Action.MATE.ordinal()] = adult && (cow.repro.isFemale()
                ? cow.cycle.inEstrus() && !cow.cycle.matedThisEstrus() && !cow.repro.isPregnant()
                : cow.getAge() == 0 && estrusFemaleNear);
        possible[Action.FAMILY.ordinal()] = family != null && familyDist > 3.0;
        possible[Action.RUMINATE.ordinal()] = adult && cow.recentlyAte(RUMINATE_AFTER_MEAL_TICKS) && !cow.wantsFood();
        possible[Action.CURIOUS.ordinal()] = stranger != null;
        possible[Action.DRINK.ordinal()] = !cow.isBaby() && cow.thirst >= EAT_MIN_HUNGER;
        // етап 8
        possible[Action.SNIFF.ordinal()] = true;
        possible[Action.LISTEN.ordinal()] = cow.tickCount - cow.hearing.lastHeardTick() < 200;
        possible[Action.SCRATCH.ordinal()] = cow.touch.itch > SCRATCH_ITCH && scratchPost;
        possible[Action.GROOM.ordinal()] = calmPartner && cow.touch.canGroom();
        possible[Action.LICK_SALT.ordinal()] = adult && cow.taste.wantsSalt();
        possible[Action.MOO.ordinal()] = true;
        possible[Action.CALL_CALF.ordinal()] = adult && family != null && familyDist > CALL_CALF_FROM;
        possible[Action.SEEK_PETTING.ordinal()] = friendSeen;
        possible[Action.EXPLORE.ordinal()] = novelSeen;
        possible[Action.GO_HOME.ordinal()] = adult && cow.home.home() != null && homeFar > 0.25 && !cow.isNightTime();
        // відкладені дії (не виходили) поки неможливі; прогулянка можлива завжди
        for (Action a : ACTIONS) {
            if (a != Action.WANDER && cow.tickCount < blockedUntil[a.ordinal()]) possible[a.ordinal()] = false;
        }
    }

    public static final double SCRATCH_ITCH = 25;        // чесатися хочеться від свербежу 25
    public static final double CALL_CALF_FROM = 10;      // кличе теля, коли воно далі 10 бл.

    // Інстинкт: бал дії за старими правилами (0 — «на межі», більше — хочеться)
    private double instinct(Action a) {
        double hunger = cow.chem.hungerFelt() / 100.0;
        double tired = cow.chem.fatigueFelt() / 100.0;
        double fear = cow.chem.fearFelt() / 100.0;
        double scaredAt = cow.scaredAt() / 100.0;
        double hungryAt = cow.hungryAt() / 100.0;
        double lonely = cow.chem.loneliness() / 100.0, social = input[56], active = input[57], curious = input[55];
        double motherhood = input[44], comfort = input[49];
        return switch (a) {
            case EAT -> 10 * (hunger - hungryAt) + (foodNear ? 0.5 : 0);
            case REST -> 10 * (tired - HungryCow.TIRED_AT / 100.0) - 3 * fear;
            case WARY -> 12 * (fear - scaredAt / 2);
            case HERD -> 3 * lonely + 2 * social * (1 - nearestCow)
                    + (cow.cycle.inProestrus() || cow.cycle.inEstrus() ? 2 : cow.cycle.inMetestrus() ? 0.5 : 0) - 1.5;
            case FRIEND -> 1 + 2 * social - 3 * hunger;
            case WANDER -> 0.5 + active - 2 * tired - 2 * hunger;
            case MATE -> 4;
            case FAMILY -> (cow.isBaby() ? 3 : 2 * motherhood) * Math.min(1, familyDist / 10.0) + 0.5;
            case RUMINATE -> 1.5 + comfort - 3 * fear;
            case CURIOUS -> 3 * curious - 5 * fear - 1;
            case DRINK -> 10 * (cow.chem.thirstFelt() / 100.0 - HungryCow.THIRSTY_AT / 100.0);
            case SNIFF -> 2 * input[10] + (input[12] > 0 && foodNear ? 0 : input[12] * hunger * 2) + 0.5 * curious - 1.8;
            case LISTEN -> 1.5 * input[22] * (1 - input[23]) + input[18] - 2.5;   // не частіше за їжу: голодна не стоїть і не слухає
            case SCRATCH -> 4 * (cow.touch.itch / 100.0) - 1;
            case GROOM -> 1 + 2 * social - 3 * hunger - 3 * fear - (cow.isNightTime() ? 2 : 0) - 1.0;   // було −0,5: вилизували надто часто (Fij)
            case LICK_SALT -> 6 * (cow.taste.salt / 100.0 - 0.4) + 0.5;
            case MOO -> 2.5 * lonely + (cow.repro.isFemale() && cow.cycle.inEstrus() ? 1.5 : 0) - 2;
            case CALL_CALF -> 2 * motherhood + familyDist / 10.0 - 0.5;
            case SEEK_PETTING -> 2 * (1 - input[38]) + 1.5 * cow.character.fraction(Trait.HUMAN_ATTACHMENT) - 2 - 3 * hunger;
            case EXPLORE -> 3 * curious - 5 * fear - 0.5;
            case GO_HOME -> 2 * input[36] + (cow.hatesRain() ? 2 * input[54] : 0) + tired + 0.5 * input[47] - 2;
        };
    }

    // Мозок із часток (будується вперше, коли треба: гени вже завантажені)
    public LobeNet net() {
        if (lobes == null) {
            lobes = new LobeNet(netSeed, cow.genes.value(Gene.VISION_ACUITY), cow.genes.value(Gene.SMELL_ACUITY),
                    cow.genes.value(Gene.HEARING_ACUITY), GROUPS, ACTIONS.length);
            if (pendingNet != null) lobes.load(pendingNet);   // інший устрій (старе збереження) — лишаються нові ваги
            pendingNet = null;
        }
        return lobes;
    }

    private void computeOutputs(double[] x) {
        netOut = net().forward(x);
    }

    private double outputOf(int action) {
        return netOut[action];
    }

    // ---------- навчання ----------

    // Наскільки корові зараз добре (приблизно від −150 до +100)
    public double wellbeing() {
        CowChemistry ch = cow.chem;
        return ch.feelComfort() - W_THIRST * ch.thirstFelt() - W_HUNGER * ch.hungerFelt() - W_TIRED * ch.fatigueFelt() - W_FEAR * ch.fearFelt()
                - W_PAIN * ch.feelPain() - W_UNWELL * ch.feelUnwell() - W_LONELY * ch.loneliness();
    }

    private double learnRate() {
        double k = LEARN_SLOW + (LEARN_FAST - LEARN_SLOW) * cow.character.fraction(Trait.LEARNING);
        return LEARN_RATE * k * (cow.isBaby() ? CALF_LEARN : 1.0);
    }

    // Зміна ваг: g[k] — у який бік штовхнути вихід дії k (ваги дій і нейронів рішення)
    private void train(double[] x, double[] g) {
        net().train(x, g);
    }

    private static float clampW(double v) {
        return (float) Math.max(-WEIGHT_LIMIT, Math.min(WEIGHT_LIMIT, v));
    }

    private void startEpisode() {
        epActive = true;
        epAction = current;
        System.arraycopy(input, 0, epInput, 0, INPUTS);
        System.arraycopy(probs, 0, epProbs, 0, probs.length);
        epStartWellbeing = wellbeing();
        epStartTick = cow.tickCount;
    }

    // Спроба закінчилась: стало краще — частіше так робити в схожій ситуації, гірше — рідше
    private void endEpisode() {
        if (!epActive) return;
        epActive = false;
        if (epProbs[epAction.ordinal()] <= 0) return;
        double reward = (wellbeing() - epStartWellbeing) / 100.0;
        double advantage = reward - avgReward;
        avgReward += REWARD_AVG_RATE * (reward - avgReward);
        lastReward = reward;
        episodes++;
        double lr = learnRate();
        trainEpisode(epInput, epProbs, epAction.ordinal(), lr * advantage);
        // 4. відкладені наслідки: частина нагороди — попереднім діям («пішла від стада → за хвилину напали»)
        double share = TRACE_DECAY;
        for (Past p : past) {
            if (cow.tickCount - p.tick > TRACE_WINDOW_TICKS) break;
            trainEpisode(p.x, p.p, p.action, lr * advantage * share);
            share *= TRACE_DECAY;
        }
        past.addFirst(new Past(epInput.clone(), epProbs.clone(), epAction.ordinal(), cow.tickCount));
        while (past.size() > TRACE_LENGTH) past.removeLast();
        // 5. пам'ять місць: тут стало помітно краще чи гірше
        if (reward > PLACE_GOOD_REWARD) cow.memory.addPlace(cow.blockPosition(), CowMemory.PLACE_GOOD);
        else if (reward < PLACE_BAD_REWARD) cow.memory.addPlace(cow.blockPosition(), PLACE_BAD_EPISODE);
        // 6. забування: непідтверджене поступово слабшає
        net().decay(WEIGHT_DECAY);
    }

    // ---------- етап 7: біль і приємне ----------
    public static final double ONE_SHOT_PAIN = 4;     // урон від 4 (2 серця) — вчить з одного разу ...
    public static final double ONE_SHOT_RATE = 10;    // ... у 10 разів сильніше за звичайну спробу
    public static final int CONSEQUENCE_TICKS = 200;  // біль чи приємне пов'язуються з дією за останні 10 с
    public int oneShotLessons = 0;

    // Біль: дія, яку робила (чи щойно закінчила, до 10 с тому), — рідше; сильний біль — одразу й надовго
    public void onPain(float damage) {
        if (!enabled) return;
        double r = -Math.min(1.0, damage / 10.0);
        boolean strong = damage >= ONE_SHOT_PAIN;
        if (consequence(r * (strong ? ONE_SHOT_RATE : 1.0)) && strong) {
            oneShotLessons++;
            cow.tell(cow.family.name + " запам'ятала з одного разу: після «" + (epActive ? epAction.title : "попередньої дії") + "» дуже боляче");
        }
    }

    // Приємне (частування): дія, яку робила, — частіше
    public void onPleasure(double amount) {
        if (enabled) consequence(Math.min(1.0, amount) * 0.5);
    }

    private boolean consequence(double reward) {
        double lr = learnRate();
        if (epActive && epProbs[epAction.ordinal()] > 0) {
            trainEpisode(epInput, epProbs, epAction.ordinal(), lr * reward);
            return true;
        }
        Past p = past.peekFirst();
        if (p != null && cow.tickCount - p.tick <= CONSEQUENCE_TICKS) {
            trainEpisode(p.x, p.p, p.action, lr * reward);
            return true;
        }
        return false;
    }

    private void trainEpisode(double[] x, double[] p, int action, double strength) {
        if (strength == 0) return;
        double[] g = new double[ACTIONS.length];
        for (int k = 0; k < g.length; k++) {
            double target = k == action ? 1.0 : 0.0;
            g[k] = strength * (target - p[k]);
        }
        train(x, g);
    }

    // Теля запам'ятовує, що робить мати
    private void imitate(Action target, double rate) {
        double[] g = new double[ACTIONS.length];
        double lr = rate * (LEARN_SLOW + (LEARN_FAST - LEARN_SLOW) * cow.character.fraction(Trait.LEARNING));
        for (int k = 0; k < g.length; k++) {
            if (!possible[k]) continue;
            double t = k == target.ordinal() ? 1.0 : 0.0;
            g[k] = lr * (t - probs[k]);
        }
        train(input, g);
    }

    private void decide() {
        // дія не виходить (ціль не запускається): відкласти її
        stuck = false;
        if (cow.isDoing(current)) {
            lastDoingTick = cow.tickCount;
        } else if (current != Action.WANDER && heldTicks > STUCK_TICKS
                && cow.tickCount - lastDoingTick > STUCK_TICKS) {
            blockedUntil[current.ordinal()] = cow.tickCount + BLOCK_TICKS;
            stuck = true;
        }
        fillInputs();
        fillPossible();
        computeOutputs(input);
        // теля дивиться на матір (корову) поруч і частіше робить те саме
        imitated = null;
        imitatingMother = false;
        if (cow.isBaby()) {
            HungryCow mother = cow.family.findMother();
            if (mother != null && cow.distanceToSqr(mother) < IMITATE_RANGE * IMITATE_RANGE
                    && possible[mother.brain.current().ordinal()]) {
                imitated = mother.brain.current();
                imitatingMother = true;
            }
        }
        // 11. стадо робить те саме, що ватажок (сильніше, ніж просто сусідка)
        imitatingLeader = false;
        HungryCow leader = cow.herd.leader();
        if (imitated == null && !cow.isBaby() && leader != null && leader != cow && leader.isAlive()
                && cow.distanceToSqr(leader) < LEADER_IMITATE_RANGE * LEADER_IMITATE_RANGE) {
            Action a = leader.brain.current();
            // «стерегтися» не переймається: корова стережеться, лише коли сама відчуває страх
            if (possible[a.ordinal()] && a != Action.MATE && a != Action.FAMILY && a != Action.FRIEND && a != Action.WARY) {
                imitated = a;
                imitatingLeader = true;
            }
        }
        // 3. доросла дивиться на сусідку по стаду (слабше, ніж теля на матір)
        if (imitated == null && nearestCowEntity != null && nearestCowEntity.isAlive()
                && cow.distanceToSqr(nearestCowEntity) < HERD_IMITATE_RANGE * HERD_IMITATE_RANGE) {
            Action a = nearestCowEntity.brain.current();
            if (possible[a.ordinal()] && a != Action.MATE && a != Action.FAMILY && a != Action.WARY) imitated = a;
        }
        double max = Double.NEGATIVE_INFINITY;
        double[] score = new double[ACTIONS.length];
        for (Action a : ACTIONS) {
            int i = a.ordinal();
            if (!possible[i]) {
                score[i] = Double.NEGATIVE_INFINITY;
                continue;
            }
            double geneBias = GENE_BIAS * (cow.genes.value(a.gene) - 50) / 50.0;
            lastNet[i] = outputOf(i);
            double copy = a == imitated
                    ? (imitatingMother ? IMITATE_BONUS : imitatingLeader ? LEADER_IMITATE_BONUS : HERD_IMITATE_BONUS) : 0;
            score[i] = (instinct(a) + geneBias + lastNet[i] + copy) / TEMPERATURE;
            max = Math.max(max, score[i]);
        }
        double sum = 0;
        for (int i = 0; i < score.length; i++) {
            probs[i] = possible[i] ? Math.exp(score[i] - max) : 0;
            sum += probs[i];
        }
        for (int i = 0; i < probs.length; i++) probs[i] = sum > 0 ? probs[i] / sum : 0;
        if (imitated != null) imitate(imitated,
                imitatingMother ? IMITATE_RATE : imitatingLeader ? LEADER_IMITATE_RATE : HERD_IMITATE_RATE);
        // довга дія: оцінити спробу й почати нову
        if (epActive && cow.tickCount - epStartTick > EPISODE_MAX_TICKS) {
            endEpisode();
            startEpisode();
        }
        if (!epActive) startEpisode();

        // вибір з шансами
        double roll = cow.getRandom().nextDouble();
        Action pick = Action.WANDER;
        for (Action a : ACTIONS) {
            roll -= probs[a.ordinal()];
            if (roll <= 0) {
                pick = a;
                break;
            }
        }
        // Fij «жвавість»: кубик лише ПРОПОНУЄ (дає трохи очок), а перемикає прихильність і накопичувачі (life.Commitment):
        // поточну справу корова не кидає, поки інша не стане стабільно бажанішою. Страх дійшов до порогу — рефлекс, одразу
        // (рефлекс — без умови «найбільший шанс»: з нею корова після удару, страх 100, не тікала — тест fearFromHit)
        boolean scaredNow = possible[Action.WARY.ordinal()] && cow.chem.fearFelt() >= cow.scaredAt();
        int next = commit.decide(probs, possible, pick.ordinal(), scaredNow ? Action.WARY.ordinal() : -1);
        Action chosen = ACTIONS[next];
        if (chosen != current) {
            endEpisode();   // попередня дія закінчилась: чи стало краще?
            current = chosen;
            heldTicks = 0;
            lastDoingTick = cow.tickCount;
            startEpisode();
        }
    }

    /** Мозок вагається між двома близькими справами (для шару простою й ходи) */
    public boolean hesitating() {
        return enabled && commit.hesitating();
    }

    /** Прихильність до поточної справи 0…1,5 (для книги й налагодження) */
    public double commitment() {
        return commit.commitment();
    }

    // ---------- для палиці налагодження й книги ----------

    public String debugLine() {
        if (!enabled) return cow.family.name + ": мозок вимкнено (старі правила)";
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < probs.length; i++) order.add(i);
        order.sort((x, y) -> Double.compare(probs[y], probs[x]));
        StringBuilder sb = new StringBuilder(cow.family.name + ": " + current.title.toUpperCase()
                + (cow.isDoing(current) ? "" : " (ще не почала)") + " | страх " + cow.chem.fearFelt() + "/" + cow.scaredAt()
                + " | " + cow.home.debugText() + " |");
        for (int k = 0; k < 6; k++) {
            int i = order.get(k);
            if (probs[i] <= 0) break;
            sb.append(" ").append(ACTIONS[i].title).append(" ").append(Math.round(probs[i] * 100)).append("%");
        }
        return sb.toString();
    }

    public List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("#Мозок");
        if (!enabled) {
            out.add("Вимкнено: корова діє за старими правилами (/hungrycows brain on)");
            return out;
        }
        out.add("Зараз: " + current.title + " (" + heldTicks / 20 + " с), прихильність " + Math.round(commit.commitment() * 100) + "%"
                + (commit.hesitating() && commit.rival() >= 0 ? ", вагається: " + ACTIONS[commit.rival()].title : ""));
        LobeNet n = net();
        out.add("Мозок із часток: " + LobeNet.TOTAL + " нейронів, " + n.connections() + " зв'язків");
        StringBuilder lb = new StringBuilder();
        for (LobeNet.Lobe l : LobeNet.Lobe.values()) {
            lb.append(l.title).append(' ').append(n.size(l)).append(" (").append(Math.round(n.activity(l) * 100)).append("%), ");
        }
        out.add("Частки (збудження): " + lb.substring(0, lb.length() - 2));
        out.add("Шанси дій:");
        for (Action a : ACTIONS) {
            int i = a.ordinal();
            out.add("   " + a.title + ": " + (possible[i] ? Math.round(probs[i] * 100) + "%" : "неможливо"));
        }
        out.add("Схильності з генів: див. «Гени → Мозок»");
        out.add("#Навчання");
        out.add("Спроб: " + episodes + ", швидкість ×" + String.format("%.1f", learnRate() / LEARN_RATE)
                + (cow.isBaby() ? " (теля)" : ""));
        out.add("Остання нагорода: " + String.format("%+.2f", lastReward) + ", звичайна: " + String.format("%+.2f", avgReward));
        out.add("Самопочуття зараз: " + Math.round(wellbeing()));
        if (imitated != null) out.add((imitatingMother ? "Переймає від матері: "
                : imitatingLeader ? "Робить те саме, що ватажок: " : "Дивиться на сусідку: ") + imitated.title);
        out.add("Що підказує досвід зараз:");
        for (Action a : ACTIONS) {
            if (possible[a.ordinal()]) out.add("   " + a.title + ": " + String.format("%+.2f", lastNet[a.ordinal()]));
        }
        return out;
    }

    // ---------- збереження ----------

    public void save(CompoundTag tag) {
        CompoundTag c = new CompoundTag();
        c.putLong("NetSeed", netSeed);
        c.put("Net", net().save());
        c.putInt("Inputs", INPUTS);
        c.putDouble("AvgReward", avgReward);
        c.putInt("Episodes", episodes);
        c.putInt("OneShot", oneShotLessons);
        tag.put(SAVE_KEY, c);
    }

    // Під назвою «Brain» гра зберігає пам'ять звичайних мобів і, завантажуючи, сварилась у журналі на наш мозок
    // («No key memories», перевірка 15.12). Тепер свій ключ; старі збереження читаються з «Brain», якщо там наш мозок.
    private static final String SAVE_KEY = "HcBrain", OLD_KEY = "Brain";

    // Старе збереження (мозок 29→12→10, без «Net») — мозок створюється новий: інстинкти ті самі, досвід з нуля
    public void load(CompoundTag tag) {
        CompoundTag c;
        if (tag.contains(SAVE_KEY)) c = tag.getCompound(SAVE_KEY);
        else if (tag.getCompound(OLD_KEY).contains("Net")) c = tag.getCompound(OLD_KEY);
        else return;
        avgReward = c.getDouble("AvgReward");
        episodes = c.getInt("Episodes");
        oneShotLessons = c.getInt("OneShot");
        if (c.contains("Net") && c.getInt("Inputs") == INPUTS) {
            netSeed = c.getLong("NetSeed");
            pendingNet = c.getCompound("Net");
            lobes = null;
        }
    }

    private static int[] toBits(float[] f) {
        int[] r = new int[f.length];
        for (int i = 0; i < f.length; i++) r[i] = Float.floatToIntBits(f[i]);
        return r;
    }

    private static float[] fromBits(int[] b) {
        float[] r = new float[b.length];
        for (int i = 0; i < b.length; i++) r[i] = Float.intBitsToFloat(b[i]);
        return r;
    }
}
