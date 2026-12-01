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
            case CRECHE -> FAR_CRECHE;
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
}
