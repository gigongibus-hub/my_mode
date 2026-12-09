package com.gigongibus.hungrycows;

import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;

/**
 * Які анімації бика (модель Fij з Blockbench, GeckoLib) коли грати (Fij, 14.11):
 * спокій 1 — час від часу, коли просто стоїть; спокій 2 — жує жуйку; спокій 3 — п'є воду (голова донизу);
 * підготовка до атаки — готується напасти (на гравця чи на іншого бика); атака — біжить нападати; ходьба й біг — коли йде/біжить.
 * Назви анімацій — як у файлах Fij (`assets/hungrycows/animations/bull.animation.json`).
 */
public final class BullAnimations {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float RUN_FROM = 0.55F;            // «швидкість ніг» (limbSwingAmount) від 0,55 — біг, менше — ходьба
    public static final float WALK_NORMAL = 0.4F;          // звичайна хода: анімація ходьби з рідною швидкістю
    public static final float RUN_NORMAL = 0.6F;           // звичайний біг ...
    public static final float RUN_FASTER = 2.0F;           // ... грається вдвічі швидше за файл (у файлі біг 2 с, як ходьба; Fij: «ковзають»)
    public static final float WALK_FASTER = 1.6F;          // хода — в 1,6 раза швидше за файл (Fij: «ковзають по льоду», було 1,0)
    public static final int CALF_SNAP_TICKS = 3;           // теля встало — 3 тіки без плавних переходів (одразу стоїть)
    public static final int TRANSITION_TICKS = 10;         // перехід між анімаціями 0,5 с (було 0,2 с — «топорно», Fij)
    // поріг з запасом, щоб на межі анімація не смикалась туди-сюди: почати йти з 0,08, зупинитись нижче 0,03;
    // почати бігти з 0,6, перестати нижче 0,45
    public static final float WALK_START = 0.08F, WALK_STOP = 0.03F, RUN_START = 0.6F, RUN_STOP = 0.45F;
    public static final float SPEED_SMOOTH = 0.08F;        // швидкість програвання міняється плавно (8% за кадр), а не стрибком
    public static final int IDLE_LENGTH_TICKS = 80;        // спокій 1 триває 4 с ...
    public static final int IDLE_PAUSE_MIN = 200, IDLE_PAUSE_MAX = 500;   // ... і повторюється раз на 10–25 с, поки стоїть

    // бик (файли Fij «bull») і корова (файли Fij «cow», 28.11: ті самі дії, назви з номерами + сон)
    private static final RawAnimation[] BULL = set("jty", "bigh", "pidhutovka_atak", "atac", "is_standing", "is_standing2", "is_standing3");
    private static final RawAnimation[] COW = set("jty_2", "bigh_2", "pidhutovka_atak_4", "atac_2", "is_standing_1", "is_standing_2", "is_standing_3");
    private static final int WALK = 0, RUN = 1, PREPARE = 2, ATTACK = 3, IDLE = 4, CHEW = 5, DRINK = 6;
    // корова спить — лягає (анімація Fij «сон»: лягає, голова вниз) і так лишається до пробудження
    private static final RawAnimation COW_SLEEP = RawAnimation.begin().thenPlayAndHold("slepp_2");

    // бик (Fij, 29.11, анімації «slepp» і «wstal»): лягає й лежить, поки спить; прокинувся — встає (4,5 с), потім як завжди
    private static final RawAnimation BULL_SLEEP = RawAnimation.begin().thenPlayAndHold("slepp");
    private static final RawAnimation BULL_WAKE = RawAnimation.begin().thenPlay("wstal");
    public static final int BULL_WAKE_TICKS = 90;          // «встає» триває 4,5 с

    static final boolean SLEEP_DEBUG = System.getenv("HC_SLEEP_DEBUG") != null;   // налагодження: усі корови лежать

    // НОВОНАРОДЖЕНЕ (Fij, 02.12): анімації падіння Fij, розрізані в `tools/make_calf_model.py` (FALL_CUTS)
    private static final RawAnimation CALF_FALL_SPLAY = RawAnimation.begin().thenPlayAndHold("calf_fall_splay");
    private static final RawAnimation CALF_FALL_SIDE = RawAnimation.begin().thenPlayAndHold("calf_fall_side");
    private static final RawAnimation CALF_LIE_SPLAY = RawAnimation.begin().thenLoop("calf_lie_splay");
    private static final RawAnimation CALF_LIE_SIDE = RawAnimation.begin().thenLoop("calf_lie_side");
    private static final RawAnimation CALF_LIE_SIDE_STILL = RawAnimation.begin().thenLoop("calf_lie_side_still");
    private static final RawAnimation CALF_LIE_SPLAY_STILL = RawAnimation.begin().thenLoop("calf_lie_splay_still");
    private static final RawAnimation CALF_RISE = RawAnimation.begin().thenPlayAndHold("calf_rise");

    private static RawAnimation[] set(String... names) {
        RawAnimation[] a = new RawAnimation[names.length];
        for (int i = 0; i < names.length; i++) a[i] = RawAnimation.begin().thenLoop(names[i]);
        return a;
    }

    private BullAnimations() {
    }

    private static PlayState play(AnimationState<HungryCow> state, HungryCow cow, RawAnimation anim, float speed) {
        cow.animSpeed += (speed - cow.animSpeed) * SPEED_SMOOTH;
        state.setControllerSpeed(cow.animSpeed);
        return state.setAndContinue(anim);
    }

    public static PlayState predicate(AnimationState<HungryCow> state) {
        HungryCow cow = state.getAnimatable();
        RawAnimation[] A = cow.bullModel() ? BULL : COW;
        if (cow.ragdollVisual()) { cow.animSpeed = 1.0F; return PlayState.STOP; }   // падає тілом — без анімацій
        if (cow.isBaby() && !cow.bullModel()) {      // новонароджене вчиться стояти
            // Fij (09.12): «теля хай встає різко, без анімацій — виглядає зламано»: лежало (сон, схованка, новонароджене) —
            // і щойно встало, поза одразу стояча: без плавного переходу з лежачої анімації
            int nb = cow.newbornVisual();
            boolean lyingNow = cow.sleepingVisual() || cow.hidingVisual() || SLEEP_DEBUG
                    || nb == HungryCow.NB_LIE || nb == HungryCow.NB_DAZE || nb == HungryCow.NB_FALL || nb == HungryCow.NB_RISE;
            var ctrl = state.getController();
            if (cow.calfWasLying && !lyingNow) {
                ctrl.transitionLength(0);
                ctrl.forceAnimationReset();
                cow.calfSnapUntil = cow.tickCount + CALF_SNAP_TICKS;
            } else if (cow.calfSnapUntil > 0 && cow.tickCount >= cow.calfSnapUntil) {
                cow.calfSnapUntil = 0;
                ctrl.transitionLength(TRANSITION_TICKS);
            }
            cow.calfWasLying = lyingNow;
            if (!lyingNow && cow.tickCount < cow.calfSnapUntil && nb == HungryCow.NB_NONE && !cow.animMoving) { cow.animSpeed = 1.0F; return PlayState.STOP; }
            boolean side = cow.newbornSideVisual();
            switch (cow.newbornVisual()) {
                // Fij (03.12): одразу після падіння 3–5 с трясе головою (анімація лежання Fij), потім лежить нерухомо
                case HungryCow.NB_DAZE -> { return play(state, cow, side ? CALF_LIE_SIDE : CALF_LIE_SPLAY, 1.0F); }
                // лежить нерухомо — перший кадр лежання Fij (заморожування анімації на швидкості 0 лишало щойно народжене стоячим)
                case HungryCow.NB_LIE -> { return play(state, cow, side ? CALF_LIE_SIDE_STILL : CALF_LIE_SPLAY_STILL, 1.0F); }
                case HungryCow.NB_RISE -> { return play(state, cow, CALF_RISE, 1.0F); }
                case HungryCow.NB_FALL -> { return play(state, cow, side ? CALF_FALL_SIDE : CALF_FALL_SPLAY, 1.0F); }
                case HungryCow.NB_WOBBLE -> { cow.animSpeed = 1.0F; return PlayState.STOP; }   // стоїть (хитається)
                default -> { }
            }
        }
        if (!cow.bullModel() && (cow.sleepingVisual() || cow.hidingVisual() || SLEEP_DEBUG)) return play(state, cow, COW_SLEEP, 1.0F);   // заховане теля лежить
        if (cow.bullModel()) {
            if (cow.sleepingVisual() || SLEEP_DEBUG) {
                cow.wasLying = true;
                return play(state, cow, BULL_SLEEP, 1.0F);
            }
            if (cow.wasLying) {                       // щойно прокинувся — встає
                cow.wasLying = false;
                cow.wakeAnimUntil = cow.tickCount + BULL_WAKE_TICKS;
            }
            if (cow.tickCount < cow.wakeAnimUntil && Math.abs(state.getLimbSwingAmount()) < WALK_START)
                return play(state, cow, BULL_WAKE, 1.0F);
            cow.wakeAnimUntil = 0;
        }
        float legs = Math.abs(state.getLimbSwingAmount());
        // іде / біжить — з запасом (гістерезис)
        cow.animMoving = cow.animMoving ? legs > WALK_STOP : legs > WALK_START;
        cow.animRunning = cow.animMoving && (cow.animRunning ? legs > RUN_STOP : legs > RUN_START);
        switch (cow.animNow()) {
            case PREPARE -> { return play(state, cow, A[PREPARE], 1.0F); }
            case ATTACK -> { return play(state, cow, A[ATTACK], Math.max(1.0F, legs / RUN_NORMAL * RUN_FASTER)); }
            case CHEW -> { return play(state, cow, A[CHEW], 1.0F); }
            case DRINK -> { return play(state, cow, A[DRINK], 1.0F); }
            default -> { }
        }
        if (cow.animMoving) {
            cow.idleAnimNext = 0;
            cow.idleAnimUntil = 0;
            if (cow.animRunning) return play(state, cow, A[RUN], Math.max(1.0F, legs / RUN_NORMAL * RUN_FASTER));
            return play(state, cow, A[WALK], Math.max(0.8F, Math.min(2.4F, legs / WALK_NORMAL * WALK_FASTER)));
        }
        // стоїть: час від часу «спокій 1»
        int t = cow.tickCount;
        if (cow.idleAnimNext == 0) cow.idleAnimNext = t + IDLE_PAUSE_MIN + cow.getRandom().nextInt(IDLE_PAUSE_MAX - IDLE_PAUSE_MIN + 1);
        if (t >= cow.idleAnimNext) {
            cow.idleAnimUntil = t + IDLE_LENGTH_TICKS;
            cow.idleAnimNext = cow.idleAnimUntil + IDLE_PAUSE_MIN + cow.getRandom().nextInt(IDLE_PAUSE_MAX - IDLE_PAUSE_MIN + 1);
        }
        if (t < cow.idleAnimUntil) return play(state, cow, A[IDLE], 1.0F);
        cow.animSpeed = 1.0F;
        return PlayState.STOP;
    }
}
