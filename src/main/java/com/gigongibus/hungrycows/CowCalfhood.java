package com.gigongibus.hungrycows;

/**
 * ДИТИНСТВО ТЕЛЯТИ (Fij, 01.12: «телята надто прив'язані; не таке детальне»; план за природною поведінкою, крок 1).
 * Дитинство — 100 діб гри (≈ 8–12 місяців у природі), поділене на етапи. Від етапу залежить: як далеко теля відходить від матері,
 * чи їсть траву й скільки з неї бере, чи дає мати смоктати (відлучення), а також ріст тіла (0,4 → 1,0 дорослої).
 * Нові етапи 1–2 (новонароджене, ховається) поки поводяться як раніше — їх робить крок 2.
 */
public final class CowCalfhood {
    private CowCalfhood() {}

    public enum Stage {
        NEWBORN("новонароджене"), HIDING("ховається"), EXPLORER("дослідник"), CRECHE("дитсадок"), JUVENILE("підліток"), WEANING("відлучення"), ADULT("доросла");
        public final String title;
        Stage(String t) { title = t; }
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (доби гри від народження; ПРОПОЗИЦІЯ, Fij погодив 01.12) =================
    public static final double NEWBORN_DAYS = 0.5;     // перші ~10 хв
    public static final double HIDING_DAYS = 3;        // до 3-ї доби ховається
    public static final double EXPLORER_DAYS = 10;     // дослідник до 10-ї
    public static final double CRECHE_DAYS = 35;       // дитсадок до 35-ї
    public static final double JUVENILE_DAYS = 70;     // підліток до 70-ї, далі відлучення до 100-ї (виростає)

    // як далеко від матері може бути (далі — повертається); новонароджене й те, що ховається, — як було
    public static final double FAR_NEWBORN = 5, FAR_EXPLORER = 12, FAR_CRECHE = 25, FAR_JUVENILE = 40;
    // скільки голоду знімає трава/сіно в теляти (частка від дорослої)
    public static final double GRASS_EXPLORER = 0.1, GRASS_CRECHE = 0.3, GRASS_JUVENILE = 0.7, GRASS_WEANING = 1.0;
    // мати не дає смоктати: від початку підліткового віку 15% до 95% наприкінці дитинства (× материнський інстинкт)
    public static final double REFUSE_START = 0.15, REFUSE_END = 0.95;
    public static final int REFUSE_COOLDOWN = 600;     // відігнала — теля 30 с не пробує
    // ріст тіла: новонароджене 0,4 дорослої, виросло — 1,0; голова в малого більша (до +35%)
    public static final float BORN_SCALE = 0.4F;
    public static final float HEAD_BIG = 0.35F;
    // модель теляти Fij (02.12): холка 24 пікс., у корови 31 × 0,85 ≈ 26,4 → ×1,1 — наприкінці дитинства заввишки як доросла
    public static final float MODEL_SCALE = 1.1F;

    // ================= КРОК 2: НОВОНАРОДЖЕНЕ І ХОВАННЯ (Fij, 01.12; ПРОПОЗИЦІЯ) =================
    public static final int NEWBORN_TRIES_MIN = 0, NEWBORN_TRIES_MAX = 1;   // скільки разів падає, поки встане (Fij 09.12: «надто часто» — було 1–2, ще раніше 2–5; з вадою +2)
    public static final int NEWBORN_FIRST_LIE_MIN = 600, NEWBORN_FIRST_LIE_MAX = 1200;  // Fij (03.12): щойно народилось — лежить 60 с (слабке),
                                                                                       // сильне (ген здоров'я 100) — 30 с
    public static final int NEWBORN_FIRST_LIE_JITTER = 100;                 // + до 5 с випадково
    public static final double NEWBORN_WEAK_LIE = 1.5;                      // з вадою від спорідненості лежить у 1,5 раза довше
    public static final int NEWBORN_LIE_MIN = 60, NEWBORN_LIE_MAX = 160;    // між спробами 3–8 с
    public static final double FAIL_AT_MIN = 0.45, FAIL_AT_MAX = 0.8;       // падає посеред вставання (передом / задом)
    // Fij (02.12, «нові анімації падіння»): новонароджене встає й падає АНІМАЦІЯМИ Fij (а не тілом). Тривалості — як у
    // `tools/make_calf_model.py` (FALL_CUTS), у тіках (ПРОПОЗИЦІЯ):
    public static final int NB_RISE_TICKS = 58;                              // встає 2,9 с (сповільнено: новонародженому важко)
    public static final int NB_WOBBLE_MIN = 20, NB_WOBBLE_MAX = 60;          // постоїть 1–3 с — і падає (Fij 09.12: одразу стоїть, без «збирання»)
    public static final int NB_FALL_SPLAY_TICKS = 24;                        // падає на живіт, ноги роз'їжджаються (1,2 с)
    public static final int NB_FALL_SIDE_TICKS = 35;                         // падає на бік (1,75 с)
    // Fij (02.12: «наприкінці падіння телята трохи рухають мордою — здивовані від несподіванки», частинки «!» і «?»):
    public static final int NB_QUESTION_MIN = 20, NB_QUESTION_MAX = 35;      // впало — одразу «!», а через 1–1,75 с «?»
    public static final double NB_MARKS_CHANCE = 0.5;                       // Fij (03.12): «!» і «?» лише в половині падінь
    public static final int NB_LOOK_MIN = 6, NB_LOOK_MAX = 14;              // розплющило очі — зіниці перебігають туди-сюди раз на 0,3–0,7 с
    public static final int NB_LOOK_FOR_MIN = 60, NB_LOOK_FOR_MAX = 100;    // Fij (03.12): роззирається 3–5 с після того, як розплющило очі
    // Fij (04.12): «при народженні теля з'являється ЗА матір'ю, вона повертається до нього»
    // ===== Крок 3 (Fij, 08.12): дитсадок, нянька, ігри телят. Числа — ПРОПОЗИЦІЯ =====
    // як часто грається (у середньому раз на стільки секунд, коли сите й спокійне; уночі й під дощем — ні)
    public static final double PLAY_EVERY_EXPLORER = 150, PLAY_EVERY_CRECHE = 75, PLAY_EVERY_JUVENILE = 240, PLAY_EVERY_WEANING = 900;
    public static final int PLAY_HUNGER_MAX = 30, PLAY_FEAR_MAX = 10;        // голодне чи налякане не грається
    public static final double PLAY_MATE_RANGE = 10;                        // товариш для гри — у 10 бл.
    public static final double PLAY_PLAYER_RANGE = 8;                       // гравець — у 8 бл.
    public static final double PLAY_PLAYER_CURIOSITY = 0.4;                 // до гравця підходить лише допитливе (риса ≥ 40%)
    // вибір гри, коли є товариш (сума 1): наздоганялки / бодання / козлики / до гравця
    public static final double PLAY_CHASE = 0.4, PLAY_BUTT = 0.3, PLAY_FROLIC = 0.2;   // решта — до гравця (якщо є такий)
    public static final int CHASE_MIN = 160, CHASE_MAX = 280;               // наздоганялки 8–14 с
    public static final double CHASE_TAG = 1.3;                             // догнало ближче 1,3 бл. — міняються ролями
    public static final double CHASE_SPEED = 1.4, RUN_SPEED = 1.35;
    public static final int BUTT_MIN = 80, BUTT_MAX = 160;                  // бодаються 4–8 с
    public static final double BUTT_DIST = 1.0;                             // лоб у лоб (× розмір теляти)
    public static final int BUTT_EVERY_MIN = 20, BUTT_EVERY_MAX = 32;       // штовхаються раз на 1–1,6 с
    public static final double BUTT_PUSH = 0.14;                            // поштовх (без шкоди)
    public static final int FROLIC_HOPS_MIN = 3, FROLIC_HOPS_MAX = 5;       // козлики: 3–5 стрибків
    public static final int FROLIC_HOP_EVERY_MIN = 12, FROLIC_HOP_EVERY_MAX = 20;
    public static final double FROLIC_JUMP = 0.42, FROLIC_FORWARD = 0.25;
    public static final int PLAYER_ROUNDS_MIN = 2, PLAYER_ROUNDS_MAX = 3;   // підійшло-відскочило 2–3 рази
    public static final double PLAYER_NEAR = 1.4;                           // підходить до 1,4 бл.
    public static final int PLAYER_SNIFF = 25;                              // нюхає ~1,25 с, тоді відскакує
    // дитсадок: телята-«садочки» тримаються купки; одна корова-нянька
    public static final double CRECHE_GATHER = 24;                          // бачить інших телят дитсадка в 24 бл.
    public static final double CRECHE_CLOSE = 5;                            // далі 5 бл. від середини купки — іде до неї
    public static final double NANNY_SEARCH = 30;                           // нянька — доросла самка в 30 бл. від купки
    public static final double NANNY_LEASH = 8, NANNY_BACK = 4;             // відійшла далі 8 — повертається до 4
    public static final int NANNY_FEAR_MAX = 20, NANNY_HUNGER_MAX = 50;     // налякана чи голодна нянькою не буде (піде їсти — нянькує інша)
    public static final double NANNY_OWN_CALF = 0.3;                        // мати теляти з купки — охочіше (+0,3 до материнського інстинкту)
    public static final double FAR_CRECHE_NANNY = 45;                       // є нянька — мати може пастися до 45 бл. (без няньки 25)
    public static final int CRECHE_CHECK = 100;                             // купку й няньку перераховує раз на 5 с
    public static final double BIRTH_BEHIND = 1.2;                          // теля з'являється за 1,2 бл. позаду середини матері (× ген розміру)
    public static final int NB_MARKS_FALL = 8, NB_MARKS_LATER = 5;          // Fij (03.12): дрібні «!» і «?» упереміш — скільки за раз
    public static final double NB_MARK_SPREAD = 0.22;                       // як широко розсипані над головою (бл.)
    public static final int NB_DAZE_MIN = 60, NB_DAZE_MAX = 100;            // впало — 3–5 с трясе головою, очі крутяться (Fij)
    public static final int NB_EYES_MIN = 100, NB_EYES_MAX = 200;           // щойно народилось — очі закриті 5–10 с (Fij)
    public static final double STUMBLE_DAYS = 1.5;                          // ідучи, спотикається перші 1,5 доби (дедалі рідше; Fij 09.12: було 3)
    // Fij (03.12: «коли ходить, не падає»): рахуємо ПРОЙДЕНІ блоки — щойно стало, падає через кожні 3–8 бл. ходьби,
    // до 3 діб відстань між падіннями росте (×1 … ×5), далі не спотикається
    public static final double STUMBLE_DIST_MIN = 10, STUMBLE_DIST_MAX = 25;   // Fij 09.12: «надто часто падають» (було 3–8 бл.)
    public static final double STUMBLE_DIST_GROW = 4;                       // наприкінці — ще ×(1 + 4) = 15–40 бл.
    public static final int NB_BIRTH_QUESTION = 60;                          // щойно народилось — «?» через 3 с
    public static final double NB_SIDE_CHANCE = 0.5;                         // падає на бік — половина разів, інакше ноги роз'їжджаються
    public static final int NEWBORN_HUNGER = 25;                            // народилось трохи голодним — шукає вим'я (Fij 02.12: з 50 за
                                                                            // хвилину лежання доходило до 60 і теля отримувало урон від голоду)
    public static final int WET_MAX = 100;                                  // мокре: 100 → 0
    public static final double WET_DRY_PER_SEC = 0.4, WET_LICK_PER_SEC = 3; // саме сохне ~4 хв; мати вилизує — швидко
    public static final int UDDER_SEARCH_MIN = 60, UDDER_SEARCH_MAX = 140;  // уперше шукає вим'я 3–7 с (тицяється в живіт)
    public static final double HIDE_SEARCH = 8;                             // де сховатись — у 8 бл.
    public static final double MOTHER_STAY = 20;                            // мати, поки теля ховається, пасеться не далі 20 бл.
    public static final int VISITS_MIN = 1, VISITS_MAX = 6;                 // мати приходить 1–6 разів на добу (за материнським інстинктом)
    public static final int GLANCE_MIN = 1200, GLANCE_MAX = 3600;           // озирається на схованку раз на 1–3 хв (Fij 03.12: було 20–60 с) …
    public static final int GLANCE_TICKS = 40;                              // … на 2 с
    public static final int HIDING_HUNGRY_CALL = 50;                        // заховане кличе матір, лише коли голодне (50+)

    /** Скільки разів на добу мати приходить до захованого теляти: 1…6 за материнським інстинктом */
    public static int visitsPerDay(HungryCow mother) {
        double f = mother.character.fraction(CowCharacter.Trait.MATERNAL);
        return (int) Math.round(VISITS_MIN + (VISITS_MAX - VISITS_MIN) * f);
    }

    /** Своє теля потрібного етапу поруч (найближче) або null */
    public static final int NO_CALF_RECHECK = 20;   // у корови немає свого теляти поруч — наступна перевірка через 1 с (гальмування, 10.12)
    public static final double NO_CALF_RANGE = 64;
    public static int calfEpoch = 0;   // народилось теля чи хтось прийняв теля — +1: усі матері перевіряють одразу, не чекаючи секунди

    public static HungryCow ownCalf(HungryCow mother, double radius, Stage... stages) {
        if (mother.isBaby()) return null;
        // швидко: своїх телят на 64 бл. немає — до наступної секунди й не шукає (цілі питають це щодва тіки)
        if (mother.tickCount >= mother.noCalfUntil || mother.calfEpochSeen != calfEpoch) {
            mother.noCalfUntil = mother.tickCount + NO_CALF_RECHECK;
            mother.calfEpochSeen = calfEpoch;
            mother.calfNear = !mother.level().getEntitiesOfClass(HungryCow.class, mother.getBoundingBox().inflate(NO_CALF_RANGE),
                    c -> c.isAlive() && c.isBaby() && mother.isMotherOf(c)).isEmpty();
        }
        if (!mother.calfNear) return null;
        HungryCow best = null;
        for (HungryCow c : mother.level().getEntitiesOfClass(HungryCow.class, mother.getBoundingBox().inflate(radius),
                c -> c.isAlive() && c.isBaby() && mother.isMotherOf(c) && !mother.bond.rejects(c))) {   // відкинуте — не «своє»
            Stage st = stage(c);
            boolean ok = stages.length == 0;
            for (Stage s : stages) ok |= s == st;
            if (ok && (best == null || c.distanceToSqr(mother) < best.distanceToSqr(mother))) best = c;
        }
        return best;
    }

    /** Скільки діб теляті (доросла — понад 100) */
    public static double days(HungryCow cow) {
        if (!cow.isBaby()) return HungryCow.CALF_GROW_DAYS + 1;
        return (HungryCow.CALF_GROW_TICKS + cow.getAge()) / 24000.0;
    }

    public static Stage stage(HungryCow cow) {
        if (!cow.isBaby()) return Stage.ADULT;
        double d = days(cow);
        if (d < NEWBORN_DAYS) return Stage.NEWBORN;
        if (d < HIDING_DAYS) return Stage.HIDING;
        if (d < EXPLORER_DAYS) return Stage.EXPLORER;
        if (d < CRECHE_DAYS) return Stage.CRECHE;
        if (d < JUVENILE_DAYS) return Stage.JUVENILE;
        return Stage.WEANING;
    }

    /** 0…1 — скільки виросло (сервер) */
    public static float progress(HungryCow cow) {
        if (!cow.isBaby()) return 1;
        return (float) Math.max(0, Math.min(1, days(cow) / HungryCow.CALF_GROW_DAYS));
    }

    /** Розмір тіла за віком (для теляти; доросла — 1) з частки росту */
    public static float scale(float progress) {
        return BORN_SCALE + (1 - BORN_SCALE) * progress;
    }

    /** Як далеко теля може бути від матері; < 0 — уже не тримається матері */
    public static double maxDistance(HungryCow cow) {
        return switch (stage(cow)) {
            case NEWBORN, HIDING -> FAR_NEWBORN;
            case EXPLORER -> FAR_EXPLORER;
            case CRECHE -> cow.nannyNear ? FAR_CRECHE_NANNY : FAR_CRECHE;
            case JUVENILE -> FAR_JUVENILE;
            default -> -1;
        };
    }

    /** Частка насичення від трави й сіна (0 — не їсть трави взагалі) */
    public static double grassShare(HungryCow cow) {
        return switch (stage(cow)) {
            case NEWBORN, HIDING -> 0;
            case EXPLORER -> GRASS_EXPLORER;
            case CRECHE -> GRASS_CRECHE;
            case JUVENILE -> GRASS_JUVENILE;
            default -> GRASS_WEANING;
        };
    }

    /** Шанс, що мати не дасть смоктати (підліток і далі): росте з віком, менше в корови з сильним материнським інстинктом */
    public static double refuseChance(HungryCow calf, HungryCow mother) {
        double d = days(calf);
        if (d < CRECHE_DAYS) return 0;
        double t = Math.min(1, (d - CRECHE_DAYS) / (HungryCow.CALF_GROW_DAYS - CRECHE_DAYS));
        double base = REFUSE_START + (REFUSE_END - REFUSE_START) * t;
        double instinct = mother.character.fraction(CowCharacter.Trait.MATERNAL);   // 0…1
        return Math.max(0, Math.min(0.98, base * (1.3 - 0.6 * instinct)));
    }

    /** Fij (04.12): де з'являється новонароджене — позаду матері (за `BIRTH_BEHIND` × ген розміру); там блок — біля самої матері */
    public static net.minecraft.world.phys.Vec3 birthSpot(HungryCow mother, HungryCow calf) {
        double r = Math.toRadians(mother.yBodyRot), d = BIRTH_BEHIND * mother.sizeScale();
        net.minecraft.world.phys.Vec3 p = new net.minecraft.world.phys.Vec3(mother.getX() + Math.sin(r) * d, mother.getY(), mother.getZ() - Math.cos(r) * d);
        net.minecraft.world.phys.AABB box = calf.getDimensions(calf.getPose()).makeBoundingBox(p);
        if (!mother.level().noCollision(calf, box)) return mother.position();
        // під ногами має бути опора (не з'являтись над прірвою)
        if (mother.level().noCollision(calf, box.move(0, -0.6, 0))) return mother.position();
        return p;
    }

    /** Як часто грається (у середньому раз на стільки секунд) за етапом; ≤ 0 — не грається */
    public static double playEvery(HungryCow calf) {
        return switch (stage(calf)) {
            case EXPLORER -> PLAY_EVERY_EXPLORER;
            case CRECHE -> PLAY_EVERY_CRECHE;
            case JUVENILE -> PLAY_EVERY_JUVENILE;
            case WEANING -> PLAY_EVERY_WEANING;
            default -> -1;
        };
    }

    /** Телята дитсадка біля точки (до `CRECHE_GATHER`) */
    public static java.util.List<HungryCow> crecheCalves(HungryCow near) {
        return near.level().getEntitiesOfClass(HungryCow.class, near.getBoundingBox().inflate(CRECHE_GATHER),
                c -> c.isAlive() && stage(c) == Stage.CRECHE);
    }

    /** Середина купки (≥ 2 телят дитсадка) або null */
    public static net.minecraft.world.phys.Vec3 crecheCenter(java.util.List<HungryCow> calves) {
        if (calves.size() < 2) return null;
        double x = 0, y = 0, z = 0;
        for (HungryCow c : calves) { x += c.getX(); y += c.getY(); z += c.getZ(); }
        return new net.minecraft.world.phys.Vec3(x / calves.size(), y / calves.size(), z / calves.size());
    }

    /** Хто нянька біля купки: доросла спокійна сита самка з найбільшим материнським інстинктом (у всіх корів рахується однаково) */
    public static HungryCow nannyFor(net.minecraft.world.level.Level level, net.minecraft.world.phys.Vec3 center, java.util.List<HungryCow> calves) {
        HungryCow best = null;
        double bestScore = -1;
        for (HungryCow c : level.getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(center, center).inflate(NANNY_SEARCH),
                c -> c.isAlive() && !c.isBaby() && c.repro.isFemale() && !c.isBull() && c.fear < NANNY_FEAR_MAX
                        && c.hunger < NANNY_HUNGER_MAX && !c.sleeping)) {
            double score = c.character.fraction(CowCharacter.Trait.MATERNAL);
            for (HungryCow k : calves) if (c.isMotherOf(k)) { score += NANNY_OWN_CALF; break; }
            if (score > bestScore || score == bestScore && best != null && c.getId() < best.getId()) { best = c; bestScore = score; }
        }
        return best;
    }
}
