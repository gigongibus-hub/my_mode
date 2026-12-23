package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.CowWheel;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.anim.AnimClip;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import com.gigongibus.hungrycows.chop.Chopping;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * АНІМАЦІЇ ГРАВЦЯ (Fij, 21.12): програє анімації Fij з Blockbench (`player_animations/*.json`, формат bedrock, без змін) на
 * звичайній моделі гравця. Кути й зсуви — як у Blockbench (x, y, z тих самих знаків; зсув y — угору). Голова й руки — «діти»
 * тулуба (як у моделі Fij: тулуб нахилився — плечі й голова з ним), ноги — ні; `root` зсуває всього гравця. Між анімаціями —
 * плавний перехід; на початку й наприкінці — плавно до звичайної пози гри.
 * Доїння: гравець сам підходить до місця біля вимені й повертається до корови, ноги не слухаються (рух — «досить, встаю»), руки
 * без предметів, з вимені цівки молока й дзюркіт у такт рукам; від першої особи — камера нижче.
 * Рубання: замах — поки наповнюється шкала сили (що сильніше — то вище), удар — коли відпустив; йдучи — ноги звичайні.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class PlayerAnims {
    private PlayerAnims() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double BLEND_IN = 0.2;          // с — з пози гри в анімацію
    public static final double BLEND_OUT = 0.3;         // с — з анімації в позу гри
    public static final double CHANGE = 0.25;           // с — з однієї анімації в іншу (сів → доїть → встає)
    public static final double MILK_LOOP_FROM = 1.0, MILK_LOOP_TO = 11.0;   // milk: перша секунда — руки до дійок, далі по колу (рівно 10 тактів)
    public static final double CHOP_RAISED = 0.5;       // с у chop_log / chop_tree: сокира найвище (кінець замаху)
    public static final double CHOP_HIT = 1.0;          // с: удар
    public static final double STRIKE_SECONDS = 0.16;   // удар униз — швидко (у відео Fij від замаху до дерева ~0,17 с)
    // після удару кліп грає далі (від CHOP_HIT до кінця файла, справжній час): сокира застрягла й мить стоїть, потім ривок
    // назад — висмикнув (як у відео Fij: ~0,25 с у дереві); лише стовбур — колода за картинками Fij, без цього
    public static final double STRIKE_HOLD = 0.12;      // колода (картинки Fij): після удару сокира ще мить на місці
    public static final float FP_PULL_FROM = 0.25F;     // с після удару — від першої особи починає висмикувати
    public static final float FP_PULL = 0.25F;          // наскільки піднімає сокиру, висмикуючи (частка висоти замаху)
    public static final double CHOP_OUT = 0.35;         // потім — до звичайної пози
    public static final float MILK_LOOK = 0.35F;        // доїть — голова лише трохи йде за поглядом
    public static final float WALK_LEGS = 3F;           // рубає йдучи — ноги звичайні (×швидкість ходи)
    public static final double WALK_TO_SPOT = 0.25;     // сідаючи — частка шляху до місця за тік
    public static final float TURN_TO_COW = 0.2F;       // сідаючи — частка повороту до корови за тік
    // від першої особи (рубання): сокира обертається довкола кулака
    // (не final — налагодження «fpset …» міняє їх у грі без перезапуску)
    public static float[] FP_PIVOT = { 0.56F, -0.52F, -0.72F };                // де кулак правої руки на екрані
    public static float[] FP_RAISE_MOVE = { -0.15F, 0.85F, 0.05F };            // замах: угору, за верх екрана
    public static float FP_RAISE_TILT = 25F, FP_RAISE_ROLL = 15F;              // сокира нахиляється назад, за голову
    public static float[] FP_HIT_MOVE = { -0.57F, 0.16F, -0.28F };          // удар: до середини, від себе
    public static float FP_HIT_TILT = 57F, FP_HIT_ROLL = 0F;                   // лезо вперед-униз, у приціл, ребром до гравця (підібрано в грі)
    public static float FP_ARM_TILT = 45F, FP_ARM_ROLL = 45F;                  // руки під час удару: від гравця до руків'я, хоч як стоїть лезо
    public static float[] FP_GRIP = { 0F, -0.235F, 0.085F };                   // ліва рука нижче правої по руків'ю (від кулака правої)
    // лезо стає по лінії розрубу (Fij, 23.12): уздовж погляду — сокиру видно з ребра; упоперек — руків'я праворуч від гравця.
    // Уся сокира з руками повертається довкола місця удару (прямо перед очима)
    public static float[] FP_CONTACT = { 0F, 0F, -1.25F };                     // місце удару (перед очима)
    public static final float FP_TURN_LEFT = -45F;     // лінія далі ліворуч, ніж це, — та сама лінія з другого боку (руків'я праворуч)
    public static final float FP_TURN_TIME = 0.08F;    // с: за стільки проходить більшу частину повороту до нової лінії
    // стовбур: замах праворуч назад, удар упоперек униз (налагодження «fptset …»)
    // стовбур — як у відео Fij від першої особи: замах — руки вгору-праворуч за край екрана; удар — кулаки внизу посередині,
    // руків'я від них угору-праворуч уперед, лезо в стовбурі (підібрано в грі)
    public static float[] FPT_PIVOT = { 0.56F, -0.52F, -0.72F };               // довкола чого обертається (стовбур)
    public static float[] FPT_RAISE_MOVE = { 0.3F, 0.95F, 0.1F };
    public static float FPT_RAISE_TILT = 40F, FPT_RAISE_ROLL = -30F;
    public static float[] FPT_HIT_MOVE = { -0.5F, 0.3F, -0.2F };
    public static float FPT_HIT_TILT = 0F, FPT_HIT_ROLL = -35F;
    // руки на руків'ї (зсув x y z і поворот угору-вниз, убік, нахил від того, як гра малює порожню руку; налагодження «fparm …»)
    public static float[] FP_RIGHT_ARM = { 0.18F, 0F, 0.05F, 0F, 0F, 0F };         // кулак на кінці руків'я (підібрано в грі)
    public static float[] FP_LEFT_ARM = { 1.3F, -0.3F, 0.1F, 0F, 0F, -10F };       // ліва — під правою на тому ж руків'ї
    // Fij (23.12: «руки висять»): рука від першої особи в грі коротка (кисть і шматок рукава біля кута екрана) — піднята, вона
    // висіла посеред екрана обрубком. Тепер за нею ще кілька шматків рукава — до плеча за краєм екрана
    public static int FP_SLEEVES = 5;                  // скільки шматків рукава додати
    public static final float FP_SLEEVE_STEP = 6F;     // довжина шматка (пікс. моделі; верхня половина руки — рукав)
    public static final float MILK_DROP_SIZE = 0.7F;    // цівка молока — товщина крапель
    public static final double MILK_DROP_STEP = 0.04;   // і як густо (бл. між краплями по висоті)
    public static final float MODEL_PX = 0.9375F / 16F; // піксель моделі гравця у блоках (гравець малюється ×0,9375)

    // ---------- кліпи ----------

    private static final Map<String, AnimClip> CLIPS = new HashMap<>();

    static AnimClip clip(String name) {
        return CLIPS.computeIfAbsent(name, PlayerAnims::load);
    }

    private static AnimClip load(String name) {
        ResourceLocation rl = new ResourceLocation(HungryCowsMod.MODID, "player_animations/" + name + ".json");
        try (Reader r = new InputStreamReader(Minecraft.getInstance().getResourceManager().getResourceOrThrow(rl).open(), StandardCharsets.UTF_8)) {
            AnimClip c = AnimClip.parse(r);
            return c;
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().error("Анімація гравця {} не читається", rl, e);
            return new AnimClip(1);
        }
    }

    // ---------- поза ----------

    static final String[] BONES = { "head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg" };
    static final int HEAD = 0, BODY = 1, RARM = 2, LARM = 3, RLEG = 4, LLEG = 5;

    /** Поза моделі: для кожної частини обертання (рад), місце (пікс. моделі гравця, як у грі) і розмір; + зсув усього гравця */
    static final class Pose {
        final float[][] rot = new float[6][3], pos = new float[6][3], scale = new float[6][3];
        final float[] root = new float[3];

        Pose copy() {
            Pose p = new Pose();
            for (int i = 0; i < 6; i++) { p.rot[i] = rot[i].clone(); p.pos[i] = pos[i].clone(); p.scale[i] = scale[i].clone(); }
            System.arraycopy(root, 0, p.root, 0, 3);
            return p;
        }

        /** a + s × (b − c) */
        static Pose addDiff(Pose a, Pose b, Pose c, float s) {
            Pose p = a.copy();
            for (int i = 0; i < 6; i++) for (int j = 0; j < 3; j++) {
                p.rot[i][j] += Mth.wrapDegrees((b.rot[i][j] - c.rot[i][j]) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * s;
                p.pos[i][j] += (b.pos[i][j] - c.pos[i][j]) * s;
                p.scale[i][j] += (b.scale[i][j] - c.scale[i][j]) * s;
            }
            for (int j = 0; j < 3; j++) p.root[j] += (b.root[j] - c.root[j]) * s;
            return p;
        }

        static Pose lerp(Pose a, Pose b, float k) {
            Pose p = new Pose();
            for (int i = 0; i < 6; i++) for (int j = 0; j < 3; j++) {
                p.rot[i][j] = a.rot[i][j] + Mth.wrapDegrees((b.rot[i][j] - a.rot[i][j]) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * k;
                p.pos[i][j] = Mth.lerp(k, a.pos[i][j], b.pos[i][j]);
                p.scale[i][j] = Mth.lerp(k, a.scale[i][j], b.scale[i][j]);
            }
            for (int j = 0; j < 3; j++) p.root[j] = Mth.lerp(k, a.root[j], b.root[j]);
            return p;
        }
    }

    private static ModelPart part(PlayerModel<?> m, int i) {
        return switch (i) { case HEAD -> m.head; case BODY -> m.body; case RARM -> m.rightArm; case LARM -> m.leftArm; case RLEG -> m.rightLeg; default -> m.leftLeg; };
    }

    /** Перед позою гри — усі частини гравця в початкове положення (див. `PlayerModelMixin`) */
    public static void resetPose(PlayerModel<?> m) {
        for (ModelPart p : new ModelPart[] { m.head, m.hat, m.body, m.jacket, m.rightArm, m.rightSleeve, m.leftArm, m.leftSleeve,
                m.rightLeg, m.rightPants, m.leftLeg, m.leftPants }) {
            p.resetPose();
            p.xScale = p.yScale = p.zScale = 1;
        }
    }

    /** З `PlayerModelMixin`: малюємо руку від першої особи під час рубання — `handPiece` 0 сама рука, далі продовження рукава */
    public static boolean stretchHand(PlayerModel<?> m) {
        if (!drawingHand) return false;
        float d = FP_SLEEVE_STEP * handPiece, thin = 1 - 0.02F * handPiece;   // тонші — кисть продовження схована в попередньому шматку
        for (ModelPart p : new ModelPart[] { m.rightArm, m.rightSleeve, m.leftArm, m.leftSleeve }) {
            p.x += Mth.sin(p.zRot) * d;                // уздовж руки, до плеча
            p.y -= Mth.cos(p.zRot) * d;
            p.xScale = p.zScale = thin;
        }
        // верхній шар рукава (браслети тощо) — лише на самій руці, інакше повторюється на кожному шматку (видимість гра ставить щоразу сама)
        if (handPiece > 0) m.rightSleeve.visible = m.leftSleeve.visible = false;
        return true;
    }

    private static Pose capture(PlayerModel<?> m) {
        Pose p = new Pose();
        for (int i = 0; i < 6; i++) {
            ModelPart mp = part(m, i);
            p.rot[i][0] = mp.xRot; p.rot[i][1] = mp.yRot; p.rot[i][2] = mp.zRot;
            p.pos[i][0] = mp.x; p.pos[i][1] = mp.y; p.pos[i][2] = mp.z;
            p.scale[i][0] = mp.xScale; p.scale[i][1] = mp.yScale; p.scale[i][2] = mp.zScale;
        }
        return p;
    }

    private static void write(PlayerModel<?> m, Pose p) {
        for (int i = 0; i < 6; i++) {
            ModelPart mp = part(m, i);
            mp.xRot = p.rot[i][0]; mp.yRot = p.rot[i][1]; mp.zRot = p.rot[i][2];
            mp.x = p.pos[i][0]; mp.y = p.pos[i][1]; mp.z = p.pos[i][2];
            mp.xScale = p.scale[i][0]; mp.yScale = p.scale[i][1]; mp.zScale = p.scale[i][2];
        }
        copy(m.hat, m.head); copy(m.jacket, m.body);
        copy(m.rightSleeve, m.rightArm); copy(m.leftSleeve, m.leftArm);
        copy(m.rightPants, m.rightLeg); copy(m.leftPants, m.leftLeg);
    }

    private static void copy(ModelPart to, ModelPart from) {
        to.copyFrom(from);
        to.xScale = from.xScale; to.yScale = from.yScale; to.zScale = from.zScale;
    }

    /**
     * Поза кліпу в час t (як у Blockbench): голова й руки — діти тулуба; vanilla — поза гри цього кадру (з неї — погляд голови й,
     * якщо legsShare > 0, ноги); look — яка частка погляду додається до голови.
     */
    private static Pose clipPose(AnimClip c, double t, PlayerModel<?> m, Pose vanilla, float look, float legsShare) {
        Pose p = new Pose();
        float[][] rotDeg = new float[6][], off = new float[6][];
        for (int i = 0; i < 6; i++) {
            float[] r = c.sample(BONES[i], 0, t), o = c.sample(BONES[i], 1, t), s = c.sample(BONES[i], 2, t);
            rotDeg[i] = r == null ? new float[3] : r;
            off[i] = o == null ? new float[3] : new float[]{ o[0], -o[1], o[2] };   // у грі y — донизу
            p.scale[i] = s == null ? new float[]{ 1, 1, 1 } : s.clone();
        }
        float[] root = c.sample("root", 1, t);
        if (root != null) { p.root[0] = root[0]; p.root[1] = -root[1]; p.root[2] = root[2]; }
        // тулуб
        PartPose bd = m.body.getInitialPose();
        float[] br = rad(rotDeg[BODY]);
        p.rot[BODY] = br;
        p.pos[BODY] = new float[]{ bd.x + off[BODY][0], bd.y + off[BODY][1], bd.z + off[BODY][2] };
        Quaternionf qb = new Quaternionf().rotationZYX(br[2], br[1], br[0]);
        // голова й руки — разом з тулубом
        for (int i : new int[]{ HEAD, RARM, LARM }) {
            PartPose d = part(m, i).getInitialPose();
            Vector3f rel = new Vector3f(d.x - bd.x + off[i][0], d.y - bd.y + off[i][1], d.z - bd.z + off[i][2]);
            qb.transform(rel);
            p.pos[i] = new float[]{ p.pos[BODY][0] + rel.x, p.pos[BODY][1] + rel.y, p.pos[BODY][2] + rel.z };
            float[] r = rad(rotDeg[i]);
            if (i == HEAD) { r[0] += vanilla.rot[HEAD][0] * look; r[1] += vanilla.rot[HEAD][1] * look; }
            Quaternionf q = new Quaternionf(qb).mul(new Quaternionf().rotationZYX(r[2], r[1], r[0]));
            Vector3f e = q.getEulerAnglesZYX(new Vector3f());
            p.rot[i] = new float[]{ e.x, e.y, e.z };
        }
        // ноги — окремо
        for (int i : new int[]{ RLEG, LLEG }) {
            PartPose d = part(m, i).getInitialPose();
            p.rot[i] = rad(rotDeg[i]);
            p.pos[i] = new float[]{ d.x + off[i][0], d.y + off[i][1], d.z + off[i][2] };
            if (legsShare > 0) for (int j = 0; j < 3; j++) {
                p.rot[i][j] = Mth.lerp(legsShare, p.rot[i][j], vanilla.rot[i][j]);
                p.pos[i][j] = Mth.lerp(legsShare, p.pos[i][j], vanilla.pos[i][j]);
            }
        }
        return p;
    }

    private static float[] rad(float[] deg) {
        return new float[]{ deg[0] * Mth.DEG_TO_RAD, deg[1] * Mth.DEG_TO_RAD, deg[2] * Mth.DEG_TO_RAD };
    }

    // ---------- що грає кожен гравець ----------

    static final class Track {
        PlayerAnim kind;
        double start;               // с (час гри), коли почалась ця анімація
        double changeDur = BLEND_IN;
        Pose from;                  // поза, з якої плавно переходимо (null — з пози гри)
        Pose last;                  // що показали останнім кадром
        double chargeT;             // рубання: докуди дійшов замах (с кліпу), коли вдарив
        int cowId = -1;
        Vec3 spot;
        float yaw;
        double strokeT = -1;        // доїння: час кліпу в минулому тіку (для цівок у такт рукам)
        boolean cancelSent;
        float fpLast, fpStart;
        float turn, turnShown;      // від першої особи: на скільки сокира розвернута до лінії розрубу (градуси)
        long turnNanos;
        boolean treeLast;           // останній замах був на стовбур (щоб і повернення було «збоку»)      // від першої особи: висота замаху (1 — над головою, < 0 — удар униз), щоб переходити плавно
    }

    private static final Map<Integer, Track> TRACKS = new HashMap<>();

    private static double now(float pt) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : (mc.level.getGameTime() + pt) / 20.0;
    }

    /** Пакет від сервера */
    public static void play(PlayerAnimPacket.Play m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && m.playerId() == mc.player.getId() && m.kind().chop()) return;   // свій замах гравець уже показує сам
        Track t = set(m.playerId(), m.kind());
        if (t != null && m.cowId() >= 0) { t.cowId = m.cowId(); t.spot = new Vec3(m.x(), m.y(), m.z()); t.yaw = m.yaw(); }
    }

    /** Свій гравець (рубання): показати й сказати серверу, щоб бачили інші */
    public static void playLocal(PlayerAnim kind) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Track cur = TRACKS.get(mc.player.getId());
        if (cur != null && cur.kind.milking()) return;
        if (cur == null && kind == PlayerAnim.NONE) return;
        if (cur != null && cur.kind == kind) return;
        set(mc.player.getId(), kind);
        ModNetwork.CHANNEL.sendToServer(new PlayerAnimPacket.Request(kind));
    }

    private static Track set(int id, PlayerAnim kind) {
        double t = now(Minecraft.getInstance().getPartialTick());
        Track tr = TRACKS.get(id);
        if (tr == null) {
            if (kind == PlayerAnim.NONE) return null;
            tr = new Track();
            tr.from = null;
            tr.changeDur = BLEND_IN;
            TRACKS.put(id, tr);
        } else {
            boolean charged = (tr.kind == PlayerAnim.CHOP_LOG_CHARGE && kind == PlayerAnim.CHOP_LOG_STRIKE)
                    || (tr.kind == PlayerAnim.CHOP_TREE_CHARGE && kind == PlayerAnim.CHOP_TREE_STRIKE);
            if (charged) tr.chargeT = chargeT(t - tr.start);
            tr.from = tr.last;
            tr.changeDur = kind == PlayerAnim.NONE ? BLEND_OUT : charged ? 0.04 : CHANGE;
        }
        tr.kind = kind;
        tr.start = t;
        tr.strokeT = -1;
        tr.cancelSent = false;
        tr.fpStart = tr.fpLast;
        return tr;
    }

    private static double chargeT(double elapsed) {
        return CHOP_RAISED * Math.min(1, elapsed / (Chopping.GAUGE_TICKS / 20.0));
    }

    /** Що зараз показати (без плавних переходів); null — позу гри */
    private static Pose target(Track tr, double t, PlayerModel<?> m, Pose vanilla, float walk) {
        double e = t - tr.start;
        float legs = Math.min(1, walk * WALK_LEGS);
        return switch (tr.kind) {
            case MILK_SIT -> clipPose(clip("milk_sit"), Math.min(e, clip("milk_sit").length), m, vanilla, MILK_LOOK, 0);
            case MILK -> clipPose(clip("milk"), milkTime(e), m, vanilla, MILK_LOOK, 0);
            case MILK_STAND -> clipPose(clip("milk_stand"), Math.min(e, clip("milk_stand").length), m, vanilla, MILK_LOOK, 0);
            case CHOP_LOG_CHARGE, CHOP_TREE_CHARGE -> clipPose(clip(chopClip(tr.kind)), chargeT(e), m, vanilla, 1, legs);
            case CHOP_LOG_STRIKE, CHOP_TREE_STRIKE -> {
                // удар — та сама дорога, що в кліпі (від замаху до удару, крізь проміжні пози), а різниця від недотягнутого
                // замаху (відпустив раніше) поступово зникає
                AnimClip c = clip(chopClip(tr.kind));
                if (e > STRIKE_SECONDS)                    // удар уже влучив: далі кліп як є — тримає в дереві, висмикує
                    yield clipPose(c, Math.min(c.length, CHOP_HIT + (e - STRIKE_SECONDS)), m, vanilla, 1, legs);
                float k = (float) Math.min(1, e / STRIKE_SECONDS);
                k = k * k;
                Pose path = clipPose(c, CHOP_RAISED + (CHOP_HIT - CHOP_RAISED) * k, m, vanilla, 1, legs);
                yield Pose.addDiff(path, clipPose(c, tr.chargeT, m, vanilla, 1, legs), clipPose(c, CHOP_RAISED, m, vanilla, 1, legs), 1 - k);
            }
            default -> null;
        };
    }

    /** Скільки після удару ще грає кліп (сокира в дереві, висмикнув) */
    private static double strikeAfter(PlayerAnim k) {
        return Math.max(STRIKE_HOLD, clip(chopClip(k)).length - CHOP_HIT);
    }

    private static String chopClip(PlayerAnim k) {
        return k == PlayerAnim.CHOP_TREE_CHARGE || k == PlayerAnim.CHOP_TREE_STRIKE ? "chop_tree" : "chop_log";
    }

    private static double milkTime(double e) {
        return e < MILK_LOOP_TO ? e : MILK_LOOP_FROM + (e - MILK_LOOP_FROM) % (MILK_LOOP_TO - MILK_LOOP_FROM);
    }

    /** З mixin-у: наприкінці `PlayerModel.setupAnim` — поставити позу анімації */
    public static void apply(PlayerModel<?> model, LivingEntity entity, float walk) {
        if (!(entity instanceof Player) || drawingHand) return;
        Track tr = TRACKS.get(entity.getId());
        if (tr == null) return;
        double t = now(Minecraft.getInstance().getPartialTick());
        Pose vanilla = capture(model);
        Pose target = target(tr, t, model, vanilla, walk);
        if (target == null) target = vanilla;
        Pose from = tr.from != null ? tr.from : vanilla;
        float k = (float) Mth.clamp((t - tr.start) / tr.changeDur, 0, 1);
        k = k * k * (3 - 2 * k);
        Pose out = k >= 1 ? target : Pose.lerp(from, target, k);
        write(model, out);
        tr.last = out.copy();
    }

    // ---------- щотіку: кінці анімацій, доїння ----------

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { TRACKS.clear(); return; }
        debugAim(mc);
        double t = now(0);
        TRACKS.entrySet().removeIf(en -> {
            Track tr = en.getValue();
            Entity p = mc.level.getEntity(en.getKey());
            if (!(p instanceof Player pl) || p.isRemoved()) return true;
            double el = t - tr.start;
            if (tr.kind == PlayerAnim.NONE) return el > tr.changeDur;
            if ((tr.kind == PlayerAnim.CHOP_LOG_STRIKE || tr.kind == PlayerAnim.CHOP_TREE_STRIKE) && el > STRIKE_SECONDS + strikeAfter(tr.kind)) {
                tr.from = tr.last; tr.kind = PlayerAnim.NONE; tr.start = t; tr.changeDur = CHOP_OUT; tr.fpStart = tr.fpLast;
                return false;
            }
            if (tr.kind.milking()) milkTick(mc, pl, tr, el);
            return false;
        });
    }

    private static void milkTick(Minecraft mc, Player p, Track tr, double el) {
        if (tr.spot == null) return;
        boolean local = p == mc.player;
        // сідаючи — сам іде до місця й повертається до корови; далі тулуб дивиться на корову, голова вільна
        if (local && tr.kind != PlayerAnim.MILK_STAND) {
            Vec3 d = tr.spot.subtract(p.position());
            if (d.horizontalDistanceSqr() > 1.0E-4)
                p.setPos(p.getX() + d.x * WALK_TO_SPOT, p.getY(), p.getZ() + d.z * WALK_TO_SPOT);
            p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
            if (tr.kind == PlayerAnim.MILK_SIT) {
                p.setYRot(Mth.rotLerp(TURN_TO_COW, p.getYRot(), tr.yaw));
                p.setYHeadRot(p.getYRot());
            }
        }
        p.yBodyRot = tr.kind == PlayerAnim.MILK_SIT ? Mth.rotLerp(TURN_TO_COW, p.yBodyRot, tr.yaw) : tr.yaw;
        p.yBodyRotO = p.yBodyRot;
        // цівки молока — коли рука тягне дійку (права — на півсекунді, ліва — на цілій)
        if (tr.kind != PlayerAnim.MILK) return;
        double ct = milkTime(el);
        double prev = tr.strokeT;
        tr.strokeT = ct;
        if (prev < 0 || ct < prev) return;
        if (!(mc.level.getEntity(tr.cowId) instanceof HungryCow cow)) return;
        for (double mark : new double[]{ 0.0, 0.5 }) {
            double a = Math.floor(prev - mark), b = Math.floor(ct - mark);
            if (b > a && ct >= 1.0) squirt(mc, p, cow, tr, mark == 0.5);
        }
    }

    /** Цівка молока з дійки донизу і дзюркіт */
    private static void squirt(Minecraft mc, Player p, HungryCow cow, Track tr, boolean right) {
        Vec3 udder = CowWheel.partPoint(cow, CowWheel.Part.UDDER);
        double a = Math.toRadians(tr.yaw);
        Vec3 rightDir = new Vec3(-Math.cos(a), 0, -Math.sin(a));                  // праворуч від гравця
        Vec3 fwd = new Vec3(-Math.sin(a), 0, Math.cos(a));
        Vec3 teat = udder.add(rightDir.scale(right ? 0.09 : -0.09)).add(fwd.scale(-0.12));
        double ground = cow.getY() + 0.02;
        var rnd = cow.getRandom();
        DustParticleOptions milk = new DustParticleOptions(new Vector3f(0.98F, 0.97F, 0.92F), MILK_DROP_SIZE);
        for (double y = teat.y; y > ground; y -= MILK_DROP_STEP)
            mc.level.addParticle(milk, teat.x + (rnd.nextDouble() - 0.5) * 0.02, y, teat.z + (rnd.nextDouble() - 0.5) * 0.02, 0, -0.05, 0);
        for (int i = 0; i < 2; i++)
            mc.level.addParticle(ParticleTypes.SPLASH, teat.x, ground + 0.05, teat.z, (rnd.nextDouble() - 0.5) * 0.1, 0.05, (rnd.nextDouble() - 0.5) * 0.1);
        mc.level.playLocalSound(teat.x, teat.y, teat.z, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, SoundSource.PLAYERS,
                0.6F, 1.25F + rnd.nextFloat() * 0.3F, false);
    }

    /** Свій гравець доїть (ноги не слухаються, руки порожні, камера нижче) */
    private static Track localMilk() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        Track tr = TRACKS.get(mc.player.getId());
        return tr != null && tr.kind.milking() ? tr : null;
    }

    /** Руки без предметів — доїть (з mixin-у шару предметів у руках) */
    public static boolean hideHeldItems(LivingEntity e) {
        Track tr = TRACKS.get(e.getId());
        return tr != null && tr.kind.milking();
    }

    // доїть — ноги не слухаються; клавіша руху чи стрибок — «досить, встаю»
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent e) {
        Track tr = localMilk();
        if (tr == null) return;
        var in = e.getInput();
        boolean wants = in.up || in.down || in.left || in.right || in.jumping;
        if (wants && !tr.cancelSent && tr.kind != PlayerAnim.MILK_STAND) {
            tr.cancelSent = true;
            ModNetwork.CHANNEL.sendToServer(new PlayerAnimPacket.Request(PlayerAnim.MILK_CANCEL));
        }
        in.up = in.down = in.left = in.right = in.jumping = in.shiftKeyDown = false;
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent e) {
        if (localMilk() != null) { e.setCanceled(true); return; }
        // рубання від першої особи: сокира піднімається над головою (за шкалою сили) і б'є вниз перед собою
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        Float r = debugFirstPerson();
        Track tr = TRACKS.get(mc.player.getId());
        if (r == null) {
            if (tr == null || !(tr.kind.chop() || tr.kind == PlayerAnim.NONE && tr.fpStart != 0)) return;
            r = fpRaise(tr, now(e.getPartialTick()));
            tr.fpLast = r;
        }
        if (Math.abs(r) < 1.0E-3F) return;
        boolean tree = debugTree != null ? debugTree : tr != null && (tr.kind.chop()
                ? tr.kind == PlayerAnim.CHOP_TREE_CHARGE || tr.kind == PlayerAnim.CHOP_TREE_STRIKE : tr.treeLast);
        if (tr != null && tr.kind.chop()) tr.treeLast = tree;
        float[] rm = tree ? FPT_RAISE_MOVE : FP_RAISE_MOVE, hm = tree ? FPT_HIT_MOVE : FP_HIT_MOVE;
        float rt = tree ? FPT_RAISE_TILT : FP_RAISE_TILT, rr = tree ? FPT_RAISE_ROLL : FP_RAISE_ROLL;
        float ht = tree ? FPT_HIT_TILT : FP_HIT_TILT, hr = tree ? FPT_HIT_ROLL : FP_HIT_ROLL;
        e.setCanceled(true);
        var pose = e.getPoseStack();
        pose.pushPose();
        float up = Math.max(0, r), down = Math.max(0, -r);
        float[] piv = tree ? FPT_PIVOT : FP_PIVOT;
        if (!tree && (tr != null || debugTurn != null)) {
            float turn = debugTurn != null ? debugTurn : lineTurn(tr, mc.player.getViewYRot(e.getPartialTick()));
            float pitch = e.getInterpolatedPitch() * Mth.DEG_TO_RAD;
            pose.translate(FP_CONTACT[0], FP_CONTACT[1], FP_CONTACT[2]);
            pose.mulPose(new Quaternionf().rotationAxis(turn * Mth.DEG_TO_RAD, 0, Mth.cos(pitch), Mth.sin(pitch)));   // довкола вертикалі світу
            pose.translate(-FP_CONTACT[0], -FP_CONTACT[1], -FP_CONTACT[2]);
        }
        pose.translate(piv[0], piv[1], piv[2]);
        pose.translate(rm[0] * up + hm[0] * down, rm[1] * up + hm[1] * down, rm[2] * up + hm[2] * down);
        pose.mulPose(Axis.XP.rotationDegrees(rt * up - ht * down));
        pose.mulPose(Axis.ZP.rotationDegrees(rr * up + hr * down));
        pose.translate(-piv[0], -piv[1], -piv[2]);
        try {
            if (renderArm == null) renderArm = ObfuscationReflectionHelper.findMethod(net.minecraft.client.renderer.ItemInHandRenderer.class, "m_109371_",
                    net.minecraft.client.player.AbstractClientPlayer.class, float.class, float.class, net.minecraft.world.InteractionHand.class,
                    float.class, net.minecraft.world.item.ItemStack.class, float.class, com.mojang.blaze3d.vertex.PoseStack.class,
                    net.minecraft.client.renderer.MultiBufferSource.class, int.class);
            renderArm.invoke(mc.getEntityRenderDispatcher().getItemInHandRenderer(), mc.player, e.getPartialTick(), e.getInterpolatedPitch(),
                    e.getHand(), 0F, e.getItemStack(), e.getEquipProgress(), pose, e.getMultiBufferSource(), e.getPackedLight());
        } catch (Exception x) {
            com.mojang.logging.LogUtils.getLogger().error("Рука від першої особи не малюється", x);
        }
        // руки, що тримають руків'я (гра сама руку з предметом не малює — сокира «висіла б у повітрі»)
        if (!mc.player.isInvisible()) {
            var axe = new org.joml.Matrix4f(pose.last().pose());
            pose.popPose();
            pose.pushPose();
            for (boolean right : new boolean[]{ true, false }) {
                pose.pushPose();
                if (!tree) {                       // кулак — там, де руків'я, а рука йде від гравця (не крутиться разом із лезом)
                    Vector3f grip = new Vector3f(piv[0], piv[1], piv[2]);
                    if (!right) grip.add(FP_GRIP[0], FP_GRIP[1], FP_GRIP[2]);
                    Vector3f at = new org.joml.Matrix4f(pose.last().pose()).invert().mul(axe).transformPosition(new Vector3f(grip));
                    pose.translate(at.x, at.y, at.z);
                    pose.mulPose(Axis.XP.rotationDegrees(rt * up - FP_ARM_TILT * down));
                    pose.mulPose(Axis.ZP.rotationDegrees(rr * up + FP_ARM_ROLL * down));
                    pose.translate(-grip.x, -grip.y, -grip.z);
                } else pose.mulPoseMatrix(new org.joml.Matrix4f(pose.last().pose()).invert().mul(axe));
                drawArm(pose, e.getMultiBufferSource(), e.getPackedLight(), right, right ? FP_RIGHT_ARM : FP_LEFT_ARM, e.getEquipProgress());
                pose.popPose();
            }
        }
        pose.popPose();
    }

    /**
     * Рука від першої особи — так, як гра малює порожню руку (`ItemInHandRenderer.renderPlayerArm`), але ще зсунута/повернута
     * на off (x, y, z, поворот угору-вниз, убік, нахил), щоб кулак лягав на руків'я сокири
     */
    private static void drawArm(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf, int light,
                                boolean right, float[] off, float equip) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer r)) return;
        float f = right ? 1 : -1;
        pose.pushPose();
        pose.translate(off[0], off[1], off[2]);
        pose.mulPose(Axis.XP.rotationDegrees(off[3]));
        pose.mulPose(Axis.YP.rotationDegrees(off[4]));
        pose.mulPose(Axis.ZP.rotationDegrees(off[5]));
        pose.translate(f * 0.64F, -0.6F + equip * -0.6F, -0.72F);
        pose.mulPose(Axis.YP.rotationDegrees(f * 45.0F));
        pose.translate(f * -1.0F, 3.6F, 3.5F);
        pose.mulPose(Axis.ZP.rotationDegrees(f * 120.0F));
        pose.mulPose(Axis.XP.rotationDegrees(200.0F));
        pose.mulPose(Axis.YP.rotationDegrees(f * -135.0F));
        pose.translate(f * 5.6F, 0.0F, 0.0F);
        drawingHand = true;                        // гра для руки кличе setupAnim — нашої пози від третьої особи тут не треба
        try {
            for (handPiece = 0; handPiece <= FP_SLEEVES; handPiece++) {
                if (right) r.renderRightHand(pose, buf, light, mc.player);
                else r.renderLeftHand(pose, buf, light, mc.player);
            }
        } finally {
            handPiece = 0;
            drawingHand = false;
        }
        pose.popPose();
    }

    /** Поворот сокири до лінії розрубу: поки замахується — плавно йде за лінією, удар — тримає, опускає — повертається */
    private static float lineTurn(Track tr, float yaw) {
        long now = System.nanoTime();
        float dt = Math.min(0.1F, (now - tr.turnNanos) / 1.0E9F);
        tr.turnNanos = now;
        Float to = ChopClient.lineTurn(yaw);
        if (to != null) {
            float a = to % 180;                        // лінія однакова з обох боків
            if (a < FP_TURN_LEFT) a += 180;
            if (a >= 180 + FP_TURN_LEFT) a -= 180;
            tr.turn += (a - tr.turn) * (1 - (float) Math.exp(-dt / FP_TURN_TIME));
            tr.turnShown = tr.turn;
        } else if (tr.kind == PlayerAnim.NONE) tr.turn = tr.fpStart == 0 ? 0 : tr.turnShown * Mth.clamp(tr.fpLast / tr.fpStart, 0, 1);
        return tr.turn;
    }

    private static Float debugTurn;
    private static Method renderArm;
    private static boolean drawingHand;
    private static int handPiece;                      // який шматок руки малюється (0 — кисть)
    private static Boolean debugTree;

    /** Висота замаху від першої особи: 0…1 замах, до −1 — удар униз, потім назад до 0 */
    private static float fpRaise(Track tr, double t) {
        double e = t - tr.start;
        return switch (tr.kind) {
            case CHOP_LOG_CHARGE, CHOP_TREE_CHARGE -> {
                float k = (float) (chargeT(e) / CHOP_RAISED);
                yield tr.fpStart + (k * (2 - k) - tr.fpStart) * (float) Math.min(1, e / BLEND_IN);
            }
            case CHOP_LOG_STRIKE, CHOP_TREE_STRIKE -> {
                float k = (float) Math.min(1, e / STRIKE_SECONDS);
                float pull = tr.kind != PlayerAnim.CHOP_TREE_STRIKE ? 0 : (float) Mth.clamp((e - STRIKE_SECONDS - FP_PULL_FROM) / Math.max(0.05, strikeAfter(tr.kind) - FP_PULL_FROM), 0, 1);
                yield Mth.lerp(k * k, tr.fpStart, -1F) + FP_PULL * pull * pull * (3 - 2 * pull);
            }
            case NONE -> {
                float k = (float) Math.min(1, e / tr.changeDur);
                yield tr.fpStart * (1 - k * k * (3 - 2 * k));
            }
            default -> 0;
        };
    }

    /** Налагодження: «aim x y z» — повернутись до середини блока */
    private static void debugAim(Minecraft mc) {
        if (!"file".equals(DEBUG_CLIP) || mc.player == null) return;
        try {
            String s = java.nio.file.Files.readString(java.nio.file.Path.of("anim_debug.txt")).trim();
            if (!s.startsWith("aim ")) return;
            String[] a = s.split(" ");
            Vec3 d = new Vec3(Double.parseDouble(a[1]) + 0.5, Double.parseDouble(a[2]) + 0.9, Double.parseDouble(a[3]) + 0.5).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
        } catch (Exception ignored) {
        }
    }

    /** Налагодження: «fp:0.8» у anim_debug.txt — застигла висота замаху від першої особи */
    private static Float debugFirstPerson() {
        if (!"file".equals(DEBUG_CLIP)) return null;
        try {
            String s = java.nio.file.Files.readString(java.nio.file.Path.of("anim_debug.txt")).trim();
            String[] lines = s.split("\n");
            for (String l : lines) if (l.startsWith("fpset ") || l.startsWith("fptset ")) {   // fpset rx ry rz rTilt rRoll hx hy hz hTilt hRoll
                String[] a = l.trim().split(" ");
                float[] rm = { Float.parseFloat(a[1]), Float.parseFloat(a[2]), Float.parseFloat(a[3]) };
                float[] hm = { Float.parseFloat(a[6]), Float.parseFloat(a[7]), Float.parseFloat(a[8]) };
                if (l.startsWith("fpset ")) {
                    FP_RAISE_MOVE = rm; FP_RAISE_TILT = Float.parseFloat(a[4]); FP_RAISE_ROLL = Float.parseFloat(a[5]);
                    FP_HIT_MOVE = hm; FP_HIT_TILT = Float.parseFloat(a[9]); FP_HIT_ROLL = Float.parseFloat(a[10]);
                } else {
                    FPT_RAISE_MOVE = rm; FPT_RAISE_TILT = Float.parseFloat(a[4]); FPT_RAISE_ROLL = Float.parseFloat(a[5]);
                    FPT_HIT_MOVE = hm; FPT_HIT_TILT = Float.parseFloat(a[9]); FPT_HIT_ROLL = Float.parseFloat(a[10]);
                }
            }
            debugTurn = null;
            for (String l : lines) if (l.startsWith("fpturn ")) debugTurn = Float.parseFloat(l.substring(7).trim());
            for (String l : lines) if (l.startsWith("fpg ")) {
                String[] a = l.trim().split(" ");
                for (int i = 0; i < 3; i++) FP_GRIP[i] = Float.parseFloat(a[1 + i]);
                FP_ARM_TILT = Float.parseFloat(a[4]); FP_ARM_ROLL = Float.parseFloat(a[5]);
            }
            for (String l : lines) if (l.startsWith("fpcon ")) for (int i = 0; i < 3; i++) FP_CONTACT[i] = Float.parseFloat(l.trim().split(" ")[1 + i]);
            for (String l : lines) if (l.startsWith("fplen ")) FP_SLEEVES = Integer.parseInt(l.substring(6).trim());
            for (String l : lines) if (l.startsWith("fppiv ") || l.startsWith("fptpiv ")) {   // точка обертання x y z
                String[] a = l.trim().split(" ");
                float[] t = l.startsWith("fppiv ") ? FP_PIVOT : FPT_PIVOT;
                for (int i = 0; i < 3; i++) t[i] = Float.parseFloat(a[1 + i]);
            }
            for (String l : lines) if (l.startsWith("fparm ")) {          // fparm r0..r5 l0..l5
                String[] a = l.trim().split(" ");
                for (int i = 0; i < 6; i++) { FP_RIGHT_ARM[i] = Float.parseFloat(a[1 + i]); FP_LEFT_ARM[i] = Float.parseFloat(a[7 + i]); }
            }
            debugTree = lines[0].startsWith("fpt:") ? Boolean.TRUE : lines[0].startsWith("fp:") ? Boolean.FALSE : null;
            if (lines[0].startsWith("fpt:")) return Float.parseFloat(lines[0].substring(4).trim());
            return lines[0].startsWith("fp:") ? Float.parseFloat(lines[0].substring(3).trim()) : null;
        } catch (Exception x) {
            return null;
        }
    }

    // увесь гравець нижче / уперед (кістка root у файлах Fij) — сідає навпочіпки
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderPlayerEvent.Pre e) {
        Track tr = TRACKS.get(e.getEntity().getId());
        Pose last = tr != null ? tr.last : DEBUG_CLIP != null && e.getEntity() == Minecraft.getInstance().player ? debugLast : null;
        Vec3 off = last == null ? null : rootOffset(e.getEntity(), last, e.getPartialTick());
        e.getPoseStack().pushPose();
        if (off != null) e.getPoseStack().translate(off.x, off.y, off.z);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderPost(RenderPlayerEvent.Post e) {
        e.getPoseStack().popPose();
    }

    /** Зсув усього гравця у світі (з кістки root, у системі тулуба) */
    private static Vec3 rootOffset(Player p, Pose last, float pt) {
        float[] r = last.root;
        if (r[0] == 0 && r[1] == 0 && r[2] == 0) return null;
        float yaw = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
        // модель: +x — ліворуч гравця… у світі після повороту на 180 − yaw і віддзеркалення x, y
        Vector3f v = new Vector3f(-r[0] * MODEL_PX, -r[1] * MODEL_PX, r[2] * MODEL_PX);
        new Quaternionf().rotationY((float) Math.PI - yaw).transform(v);
        return new Vec3(v.x, v.y, v.z);
    }

    // від першої особи — камера нижче, коли сидить
    private static Method setPosition;

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles e) {
        Track tr = localMilk();
        Minecraft mc = Minecraft.getInstance();
        if (tr == null || tr.last == null || !mc.options.getCameraType().isFirstPerson()) return;
        float drop = tr.last.root[1] * MODEL_PX;              // y донизу (пікс. моделі)
        if (drop <= 0) return;
        Camera cam = e.getCamera();
        try {
            if (setPosition == null) setPosition = ObfuscationReflectionHelper.findMethod(Camera.class, "m_90584_", double.class, double.class, double.class);
            Vec3 c = cam.getPosition();
            setPosition.invoke(cam, c.x, c.y - drop, c.z);
        } catch (Exception ignored) {
        }
    }

    // ---------- налагодження: HC_PLAYER_ANIM_DEBUG=milk_sit|milk|milk_stand|chop_log|chop_tree — свій гравець по колу ----------

    static final String DEBUG_CLIP = System.getenv("HC_PLAYER_ANIM_DEBUG");

    private static Pose debugLast;

    /** true — налагодження показало свою позу (тоді звичайну не ставити) */
    public static boolean debugApply(PlayerModel<?> model, LivingEntity entity) {
        if (DEBUG_CLIP == null || entity != Minecraft.getInstance().player || drawingHand) return false;
        String name = DEBUG_CLIP;
        if (name.equals("file")) {                       // ім'я кліпу — з файлу anim_debug.txt у теці гри (міняти, не перезапускаючи)
            try { name = java.nio.file.Files.readString(java.nio.file.Path.of("anim_debug.txt")).trim(); } catch (Exception x) { return false; }
            name = name.split("\n")[0].trim();
            if (name.isEmpty() || name.equals("off") || name.startsWith("fp") || name.startsWith("aim")) { debugLast = null; return false; }
            if (name.equals("face")) {                   // повернутись до найближчої дорослої корови (перевірка доїння)
                Player me = (Player) entity;
                HungryCow cow = null;
                for (HungryCow c : me.level().getEntitiesOfClass(HungryCow.class, me.getBoundingBox().inflate(64), c -> !c.isBaby()))
                    if (cow == null || c.distanceToSqr(me) < cow.distanceToSqr(me)) cow = c;
                if (cow != null) {
                    Vec3 d = CowWheel.partPoint(cow, CowWheel.Part.BODY).subtract(me.getEyePosition());
                    me.setYRot((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90));
                    me.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
                }
                debugLast = null;
                return false;
            }
        }
        double fixed = -1;                               // «chop_log@0.5» — застигла поза в цей час
        int at = name.indexOf('@');
        if (at > 0) { fixed = Double.parseDouble(name.substring(at + 1)); name = name.substring(0, at); }
        AnimClip c = clip(name);
        double t = fixed >= 0 ? fixed : now(Minecraft.getInstance().getPartialTick()) % (c.length + 0.5);
        Pose out = clipPose(c, Math.min(t, c.length), model, capture(model), 0, 0);
        write(model, out);
        debugLast = out;
        return true;
    }
}
