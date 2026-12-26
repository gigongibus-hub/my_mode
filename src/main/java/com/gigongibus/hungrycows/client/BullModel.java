package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.model.data.EntityModelData;

/** Моделі Fij (Blockbench → GeckoLib): бик і (з 28.11) корова — той самий скелет; файли в assets/hungrycows/geo, animations,
 *  textures/entity. Корова — `BullModel.cow()`: інші файли, копита, плюс обличчя (`CowFace`: очі, повіки, вуха, ніс) */
public class BullModel extends GeoModel<HungryCow> {
    private final ResourceLocation MODEL, TEXTURE, ANIMATIONS;
    public final boolean cowModel;
    public final boolean calfModel;
    /** модель падіння новонародженого (скелет Fij): кістки рухає ЛИШЕ його анімація — без IK, погляду, обличчя, скидання кутів */
    public boolean fallModel = false;   // теля Fij (02.12): своя модель на все дитинство, той самий скелет
    public final double front, hind, side, leg;
    // кістки моделі Fij: golowa = шия + голова разом (жодна анімація її не крутить), golowabez = лише голова (її крутять
    // анімації «спокій 1» і «підготовка»; шарнір — на стику з шиєю). Fij: шия НЕ гнеться ні від погляду, ні коли їсть чи п'є —
    // нахиляється лише голова
    private static final String NECK = "golowa";
    private static final String HEAD = "golowabez";
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float DRINK_PITCH = 50F;   // п'є — голова (не шия) донизу на 50° (в анімації пиття голова не рухається)
    public static final float HEAD_HALF_TIME = 0.2F; // голова повертається плавно: за 0,2 с проходить половину шляху до цілі —
                                                     // за часом, а не за кадрами (було 15% за кадр: при 144 FPS майже стрибком)
    public static final float LOOK_PITCH_MAX = 30F;
    public static final float KNEEL_KNEE = 1.6F;   // на колінах: нижня половина передньої ноги складена назад (~92°) …
    public static final float KNEEL_HIP = -0.12F;  // … верхня трохи вперед (знак як у ванільній моделі: мінус — низ уперед) // головою вгору/вниз не більше 30°
    // IK ніг (`CowIK`): де копита моделі Fij (блоки, до масштабу) і кістки ніг (шарнір — угорі ноги)
    public static final double FRONT = 16 / 16.0, HIND = 15 / 16.0, SIDE = 8 / 16.0, LEG = 16 / 16.0;
    // корова Fij (28.11): копита 16 пікс. уперед і 14 назад, 6,5 убік, нога 17 пікс.
    public static final float COW_HEAD_SCALE = 1.25F;   // Fij (28.11): голова корови замала — ×1,25 (від шиї; очі, вуха, роги разом)
    public static final double COW_FRONT = 16 / 16.0, COW_HIND = 14 / 16.0, COW_SIDE = 6.5 / 16.0, COW_LEG = 17 / 16.0;
    // теля Fij (02.12): копита 8,5 пікс. уперед і назад, 2,5 убік, нога 17 пікс. (15 + копито 2)
    public static final double CALF_FRONT = 8.5 / 16.0, CALF_HIND = 8.5 / 16.0, CALF_SIDE = 2.5 / 16.0, CALF_LEG = 17 / 16.0;

    public BullModel() {
        this("bull", "bull", false, false, FRONT, HIND, SIDE, LEG);
    }

    private BullModel(String geo, String texture, boolean cowModel, boolean calfModel, double front, double hind, double side, double leg) {
        this(geo, geo, texture, cowModel, calfModel, front, hind, side, leg);
    }

    private BullModel(String geo, String anims, String texture, boolean cowModel, boolean calfModel, double front, double hind, double side, double leg) {
        MODEL = new ResourceLocation(HungryCowsMod.MODID, "geo/" + geo + ".geo.json");
        TEXTURE = new ResourceLocation(HungryCowsMod.MODID, "textures/entity/" + texture + ".png");
        ANIMATIONS = new ResourceLocation(HungryCowsMod.MODID, "animations/" + anims + ".animation.json");
        this.cowModel = cowModel;
        this.calfModel = calfModel;
        this.front = front; this.hind = hind; this.side = side; this.leg = leg;
    }

    /** Корова Fij (порода «Древенська-степова», поки одна масть) */
    public static BullModel cow() {
        return new BullModel("cow", "cow_model", true, false, COW_FRONT, COW_HIND, COW_SIDE, COW_LEG);
    }

    /** Теля Fij (02.12): на все дитинство; обличчя, коліна, анімації — як у корови (скелет той самий) */
    public static BullModel calf() {
        return new BullModel("calf", "calf_model", true, true, CALF_FRONT, CALF_HIND, CALF_SIDE, CALF_LEG);
    }

    /** Теля, поки новонароджене падає й встає (Fij, 03.12: «візьми скелет»): ті самі деталі, але СКЕЛЕТ Fij, на якому він робив
     *  анімації падіння (шарніри, вуха на морді, шия з горлом окремо) — анімації грають як у Blockbench (tools/make_calf_model.py) */
    public static BullModel calfFall() {
        BullModel m = new BullModel("calf_fall", "calf", "calf_model", true, true, CALF_FRONT, CALF_HIND, CALF_SIDE, CALF_LEG);
        m.fallModel = true;
        return m;
    }
    private static final String[] LEGS = { "prawa_perednr_kopyto", "liwa_peredne_kopyto", "prawa_zadne_kopyto", "liwe_zadne_kopyto" };

    @Override
    public ResourceLocation getModelResource(HungryCow cow) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(HungryCow cow) {
        return cowModel && !calfModel ? CowCoatMix.texture(cow, TEXTURE) : TEXTURE;   // теля — своя текстура Fij   // корова — суміш 8 текстур Fij (бик — своя)
    }

    /** Відірвані частини (біти `Wounds`): нижче коліна, голова, хвіст, вуха — сховати; решту — показати (кістки спільні для всіх корів) */
    private void hideMissing(int miss) {
        for (int i = 0; i < 4; i++) hide(LEGS[i] + "_kolino", (miss & (com.gigongibus.hungrycows.wounds.Wounds.LEG0 << i)) != 0);
        hide(HEAD, (miss & com.gigongibus.hungrycows.wounds.Wounds.HEAD) != 0);
        hide("hwist", (miss & com.gigongibus.hungrycows.wounds.Wounds.TAIL) != 0);
        hide("vuho1", (miss & com.gigongibus.hungrycows.wounds.Wounds.EAR_L) != 0);
        hide("vuho2", (miss & com.gigongibus.hungrycows.wounds.Wounds.EAR_R) != 0);
    }

    private void hide(String bone, boolean hidden) {
        CoreGeoBone b = getAnimationProcessor().getBone(bone);
        if (b != null) b.setHidden(hidden);
    }

    @Override
    public ResourceLocation getAnimationResource(HungryCow cow) {
        return ANIMATIONS;
    }

    // ОБЛИЧЧЯ ТЕЛЯТИ, ЩО ПАДАЄ (Fij, 03.12): щойно народилось — очі закриті 5–10 с; одразу після падіння очі крутяться колом,
    // як у мультиках; інакше — дивиться прямо й зрідка кліпає
    public static final float DIZZY_SPEED = 0.55F;     // обертів зіниць (радіан за тік): ~1 оберт за 0,6 с
    public static final float DIZZY_X = 0.5F, DIZZY_Y = 0.35F;   // наскільки далеко від середини ока ходить зіниця (пікс.)

    private void fallFace(HungryCow cow, float partial) {
        float t = cow.tickCount + partial;
        boolean closed = cow.newbornEyesClosedVisual();
        boolean dizzy = cow.newbornVisual() == HungryCow.NB_DAZE && !closed;
        boolean blink = !closed && (cow.tickCount % 90) < 3;   // кліпнуло
        // Fij (03.12): щойно розплющило очі — 3–5 с роззирається: зіниці перебігають туди-сюди (обидві разом)
        boolean look = cow.newbornLookAroundVisual();
        if (look && cow.tickCount >= cow.saccadeNext) {
            cow.saccadeNext = cow.tickCount + com.gigongibus.hungrycows.CowCalfhood.NB_LOOK_MIN
                    + cow.getRandom().nextInt(com.gigongibus.hungrycows.CowCalfhood.NB_LOOK_MAX - com.gigongibus.hungrycows.CowCalfhood.NB_LOOK_MIN + 1);
            cow.idleLookX = (cow.getRandom().nextFloat() * 2 - 1) * DIZZY_X;
            cow.idleLookY = (cow.getRandom().nextFloat() * 2 - 1) * DIZZY_Y;
        }
        // Fij (03.12): «не розкосо» — обидва ока дивляться в один бік разом (поворот морди до матері Fij 04.12 прибрав)
        float px = look ? cow.idleLookX : 0;
        float py = look ? cow.idleLookY : 0;
        for (String side : new String[] { "l", "r" }) {
            CoreGeoBone lid = getAnimationProcessor().getBone("povika_" + side);
            if (lid != null) { lid.setHidden(!(closed || blink)); lid.setScaleY(1); }
            CoreGeoBone pupil = getAnimationProcessor().getBone("zinycja_" + side);
            if (pupil != null) {
                float a = t * DIZZY_SPEED * (side.equals("l") ? 1 : -1);   // очі крутяться в різні боки — «запаморочилось»
                pupil.setPosX(dizzy ? Mth.cos(a) * DIZZY_X : px);
                pupil.setPosY(dizzy ? Mth.sin(a) * DIZZY_Y : py);
            }
            CoreGeoBone cloud = getAnimationProcessor().getBone("bilmo_" + side);
            if (cloud != null) cloud.setHidden(true);
        }
    }

    // Кути ставимо ЦІЛІ (від початкового положення), а не додаємо: раніше додавали щокадру — голова крутилась без кінця.
    // У GeckoLib кут нахилу навпаки: «донизу» = мінус (раніше бик, п'ючи, задирав голову — Fij)
    public static final float TAIL_WAG = 0.5F, TAIL_WAG_SPEED = 0.9F;   // хвостик під час смоктання: розмах (рад) і швидкість

    @Override
    public void setCustomAnimations(HungryCow cow, long instanceId, AnimationState<HungryCow> state) {
        super.setCustomAnimations(cow, instanceId, state);
        if (fallModel) {   // Fij (03.12, «анімація зламана»): код нижче щокадру скидав нахил ніг убік (у Fij — 77–90°), вирівнював шию,
            hideMissing(cow.missing());   // тягнув ноги до землі, крутив голову за поглядом і вуха — поверх його анімації
            fallFace(cow, state.getPartialTick());
            return;
        }
        CowIK.State ik = cow.ik;   // ноги до землі, прямовисні при нахилі тулуба
        boolean lying = cow.lyingVisual() || System.getenv("HC_SLEEP_DEBUG") != null;   // лежить / встає — ноги веде анімація   // корова лягла спати — ноги складає анімація сну Fij
        if (cowModel && !calfModel) {   // у теляти голова й так велика (модель Fij)
            CoreGeoBone h = getAnimationProcessor().getBone(HEAD);
            // теля (Fij, 01.12): голова відносно більша, що менше теля (до +35%)
            float hs = COW_HEAD_SCALE * (1 + com.gigongibus.hungrycows.CowCalfhood.HEAD_BIG * (1 - cow.growth()));
            if (h != null) { h.setScaleX(hs); h.setScaleY(hs); h.setScaleZ(hs); }
        }
        CowFace.apply(this, cow, state);   // очі, повіки, вуха, ніс — корові й (Fij, 29.11) бику
        hideMissing(cow.missing());        // відірване вибухом (Fij, 29.11) — не малюється
        // теля смокче — хвостик метляє (Fij прийняв ідею, 08.12)
        CoreGeoBone tail = getAnimationProcessor().getBone("hwist");
        if (tail != null) {
            if (cow.face(HungryCow.FACE_SUCKLE)) {
                float t = (cow.tickCount + state.getPartialTick()) * TAIL_WAG_SPEED;
                tail.setRotZ(tail.getInitialSnapshot().getRotZ() + (float) Math.sin(t) * TAIL_WAG);
                cow.tailWagging = true;
            } else if (cow.tailWagging) {
                tail.setRotZ(tail.getInitialSnapshot().getRotZ());
                cow.tailWagging = false;
            }
        }
        if (cow.ragdollVisual()) {          // падає тілом — ноги, коліна, голова за фізикою (без IK і погляду)
            RagdollView.applyBones(this, cow, state.getPartialTick());
            return;
        }
        // після падіння тілом (ragdoll) нога лишалась відведеною вбік (Fij, 29.11: «вивертаються копита») — щокадру назад
        for (String name : LEGS) {
            CoreGeoBone l = getAnimationProcessor().getBone(name);
            if (l != null) l.setRotZ(l.getInitialSnapshot().getRotZ());
        }
        for (int i = 0; i < 4 && !lying; i++) {
            CoreGeoBone leg = getAnimationProcessor().getBone(LEGS[i]);
            if (leg == null) continue;
            // Fij (28.11): коротша нога — згинається в коліні (кістка `…_kolino`), довша — трохи видовжується; підняла копито — коліно
            float len = 1 + ik.stretch[i] - CowIK.LIFT_UP * ik.lift[i];
            float[] b = HungryCowModel.bendBlend(len, i < 2, ik.bendW[i]);   // згин лише кроком униз
            if (i < 2 && (ik.kneel > 0.01F || ik.bow > 0.01F)) {
                // перед опущено (CowIK): нахилилась — коліна злегка згинаються до землі; на колінах — нижня половина ноги
                // складається назад (лягає на землю), верхня — майже прямовисна, коліно (зап'ястя) на землі
                float[] bw = HungryCowModel.bend(Math.min(1, len), true);
                float k = ik.kneel;
                b = new float[] { bw[0] * (1 - k) + KNEEL_HIP * k, bw[1] * (1 - k) + KNEEL_KNEE * k, bw[2] * (1 - k) };
            }
            leg.setScaleY(1 + b[2]);
            CoreGeoBone knee = getAnimationProcessor().getBone(LEGS[i] + "_kolino");
            if (knee != null) knee.setRotX(knee.getInitialSnapshot().getRotX() - b[1]);   // у GeckoLib кут навпаки
            // ногу крутить анімація (хода, біг, напад) — додати до її кута; стоїть — від початкового (інакше кут накопичувався б щокадру)
            boolean animated = cow.animMoving || cow.animNow() == HungryCow.Anim.ATTACK || cow.animNow() == HungryCow.Anim.PREPARE;
            float base = animated ? leg.getRotX() : leg.getInitialSnapshot().getRotX();
            leg.setRotX(base - ik.pitch * Mth.DEG_TO_RAD - b[0] + CowIK.LIFT_SWING * ik.lift[i]);
        }
        CoreGeoBone neck = getAnimationProcessor().getBone(NECK);
        CoreGeoBone head = getAnimationProcessor().getBone(HEAD);
        HungryCow.Anim a = cow.animNow();
        if (neck != null) {   // шия завжди рівна (Fij)
            neck.setRotX(neck.getInitialSnapshot().getRotX());
            neck.setRotY(neck.getInitialSnapshot().getRotY());
        }
        // голову крутить анімація (спокій 1, підготовка) — не заважаємо
        boolean animatedHead = a == HungryCow.Anim.PREPARE || cow.tickCount < cow.idleAnimUntil || lying;
        if (head == null || animatedHead) return;
        EntityModelData data = state.getData(DataTickets.ENTITY_MODEL_DATA);
        float yaw = 0, pitch = 0;
        if (a == HungryCow.Anim.DRINK) {
            pitch = -DRINK_PITCH;   // у GeckoLib «донизу» = мінус
        } else if ((a == HungryCow.Anim.NONE || a == HungryCow.Anim.GRAZE) && data != null) {
            yaw = data.netHeadYaw();
            float down = a == HungryCow.Anim.GRAZE ? HungryCow.GRAZE_MAX_PITCH : LOOK_PITCH_MAX;   // їсть — голова нижче
            pitch = Mth.clamp(data.headPitch(), -down, LOOK_PITCH_MAX);
        }
        long now = System.nanoTime();
        float dt = cow.headSmoothNanos == 0 ? 1F : Math.min(1F, (now - cow.headSmoothNanos) / 1.0E9F);   // секунд від минулого кадру
        cow.headSmoothNanos = now;
        float k = 1F - (float) Math.pow(0.5, dt / HEAD_HALF_TIME);   // яку частку шляху пройти за цей кадр
        cow.headYawNow += (yaw - cow.headYawNow) * k;
        cow.headPitchNow += (pitch - cow.headPitchNow) * k;
        head.setRotY(head.getInitialSnapshot().getRotY() + cow.headYawNow * Mth.DEG_TO_RAD);
        head.setRotX(head.getInitialSnapshot().getRotX() + cow.headPitchNow * Mth.DEG_TO_RAD);
    }
}
