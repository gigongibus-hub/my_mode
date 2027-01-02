package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.CowWheel;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.anim.AnimClip;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import com.gigongibus.hungrycows.anim.SandPose;
import com.gigongibus.hungrycows.chop.Chopping;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
    // ВІД ПЕРШОЇ ОСОБИ (Fij, 23.12: «сокира не зовсім у руці й не зовсім правильно повертається»). Сокира ставиться за руків'ям і
    // лезом (куди дивиться руків'я, куди — лезо, де вістря), а руки — ЗА СОКИРОЮ: кулак точно на руків'ї, рука йде від плеча.
    // Місця — у просторі погляду: x праворуч, y угору, z до гравця (уперед — мінус). «fpv НАЗВА x y z» — міняє в грі (налагодження)
    public static final float FP_AXE = 0.68F;          // розмір сокири (як у грі)
    public static final float FP_ARM = 0.6F;          // розмір руки (щоб кулак до сокири був як збоку, від третьої особи)
    // картинка сокири 16×16 (від середини, пікс.): уздовж руків'я (+ до леза) і впоперек (+ до вістря)
    public static final float[] FP_HAND_R = { -2.8F, -0.35F }, FP_HAND_L = { -6.8F, -0.35F }, FP_EDGE = { 3.9F, 3.9F };
    // стовбур: під прицілом — середина голови сокири, лезо вже в дереві. З лезом у прицілі вся голова лежала правіше й нижче, і здавалось, що б'є повз (Fij, 30.12)
    public static final float[] FP_SUNK = { 3.6F, 0.4F };
    public static final Map<String, float[]> FP = new HashMap<>(Map.of(
            "sandright", new float[]{ 0.75F, -0.6F, 0.1F },     // шліфує сидячи: плечі — нарізно, щоб рукави не закривали держак
            "sandleft", new float[]{ -0.95F, -0.25F, 0.05F },
            "shoulder", new float[]{ 0.5F, -0.75F, 0.2F },    // праве плече (ліве — дзеркально)
            "contact", new float[]{ 0F, 0F, -1.35F },           // де вістря в мить удару: у прицілі
            "up", new float[]{ 0.45F, 0.6F, -0.25F },         // колода: права рука в замаху (праворуч, щоб не закривати лінію)
            "updir", new float[]{ 0F, 0.55F, 0.8F },           //   і куди тоді руків'я (за голову)
            "treeup", new float[]{ 0.55F, 0.6F, -0.1F },        // стовбур: права рука в замаху (за правим плечем)
            "treeupdir", new float[]{ 0.6F, 0.65F, 0.45F },
            "tree", new float[]{ -40F, -22F, 15F },             // стовбур, удар: поворот руків'я, нахил донизу, нахил леза (градуси)
            "log", new float[]{ -18F, 0.5F, 0.12F }));          // колода, удар: нахил руків'я донизу (мінус — руки нижче за лезо, щоб лезо було видно); частка повороту лінії в замаху; дуга вперед
    static { FP.put("highup", new float[]{ 0.4F, 0.62F, -0.2F }); }    // над головою: права рука в замаху
    public static final float HIGH_HANDLE_DEG = 62F;   // удар над головою: руків'я йде вгору під таким кутом до стовбура
    public static final float FP_ARMS_IN = 3F;         // руки з'являються знизу за перші 1/3 замаху
    public static final float FP_LEFT_IN = 0.2F, FP_LEFT_FROM = 0.25F, FP_LEFT_AT = 0.42F;   // ліве плече йде праворуч (до 0,2), коли руки праворуч (від 0,25 до 0,42): рукав не закриває приціл
    public static final float FP_TURN_LEFT = -45F;     // лінія далі ліворуч, ніж це, — та сама лінія з другого боку (руків'я праворуч)
    public static final float FP_TURN_TIME = 0.08F;    // с: за стільки проходить більшу частину повороту до нової лінії
    // Fij (23.12: «руки висять»): рука від першої особи в грі коротка (кисть і шматок рукава біля кута екрана) — піднята, вона
    // висіла посеред екрана обрубком. Тепер за нею ще кілька шматків рукава — до плеча за краєм екрана
    public static int FP_SLEEVES = 5;                  // скільки шматків рукава додати
    public static final float FP_SLEEVE_STEP = 6F;     // довжина шматка (пікс. моделі; верхня половина руки — рукав)
    public static final float MILK_DROP_SIZE = 0.7F;    // цівка молока — товщина крапель
    public static final double MILK_DROP_STEP = 0.04;   // і як густо (бл. між краплями по висоті)
    public static final float SAND_HEAD = 38F, SAND_KNEES = 7F;   // шліфує: голова донизу; коліна нарізно (градуси)
    public static final float SAND_STOOP = 0.25F;       // сидить — ще й нахилився до держака: око нижче на стільки (бл.)
    public static final double SAND_HZ = 1.2;           // інші гравці бачать стільки рухів пемзою за секунду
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
            p.setPos(0, -d, 0);                        // рука прямо вздовж y (куди вона йде — вирішує drawArm), шматки — до плеча
            p.setRotation(0, 0, 0);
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
        Fp fpFree;                  // від першої особи: де була застрягла сокира, коли вийшла (null — не застрягала)
        Fp fpLast, fpStart;         // від першої особи: де сокира зараз і звідки почався цей рух
        float turn;      // від першої особи: на скільки сокира розвернута до лінії розрубу (градуси)
        long turnNanos;
        boolean sitting;            // шліфує сидячи (і поки встає) — пояс нижче рівно настільки, наскільки ноги відведені
        float sandAt = Float.NaN;   // де пемза була тік тому (тирса сиплеться, лише поки вона рухається)
        SandPose sand;              // де держак і пемза (для шару в руках)
        PlayerAnim chop = PlayerAnim.CHOP_LOG_CHARGE;    // останній замах: колода, стовбур збоку чи над головою
        boolean left;               // сокира в лівій руці — усе дзеркально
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
        if (!kind.sand()) ModNetwork.CHANNEL.sendToServer(new PlayerAnimPacket.Request(kind));   // шліфує — сервер знає сам
    }

    /** Свій гравець шліфує держак pos/index (сервер знає сам — `HandAxe.START`) */
    static void playSand(PlayerAnim kind, net.minecraft.core.BlockPos pos, int index) {
        playLocal(kind);
        Track t = TRACKS.get(Minecraft.getInstance().player.getId());
        if (t != null && t.kind.sand()) { t.cowId = index; t.spot = Vec3.atLowerCornerOf(pos); }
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
            boolean charged = tr.kind.charge() && kind.strike();
            if (charged) tr.chargeT = chargeT(t - tr.start);
            tr.from = tr.last;
            tr.changeDur = kind == PlayerAnim.NONE ? BLEND_OUT : charged ? 0.04 : CHANGE;
        }
        if (kind == PlayerAnim.SAND_SIT) tr.sitting = true;
        else if (kind != PlayerAnim.NONE) tr.sitting = false;
        if (kind == PlayerAnim.NONE && tr.sitting) tr.changeDur = SandPose.SIT_SECONDS;
        // перевів погляд вище чи нижче посеред замаху — інший замах, але так само високо
        double raised = tr.kind != null && tr.kind.charge() && kind.charge() ? t - tr.start : 0;
        tr.kind = kind;
        tr.start = t - raised;
        if (kind.charge()) {
            tr.chop = kind;
            boolean left = Minecraft.getInstance().level.getEntity(id) instanceof Player p && Chopping.left(p);
            if (left != tr.left) { tr.left = left; tr.fpLast = null; }
        }
        tr.strokeT = -1;
        tr.cancelSent = false;
        tr.fpStart = tr.fpLast;
        tr.fpFree = null;
        return tr;
    }

    private static double chargeT(double elapsed) {
        return CHOP_RAISED * Math.min(1, elapsed / (Chopping.GAUGE_TICKS / 20.0));
    }

    /** Що зараз показати (без плавних переходів); null — позу гри */
    private static Pose target(int player, Track tr, double t, PlayerModel<?> m, Pose vanilla, float walk) {
        if (!tr.left || !tr.kind.chop()) return targetRight(player, tr, t, m, vanilla, walk);
        return mirror(targetRight(player, tr, t, m, mirror(vanilla), walk));      // сокира в лівій — та сама поза в дзеркалі (Fij, 27.12)
    }

    /** Поза в дзеркалі: права рука й нога — лівими */
    private static Pose mirror(Pose a) {
        Pose p = new Pose();
        for (int i = 0; i < 6; i++) {
            int j = i == RARM ? LARM : i == LARM ? RARM : i == RLEG ? LLEG : i == LLEG ? RLEG : i;
            p.rot[i] = new float[]{ a.rot[j][0], -a.rot[j][1], -a.rot[j][2] };
            p.pos[i] = new float[]{ -a.pos[j][0], a.pos[j][1], a.pos[j][2] };
            p.scale[i] = a.scale[j].clone();
        }
        p.root[0] = -a.root[0];
        p.root[1] = a.root[1];
        p.root[2] = a.root[2];
        return p;
    }

    private static Pose targetRight(int player, Track tr, double t, PlayerModel<?> m, Pose vanilla, float walk) {
        double e = strikeTime(player, tr, t);
        float legs = Math.min(1, walk * WALK_LEGS);
        return switch (tr.kind) {
            case MILK_SIT -> clipPose(clip("milk_sit"), Math.min(e, clip("milk_sit").length), m, vanilla, MILK_LOOK, 0);
            case MILK -> clipPose(clip("milk"), milkTime(e), m, vanilla, MILK_LOOK, 0);
            case MILK_STAND -> clipPose(clip("milk_stand"), Math.min(e, clip("milk_stand").length), m, vanilla, MILK_LOOK, 0);
            case SAND, SAND_SIT -> sandPose((Player) Minecraft.getInstance().level.getEntity(player), tr, e, m, vanilla, legs);
            case CHOP_LOG_CHARGE, CHOP_TREE_CHARGE, CHOP_HIGH_CHARGE -> clipPose(clip(chopClip(tr.kind)), chargeT(e), m, vanilla, 1, legs);
            case CHOP_LOG_STRIKE, CHOP_TREE_STRIKE, CHOP_HIGH_STRIKE -> {
                // удар — та сама дорога, що в кліпі (від замаху до удару, крізь проміжні пози), а різниця від недотягнутого
                // замаху (відпустив раніше) поступово зникає
                AnimClip c = clip(chopClip(tr.kind));
                if (e > STRIKE_SECONDS) {                  // удар уже влучив: далі кліп як є — тримає в дереві, висмикує
                    Pose p = clipPose(c, Math.min(c.length, CHOP_HIT + (e - STRIKE_SECONDS)), m, vanilla, 1, legs);
                    Stuck s = tr.kind == PlayerAnim.CHOP_TREE_STRIKE ? STUCK.get(player) : null;
                    yield s == null ? p : strain(p, s, t);
                }
                float k = (float) Math.min(1, e / STRIKE_SECONDS);
                k = k * k;
                Pose path = clipPose(c, CHOP_RAISED + (CHOP_HIT - CHOP_RAISED) * k, m, vanilla, 1, legs);
                yield Pose.addDiff(path, clipPose(c, tr.chargeT, m, vanilla, 1, legs), clipPose(c, CHOP_RAISED, m, vanilla, 1, legs), 1 - k);
            }
            default -> null;
        };
    }

    // ---------- шліфує держак ----------

    /** Держак, який шліфує цей гравець (уже стоячи вертикально, як у руці); null — ніхто нічого */
    private static com.gigongibus.hungrycows.chop.WoodPiece sandStick(Player p, Track tr) {
        if (tr.spot == null) return null;
        var w = com.gigongibus.hungrycows.axe.HandAxe.handleAt(p.level(), net.minecraft.core.BlockPos.containing(tr.spot.add(0.5, 0.5, 0.5)), tr.cowId);
        return w == null ? null : w.canonical();
    }

    /** Де пемза на держаку (0…1): свій гравець — за мишкою, інші — туди й назад */
    private static float sandAt(Player p, double e) {
        SandingScreen s = p == Minecraft.getInstance().player ? SandingScreen.active() : null;
        return s != null ? s.at() : 0.5F + 0.5F * (float) Math.sin(e * Math.PI * 2 * SAND_HZ);
    }

    private static double sandHeight(Player p, Track tr) {
        return tr.spot == null ? tr.kind == PlayerAnim.SAND_SIT ? 0 : 1
                : com.gigongibus.hungrycows.axe.HandAxe.height(p, net.minecraft.core.BlockPos.containing(tr.spot.add(0.5, 0.5, 0.5)), tr.cowId);
    }

    private static SandPose sandGeometry(Player p, Track tr, double e) {
        boolean sit = tr.kind == PlayerAnim.SAND_SIT;
        return new SandPose((sit ? SandPose.GROUND : 24) - (float) sandHeight(p, tr) / SandPose.PX, sit, sandAt(p, e));
    }

    /** Тулуб нахилений до держака, ліва рука тримає його кінець, права з пемзою ходить уздовж; сидить — ноги під собою */
    private static Pose sandPose(Player p, Track tr, double e, PlayerModel<?> m, Pose vanilla, float legs) {
        SandPose s = tr.sand = sandGeometry(p, tr, e);
        Pose o = clipPose(clip("sand"), 0, m, vanilla, 0, legs);
        Vector3f neck = s.neck();
        o.rot[BODY] = new float[]{ s.lean * Mth.DEG_TO_RAD, 0, 0 };
        o.pos[BODY] = new float[]{ neck.x, neck.y, neck.z };
        o.pos[HEAD] = o.pos[BODY].clone();
        o.rot[HEAD] = new float[]{ SAND_HEAD * Mth.DEG_TO_RAD, 0, 0 };
        for (int i : new int[]{ RARM, LARM }) {
            Vector3f at = s.shoulder(i == RARM);
            o.pos[i] = new float[]{ at.x, at.y, at.z };
            o.scale[i] = new float[]{ 1, s.stretch(i == RARM), 1 };
            euler(o, i, s.arm(i == RARM));
        }
        if (tr.kind == PlayerAnim.SAND_SIT) {
            float u = (float) Math.min(1, e / SandPose.SIT_SECONDS);
            u = u * u * (3 - 2 * u);
            for (int i : new int[]{ RLEG, LLEG }) {
                o.rot[i] = new float[]{ u * Mth.HALF_PI, 0, (i == RLEG ? 1 : -1) * u * SAND_KNEES * Mth.DEG_TO_RAD };
                o.pos[i][2] -= 2 * u;
            }
        }
        return o;
    }

    // тирса з-під пемзи (Fij, 26.12): що ширший рух, то більше; летить куди попало, трохи вслід за пемзою
    public static final float DUST_PER_STROKE = 90, DUST_TICK_MAX = 45;   // частинок на один рух від краю до краю; не більше за тік
    public static final double DUST_SPREAD = 0.022, DUST_ALONG = 0.035, DUST_FLY = 0.018;   // розкид місця (бл.), вслід за рухом, у різні боки (бл./тік)

    private static void sandDust(Minecraft mc, Player p, Track tr, double e) {
        SandingScreen s = p == mc.player ? SandingScreen.active() : null;
        var stick = s != null ? s.stick() : sandStick(p, tr);
        float at = sandAt(p, e), was = Float.isNaN(tr.sandAt) ? at : tr.sandAt;
        tr.sandAt = at;
        if (stick == null || s != null && !s.rubbing()) return;
        var rnd = p.getRandom();
        float n = Math.min(DUST_TICK_MAX, Math.abs(at - was) * DUST_PER_STROKE);
        for (n *= 0.5F + rnd.nextFloat(); n > rnd.nextFloat(); n--) {
            float a = Mth.lerp(rnd.nextFloat(), was, at);          // уздовж усього шляху пемзи за цей тік
            Vec3 on, along;
            if (s != null && tr.kind == PlayerAnim.SAND && mc.options.getCameraType().isFirstPerson()) {
                on = fromView(p, SandingScreen.stickPoint(a));
                along = fromView(p, SandingScreen.stickPoint(1)).subtract(fromView(p, SandingScreen.stickPoint(0))).normalize();
            } else {
                boolean sit = tr.kind == PlayerAnim.SAND_SIT;
                float ground = sit ? SandPose.GROUND : 24;
                SandPose g = new SandPose(ground - (float) sandHeight(p, tr) / SandPose.PX, sit, a);
                Vec3 f = Vec3.directionFromRotation(0, p.getYRot());
                on = p.position().add(sandDir(f, g.rub).add(0, ground, 0).scale(SandPose.PX));
                along = sandDir(f, g.dir);
            }
            double k = DUST_ALONG * Math.signum(at - was) * rnd.nextDouble() * rnd.nextDouble();
            mc.particleEngine.add(SawdustParticle.fine(mc.level, on.x + rnd.nextGaussian() * DUST_SPREAD, on.y + rnd.nextGaussian() * DUST_SPREAD * 0.6, on.z + rnd.nextGaussian() * DUST_SPREAD,
                    along.x * k + rnd.nextGaussian() * DUST_FLY, along.y * k + rnd.nextGaussian() * DUST_FLY, along.z * k + rnd.nextGaussian() * DUST_FLY, stick.wood));
        }
    }

    /** Напрям у просторі моделі гравця → у світі (у пікселях моделі); f — куди повернутий */
    private static Vec3 sandDir(Vec3 f, Vector3f v) {
        return new Vec3(f.z * v.x - f.x * v.z, -v.y, -f.x * v.x - f.z * v.z);
    }

    /** Точка перед очима (простір погляду, як малюються руки) → у світі */
    private static Vec3 fromView(Player p, Vector3f v) {
        float k = (float) (Math.tan(Math.toRadians(worldFov) / 2) / Math.tan(Math.toRadians(handFov) / 2));
        Vector3f d = view(p.getXRot(), p.getYRot()).conjugate().transform(new Vector3f(v.x * k, v.y * k, v.z));
        return p.getEyePosition().add(d.x, d.y, d.z);
    }

    /** Чи хтось зараз шліфує цей держак — тоді на місці його не малювати, він у руках */
    static boolean sands(net.minecraft.core.BlockPos pos, int index) {
        for (Track t : TRACKS.values()) if (t.kind.sand() && t.cowId == index && t.spot != null && t.spot.equals(Vec3.atLowerCornerOf(pos))) return true;
        return false;
    }

    /** Держак і пемза — у руках гравця (третя особа); простір моделі гравця */
    static void drawSanding(Player p, com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf, int light) {
        Track tr = TRACKS.get(p.getId());
        if (tr == null || !tr.kind.sand() || tr.sand == null || tr.last == null) return;
        SandingScreen s = p == Minecraft.getInstance().player ? SandingScreen.active() : null;
        pose.pushPose();
        if (tr.kind == PlayerAnim.SAND_SIT) pose.translate(0, (SandPose.SIT_DROP - tr.last.root[1]) / 16, 0);   // ще сідає — держак уже в землі
        SandingScreen.drawAll(p, s, sandStick(p, tr), tr.sand, pose, buf, light, 0, v -> v.div(16), v -> v, 0.0625F / SandPose.PX);
        pose.popPose();
    }

    /** Від першої особи, коли сидить: те саме, але від ока (держак стоїть у землі, хоч як нахилена голова) */
    static void drawSandingFirst(Player p, SandingScreen s, com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf, int light, float pitch, float pt) {
        Track tr = TRACKS.get(p.getId());
        if (tr == null || !tr.kind.sand()) return;
        SandPose g = sandGeometry(p, tr, 0);
        float eye = p.getEyeHeight() - sitDrop(tr, now(pt));
        Quaternionf look = new Quaternionf().rotationX(pitch * Mth.DEG_TO_RAD);
        java.util.function.UnaryOperator<Vector3f> dir = v -> look.transform(v.set(-v.x, -v.y, v.z));
        java.util.function.UnaryOperator<Vector3f> at = v -> look.transform(v.set(-v.x * SandPose.PX, (SandPose.GROUND - v.y) * SandPose.PX - eye, v.z * SandPose.PX));
        float k = (float) (Math.tan(Math.toRadians(handFov) / 2) / Math.tan(Math.toRadians(worldFov) / 2));
        pose.pushPose();
        pose.scale(k, k, 1);                               // руки малюються зі своїм полем зору — щоб держак входив у землю там, де треба
        SandingScreen.drawAll(p, s, s.stick(), g, pose, buf, light, 1, at, dir, 1);
        if (!p.isInvisible()) {
            Vector3f along = dir.apply(new Vector3f(g.dir));
            arm(pose, buf, light, true, at.apply(new Vector3f(g.fist)), fpv("sandright"), along);
            arm(pose, buf, light, false, at.apply(new Vector3f(g.hold)), fpv("sandleft"), along);
        }
        pose.popPose();
    }

    /** На скільки нижче око, коли шліфує сидячи (бл.) */
    private static float sitDrop(Track tr, double t) {
        double e = t - tr.start;
        if (tr.sitting) {
            float u = (float) Mth.clamp(e / SandPose.SIT_SECONDS, 0, 1);
            u = u * u * (3 - 2 * u);
            if (tr.kind == PlayerAnim.NONE) u = 1 - u;
            return SandPose.drop(u * Mth.HALF_PI) * SandPose.PX + SAND_STOOP * u;
        }
        return 0;
    }

    // Fij (25.12: «інколи застрягла сокира», «покращити анімацію застрягання»): сокира лишається САМЕ В СТОВБУРІ — гравець повертає
    // голову чи переступає, а вона на місці; щойно засіла — дрижить; смикнув — розхитує руків'я вгору-вниз і тягне на себе всім тілом
    public static final double STUCK_AT = 0.1;         // с після удару — поза, на якій усе завмирає
    public static final double TUG_TIME = 0.5;         // один ривок (с)
    public static final float ROCK_DEG = 15F;          // розхитує: руків'я вгору-вниз довкола леза (градуси) …
    public static final float ROCK_WAVES = 1.5F;       // … стільки разів за ривок
    public static final float ROCK_SIDE_DEG = 5F;      // … і трохи вбік
    public static final float TUG_BACK = 0.05F;        // від першої особи тягне на себе (бл.)
    public static final float QUIVER_DEG = 5F, QUIVER_HZ = 13F, QUIVER_FADE = 8F;    // щойно засіла — дрижить, затихає за ~0,4 с
    public static final float STRAIN_DEG = 1F;         // між ривками ледь ворушиться — гравець тримає її й тисне
    public static final float LEAN_DEG = 24F;          // збоку: відхиляється назад, тягнучи
    public static final float KICK_DEG = 1.6F;         // камера: хитнуло від ривка …
    public static final float FREE_KICK_DEG = 3.5F;    // … і сильніше, коли вирвав
    public static final float FREE_TIME = 0.3F, FREE_PULL = 0.5F;    // вирвав: сокира летить назад (с; частка висоти замаху)

    private static final class Stuck {
        double at, tug = -9, freed = -1;   // коли засіла, смикнув, вийшла
        int tugs;
        float bodyYaw = Float.NaN;         // тулуб — до стовбура, повертається лише голова
    }

    private static final Map<Integer, Stuck> STUCK = new HashMap<>();
    private static final Map<Integer, Double> FREED = new HashMap<>();       // коли вирвав (для відмаху й камери)

    /** Від сервера (`fell/AxeStuck`) */
    public static void stuck(int player, int state) {
        double t = now(0);
        Track tr = TRACKS.get(player);
        if (state == com.gigongibus.hungrycows.fell.AxeStuck.FREED) {
            if (STUCK.remove(player) != null && tr != null && tr.kind == PlayerAnim.CHOP_TREE_STRIKE) {
                tr.start = t - STRIKE_SECONDS - STUCK_AT;                    // далі кліп висмикує сокиру
                tr.fpFree = tr.fpLast;
                FREED.put(player, t);
            }
            return;
        }
        Stuck s = STUCK.computeIfAbsent(player, k -> new Stuck());
        if (state == com.gigongibus.hungrycows.fell.AxeStuck.TUG) { s.tug = t; s.tugs++; } else s.at = t;
    }

    /** Наскільки зараз розхитане руків'я (градуси, + угору) */
    private static float rock(Stuck s, double t) {
        double q = t - s.at, k = (t - s.tug) / TUG_TIME;
        float a = q < 0 ? 0 : (float) (QUIVER_DEG * Math.exp(-QUIVER_FADE * q) * Math.sin(2 * Math.PI * QUIVER_HZ * q));
        if (k > 0 && k < 1) a += (float) (ROCK_DEG * (1 - k) * Math.sin(2 * Math.PI * ROCK_WAVES * k));
        else if (q > 0.5) a += STRAIN_DEG * (float) Math.sin(2 * Math.PI * 0.6 * q);
        return a;
    }

    /** Наскільки тягне на себе (0…1): швидко натягнув, повільно відпустив */
    private static float pull(Stuck s, double t) {
        double k = (t - s.tug) / TUG_TIME;
        return k <= 0 || k >= 1 ? 0 : (float) (k < 0.3 ? Math.sin(k / 0.3 * Math.PI / 2) : (1 - k) / 0.7 * (1 - 0.25 * Math.sin((k - 0.3) / 0.7 * Math.PI * 3)));
    }

    // Fij (26.12, фото: сокира й руки висять збоку від стовбура): раніше сокира «запам'ятовувала» місце на відстані 1,35 бл. від ока, а
    // стовбур насправді далі, і поле зору світу інше, ніж руки, — крок убік чи назад, і вона відпливала. Тепер запам'ятовується
    // СПРАВЖНЄ місце зарубки у світі, і щокадру сокира з руками стає туди, де воно видно на екрані

    private static Vec3 cutPoint;                    // куди вдарив (місце зарубки у світі)
    private static double worldFov = 70, handFov = 70;

    /** Удар по стовбуру: де зарубка (`ChopClient`) */
    static void cutAt(Vec3 p) {
        cutPoint = p;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFov(ViewportEvent.ComputeFov e) {
        if (e.usedConfiguredFov()) worldFov = e.getFOV(); else handFov = e.getFOV();
    }

    /** Мить удару по стовбуру від першої особи: лезо — у зарубці, хоч куди дивиться гравець; руки й плечі повертаються разом із нею */
    private static Fp inCut(PlayerAnim style, float pitch, float yaw, Vec3 eye, boolean left) {
        if (cutPoint == null || cutPoint.distanceToSqr(eye) > 64) return hit(style, 0, pitch);
        Vector3f d = new Vector3f((float) (cutPoint.x - eye.x), (float) (cutPoint.y - eye.y), (float) (cutPoint.z - eye.z)).rotateY((yaw + 180) * Mth.DEG_TO_RAD);
        if (left) d.x = -d.x;                                         // ліва рука: усе рахується в дзеркалі, перевертає `Fp.mirrored`
        yaw = 180;
        Quaternionf view = view(pitch, yaw);
        view.transform(d);
        float k = (float) (Math.tan(Math.toRadians(handFov) / 2) / Math.tan(Math.toRadians(worldFov) / 2));   // руки малюються зі своїм полем зору
        d.mul(k, k, 1);
        view.conjugate(new Quaternionf()).transform(d);
        float yawTo = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitchTo = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        return hit(style, 0, pitchTo).turned(view.mul(view(pitchTo, yawTo).conjugate(), new Quaternionf()));
    }

    private static Quaternionf view(float pitch, float yaw) {
        return new Quaternionf().rotateX(pitch * Mth.DEG_TO_RAD).rotateY((yaw + 180) * Mth.DEG_TO_RAD);
    }

    /** Від першої особи: сокира стоїть у стовбурі (`inCut`), руків'я розхитується довкола леза */
    private static Fp lodged(Stuck s, Fp in, double t, float pitch, float yaw) {
        Vector3f edge = in.point(FP_EDGE);
        Vector3f handle = in.handle().negate(), up = view(pitch, yaw).transform(new Vector3f(0, 1, 0));
        Vector3f side = new Vector3f(handle).cross(up).normalize();
        float a = rock(s, t), p = pull(s, t);
        Quaternionf turn = new Quaternionf().rotationAxis(a * Mth.DEG_TO_RAD, side)
                .mul(new Quaternionf().rotationAxis(p * ROCK_SIDE_DEG * (s.tugs % 2 == 0 ? 1 : -1) * Mth.DEG_TO_RAD, up));
        Fp f = new Fp(new Vector3f(), turn.mul(in.rot), 1, in.body);
        f.at.set(edge.add(handle.mul(p * TUG_BACK)).sub(f.point(FP_EDGE)));
        return f;
    }

    /** Збоку: кулаки лишаються на руків'ї (сокира в дереві), а тулуб відхиляється назад і тягне; розхитує — кулаки вгору-вниз */
    private static Pose strain(Pose p, Stuck s, double t) {
        float lean = -LEAN_DEG * pull(s, t) * Mth.DEG_TO_RAD, lift = rock(s, t) * Mth.DEG_TO_RAD * 12;    // 12 пікс. — від леза до кулаків
        Quaternionf body = new Quaternionf().rotationZYX(p.rot[BODY][2], p.rot[BODY][1], p.rot[BODY][0]);
        Vector3f waist = body.transform(new Vector3f(0, 12, 0)).add(p.pos[BODY][0], p.pos[BODY][1], p.pos[BODY][2]);
        Quaternionf back = new Quaternionf().rotationX(lean);
        Vector3f[] fist = new Vector3f[6];
        Quaternionf[] arm = new Quaternionf[6];
        for (int i : new int[]{ RARM, LARM }) {
            arm[i] = new Quaternionf().rotationZYX(p.rot[i][2], p.rot[i][1], p.rot[i][0]);
            fist[i] = arm[i].transform(new Vector3f(0, 10, 0)).add(p.pos[i][0], p.pos[i][1] - lift, p.pos[i][2]);
        }
        for (int i : new int[]{ BODY, HEAD, RARM, LARM }) {
            Vector3f at = back.transform(new Vector3f(p.pos[i][0], p.pos[i][1], p.pos[i][2]).sub(waist)).add(waist);
            p.pos[i] = new float[]{ at.x, at.y, at.z };
        }
        euler(p, BODY, back.mul(body, new Quaternionf()));
        for (int i : new int[]{ RARM, LARM }) {
            Vector3f to = fist[i].sub(p.pos[i][0], p.pos[i][1], p.pos[i][2]);
            euler(p, i, new Quaternionf().rotationTo(arm[i].transform(new Vector3f(0, 1, 0)), to.normalize()).mul(arm[i]));
        }
        return p;
    }

    private static void euler(Pose p, int i, Quaternionf q) {
        Vector3f e = q.getEulerAnglesZYX(new Vector3f());
        p.rot[i] = new float[]{ e.x, e.y, e.z };
    }

    /** Камеру трохи хитає від ривка, і сильніше — коли вирвав */
    @SubscribeEvent
    public static void onKick(ViewportEvent.ComputeCameraAngles e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.options.getCameraType().isFirstPerson()) return;
        double t = now((float) e.getPartialTick());
        Stuck s = STUCK.get(mc.player.getId());
        float k = s == null ? 0 : -KICK_DEG * pull(s, t);
        Double f = FREED.get(mc.player.getId());
        if (f != null && t - f < 0.45) k -= FREE_KICK_DEG * (float) (Math.sin(Math.PI * Math.sqrt((t - f) / 0.45)));
        if (k != 0) e.setPitch(e.getPitch() + k);
    }

    /** Чи застрягла моя сокира */
    public static boolean stuck() {
        var p = Minecraft.getInstance().player;
        return p != null && STUCK.containsKey(p.getId());
    }

    /** Час удару з урахуванням застряглої сокири */
    private static double strikeTime(int player, Track tr, double t) {
        double e = t - tr.start;
        return tr.kind == PlayerAnim.CHOP_TREE_STRIKE && STUCK.containsKey(player) ? Math.min(e, STRIKE_SECONDS + STUCK_AT) : e;
    }

    /** Скільки після удару ще грає кліп (сокира в дереві, висмикнув) */
    private static double strikeAfter(PlayerAnim k) {
        return Math.max(STRIKE_HOLD, clip(chopClip(k)).length - CHOP_HIT);
    }

    private static String chopClip(PlayerAnim k) {
        return k == PlayerAnim.CHOP_TREE_CHARGE || k == PlayerAnim.CHOP_TREE_STRIKE ? "chop_tree" : k == PlayerAnim.CHOP_HIGH_CHARGE || k == PlayerAnim.CHOP_HIGH_STRIKE ? "chop_high" : "chop_log";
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
        Pose target = target(entity.getId(), tr, t, model, vanilla, walk);
        if (target == null) target = vanilla;
        Pose from = tr.from != null ? tr.from : vanilla;
        float k = (float) Mth.clamp((t - tr.start) / tr.changeDur, 0, 1);
        k = k * k * (3 - 2 * k);
        Pose out = k >= 1 ? target : Pose.lerp(from, target, k);
        if (tr.sitting) out.root[1] = SandPose.drop(out.rot[RLEG][0]);
        write(model, out);
        tr.last = out.copy();
    }

    // ---------- щотіку: кінці анімацій, доїння ----------

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { TRACKS.clear(); STUCK.clear(); FREED.clear(); return; }
        STUCK.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        debugAim(mc);
        double t = now(0);
        TRACKS.entrySet().removeIf(en -> {
            Track tr = en.getValue();
            Entity p = mc.level.getEntity(en.getKey());
            if (!(p instanceof Player pl) || p.isRemoved()) return true;
            double el = t - tr.start;
            Stuck st = STUCK.get(en.getKey());
            if (st != null) {
                if (Float.isNaN(st.bodyYaw)) st.bodyYaw = pl.yBodyRot;
                pl.yBodyRot = pl.yBodyRotO = st.bodyYaw;
            }
            if (tr.kind == PlayerAnim.NONE) return el > tr.changeDur;
            if (tr.kind.strike() && strikeTime(en.getKey(), tr, t) > STRIKE_SECONDS + strikeAfter(tr.kind)) {
                tr.from = tr.last; tr.kind = PlayerAnim.NONE; tr.start = t; tr.changeDur = CHOP_OUT; tr.fpStart = tr.fpLast;
                return false;
            }
            if (tr.kind.sand()) {
                pl.yBodyRot = pl.yBodyRotO = pl.getYRot();
                sandDust(mc, pl, tr, el);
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
        if (e instanceof Player p && com.gigongibus.hungrycows.carry.Carrying.busy(p)) return true;   // несе колоду
        Track tr = TRACKS.get(e.getId());
        return tr != null && (tr.kind.milking() || tr.kind.sand());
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
        if (mc.player == null) return;
        Track tr = TRACKS.get(mc.player.getId());
        if (e.getHand() != Chopping.axeHand(mc.player)) {         // друга рука — теж на руків'ї: окремо не малюється
            if (tr != null && tr.fpLast != null && Chopping.holdsAxe(mc.player)) e.setCanceled(true);
            return;
        }
        Fp p = debugFirstPerson(e.getInterpolatedPitch());
        if (p == null) {
            if (tr == null) return;
            tr.fpLast = p = tr.kind.chop() || tr.kind == PlayerAnim.NONE && tr.fpStart != null
                    ? firstPerson(tr, now(e.getPartialTick()), e.getInterpolatedPitch(), mc.player.getViewYRot(e.getPartialTick()), e.getPartialTick()) : null;
            if (p == null) return;
            if (tr.left) p = p.mirrored();
        }
        boolean left = tr != null && tr.left;
        e.setCanceled(true);
        var pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(0, e.getEquipProgress() * -0.6F, 0);
        pose.pushPose();
        pose.translate(p.at.x, p.at.y, p.at.z);
        pose.mulPose(p.rot);
        pose.scale(FP_AXE, FP_AXE, FP_AXE);
        mc.getItemRenderer().renderStatic(mc.player, e.getItemStack(), net.minecraft.world.item.ItemDisplayContext.NONE, false, pose,
                e.getMultiBufferSource(), mc.level, e.getPackedLight(), net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
        // руки, що тримають руків'я (гра сама руку з предметом не малює — сокира «висіла б у повітрі»)
        if (!mc.player.isInvisible()) {
            drawArm(pose, e.getMultiBufferSource(), e.getPackedLight(), true, p, left);
            drawArm(pose, e.getMultiBufferSource(), e.getPackedLight(), false, p, left);
        }
        pose.popPose();
    }

    /** Де сокира від першої особи: місце середини картинки, поворот, наскільки видно руки (0…1) */
    record Fp(Vector3f at, Quaternionf rot, float arms, Quaternionf body) {
        Fp(Vector3f at, Quaternionf rot, float arms) {
            this(at, rot, arms, new Quaternionf());
        }

        /** Уся разом — сокира, руки й плечі — повернута довкола ока */
        Fp turned(Quaternionf q) {
            return new Fp(q.transform(new Vector3f(at)), q.mul(rot, new Quaternionf()), arms, q.mul(body, new Quaternionf()));
        }

        /** Те саме в дзеркалі — для лівої руки; сокира однакова з обох боків, тож лишається собою */
        Fp mirrored() {
            Vector3f x = rot.transform(new Vector3f(1, 0, 0)), y = rot.transform(new Vector3f(0, 1, 0));
            x.x = -x.x;
            y.x = -y.x;
            return new Fp(new Vector3f(-at.x, at.y, at.z), new Quaternionf().setFromNormalized(new org.joml.Matrix3f(x, y, new Vector3f(x).cross(y))), arms,
                    new Quaternionf(body.x, -body.y, -body.z, body.w));
        }

        /** Точка сокири: along — уздовж руків'я, out — до вістря (пікс. картинки від середини) */
        Vector3f point(float[] px) {
            float k = FP_AXE / 16F * Mth.SQRT_OF_TWO / 2;
            return rot.transform(new Vector3f((px[0] - px[1]) * k, (px[0] + px[1]) * k, 0)).add(at);
        }

        Vector3f handle() {
            return rot.transform(new Vector3f(1, 1, 0).normalize());
        }

        /** Сокира, у якої точка px — у місці where, руків'я дивиться вздовж dir, вістря — до edge */
        static Fp of(float[] px, Vector3f where, Vector3f dir, Vector3f edge) {
            Vector3f d = new Vector3f(dir).normalize();
            Vector3f b = new Vector3f(edge).sub(new Vector3f(d).mul(edge.dot(d))).normalize();
            Vector3f x = new Vector3f(d).sub(b).normalize(), y = new Vector3f(d).add(b).normalize();
            Fp f = new Fp(new Vector3f(), new Quaternionf().setFromNormalized(new org.joml.Matrix3f(x, y, new Vector3f(x).cross(y))), 1);
            f.at.set(new Vector3f(where).sub(f.point(px)));
            return f;
        }

        /** Між a і b: права рука — рівно (з дугою вперед), сокира обертається довкола неї */
        static Fp mix(Fp a, Fp b, float k, float arc) {
            Fp f = new Fp(new Vector3f(), new Quaternionf(a.rot).slerp(b.rot, k), Mth.lerp(k, a.arms, b.arms),
                    new Quaternionf(a.body).slerp(b.body, k));
            Vector3f hand = a.point(FP_HAND_R).lerp(b.point(FP_HAND_R), k).add(0, 0, -arc * 4 * k * (1 - k));
            f.at.set(hand.sub(f.point(FP_HAND_R)));
            return f;
        }

        /** Як гра тримає сокиру завжди (перша особа, `item/handheld`) — щоб замах починався без стрибка */
        static Fp idle() {
            return new Fp(new Vector3f(0.56F + 1.13F / 16, -0.52F + 3.2F / 16, -0.72F + 1.13F / 16),
                    new Quaternionf().rotationXYZ(0, -Mth.HALF_PI, 25 * Mth.DEG_TO_RAD), 0);
        }
    }

    private static Vector3f fpv(String name) {
        float[] v = FP.get(name);
        return new Vector3f(v[0], v[1], v[2]);
    }

    /** Напрям у світі (без повороту вбік) у просторі погляду: turn — ліворуч від погляду, down — донизу (градуси) */
    private static Vector3f worldDir(float turn, float down, float pitch) {
        return new Vector3f(0, 0, -1).rotateX(-down * Mth.DEG_TO_RAD).rotateY(turn * Mth.DEG_TO_RAD).rotateX(pitch * Mth.DEG_TO_RAD);
    }

    private static boolean isTree(PlayerAnim k) { return k == PlayerAnim.CHOP_TREE_CHARGE || k == PlayerAnim.CHOP_TREE_STRIKE; }

    private static boolean isHigh(PlayerAnim k) { return k == PlayerAnim.CHOP_HIGH_CHARGE || k == PlayerAnim.CHOP_HIGH_STRIKE; }

    private static Fp raised(PlayerAnim style, float turn) {
        if (isHigh(style)) return Fp.of(FP_HAND_R, fpv("highup"), fpv("updir"), new Vector3f(0, 0.8F, -0.55F));
        if (isTree(style)) return Fp.of(FP_HAND_R, fpv("treeup"), fpv("treeupdir"), new Vector3f(0.6F, 0.2F, -1));
        float t = turn * FP.get("log")[1] * Mth.DEG_TO_RAD;
        return Fp.of(FP_HAND_R, fpv("up"), fpv("updir").rotateY(t), new Vector3f(0, 0.8F, -0.55F).rotateY(t));
    }

    /** Мить удару: вістря в прицілі, лезо точно в площині розрубу (вона прямовисна й іде вздовж лінії), руків'я — вздовж лінії */
    private static Fp hit(PlayerAnim style, float turn, float pitch) {
        // над головою: руків'я майже сторч, лезо вперед, уздовж стовбура
        if (isHigh(style)) return Fp.of(FP_SUNK, fpv("contact"), worldDir(0, -HIGH_HANDLE_DEG, pitch), worldDir(0, 0, pitch));
        if (isTree(style)) {
            float[] v = FP.get("tree");
            Vector3f d = worldDir(v[0], v[1], pitch), b = worldDir(v[0] + 90, 0, pitch).rotateAxis(v[2] * Mth.DEG_TO_RAD, d.x, d.y, d.z);
            return Fp.of(FP_SUNK, fpv("contact"), d, b);
        }
        return Fp.of(FP_EDGE, fpv("contact"), worldDir(turn, FP.get("log")[0], pitch), worldDir(0, 90, pitch));
    }

    private static Fp firstPerson(Track tr, double t, float pitch, float yaw, float pt) {
        double e = strikeTime(Minecraft.getInstance().player.getId(), tr, t);
        PlayerAnim style = tr.chop;
        boolean tree = isTree(style), high = isHigh(style);
        float turn = tree || high ? 0 : lineTurn(tr, yaw);
        Fp from = tr.fpStart == null ? Fp.idle() : tr.fpStart;
        return switch (tr.kind) {
            case CHOP_LOG_CHARGE, CHOP_TREE_CHARGE, CHOP_HIGH_CHARGE -> {
                float k = (float) (chargeT(e) / CHOP_RAISED);
                yield Fp.mix(from, raised(style, turn), k * (2 - k), 0);
            }
            case CHOP_LOG_STRIKE, CHOP_TREE_STRIKE, CHOP_HIGH_STRIKE -> {
                float k = (float) Math.min(1, e / STRIKE_SECONDS);
                float pull = !tree ? 0 : (float) Mth.clamp((e - STRIKE_SECONDS - FP_PULL_FROM) / Math.max(0.05, strikeAfter(tr.kind) - FP_PULL_FROM), 0, 1);
                var me = Minecraft.getInstance().player;
                Fp in = tree || high ? inCut(style, pitch, yaw, me.getEyePosition(pt), tr.left) : hit(style, turn, pitch);
                Fp f = Fp.mix(from, in, k * k, FP.get("log")[2]);
                Stuck s = tree ? STUCK.get(me.getId()) : null;
                if (s != null && k >= 1) yield lodged(s, f, t, pitch, yaw);
                if (tr.fpFree != null) {                       // вирвав: сокира вилітає зі стовбура назад
                    float u = (float) Mth.clamp((t - FREED.getOrDefault(me.getId(), t)) / FREE_TIME, 0, 1);
                    yield Fp.mix(tr.fpFree, Fp.mix(in, raised(style, 0), FREE_PULL, 0), 1 - (1 - u) * (1 - u) * (1 - u), 0);
                }
                yield pull <= 0 ? f : Fp.mix(f, raised(style, 0), FP_PULL * pull * pull * (3 - 2 * pull), 0);
            }
            case NONE -> {
                float k = (float) Math.min(1, e / tr.changeDur);
                yield k >= 1 ? null : Fp.mix(from, Fp.idle(), k * k * (3 - 2 * k), 0);
            }
            default -> null;
        };
    }

    /** Рука від плеча до руків'я: кулак — точно на ньому, руків'я проходить крізь кулак */
    private static void drawArm(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf, int light,
                                boolean right, Fp p, boolean left) {
        // left — сокира в лівій: рахуємо, ніби в правій, і перевертаємо
        Vector3f fist = p.point(right ? FP_HAND_R : FP_HAND_L), shoulder = fpv("shoulder");
        if (left) fist.x = -fist.x;
        if (!right) shoulder.x = Mth.clampedLerp(-shoulder.x, FP_LEFT_IN, (fist.x - FP_LEFT_FROM) / (FP_LEFT_AT - FP_LEFT_FROM));   // замах праворуч — тулуб повертається, ліве плече за руками
        float in = Math.min(1, p.arms * FP_ARMS_IN);
        if (left) shoulder.x = -shoulder.x;
        p.body.transform(shoulder);
        fist.x = left ? -fist.x : fist.x;
        fist.lerp(new Vector3f(shoulder.x, -1.1F, -0.4F), 1 - in);
        arm(pose, buf, light, right != left, fist, shoulder, p.handle());
    }

    /** Рука від першої особи: від плеча до кулака; h — напрям того, що кулак тримає (руків'я, колода) */
    static void arm(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf, int light,
                    boolean right, Vector3f fist, Vector3f shoulder, Vector3f h) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer r)) return;
        Vector3f y = new Vector3f(fist).sub(shoulder).normalize();
        Vector3f z = new Vector3f(h).sub(new Vector3f(y).mul(h.dot(y)));
        if (z.lengthSquared() < 1.0E-4F) z.set(0, 1, 0).sub(new Vector3f(y).mul(y.y));
        z.normalize();
        pose.pushPose();
        pose.translate(fist.x, fist.y, fist.z);
        pose.mulPose(new Quaternionf().setFromNormalized(new org.joml.Matrix3f(new Vector3f(y).cross(z), y, z)));
        pose.scale(FP_ARM, FP_ARM, FP_ARM);
        float middle = "slim".equals(mc.player.getModelName()) ? 0.5F : 1F;          // середина руки (пікс. від плеча вбік)
        pose.translate((right ? middle : -middle) / 16F, -8F / 16F, 0);             // кулак — за 2 пікс. від кінця руки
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
            float a = (tr.left ? -to : to) % 180;                        // лінія однакова з обох боків
            if (a < FP_TURN_LEFT) a += 180;
            if (a >= 180 + FP_TURN_LEFT) a -= 180;
            tr.turn += (a - tr.turn) * (1 - (float) Math.exp(-dt / FP_TURN_TIME));
        } else if (tr.kind == PlayerAnim.NONE) tr.turn = 0;
        return tr.turn;
    }

    private static boolean drawingHand;
    private static int handPiece;                      // який шматок руки малюється (0 — кисть)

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

    /** Налагодження (anim_debug.txt): «fp:0.8» замах, «fp:-0.5» посеред удару, «fpt:…» — стовбур; «fpturn 90», «fpv НАЗВА x y z» */
    private static Fp debugFirstPerson(float pitch) {
        if (!"file".equals(DEBUG_CLIP)) return null;
        try {
            String[] lines = java.nio.file.Files.readString(java.nio.file.Path.of("anim_debug.txt")).trim().split("\n");
            if (!lines[0].startsWith("fp:") && !lines[0].startsWith("fpt:") && !lines[0].startsWith("fph:")) return null;
            PlayerAnim tree = lines[0].startsWith("fpt:") ? PlayerAnim.CHOP_TREE_CHARGE : lines[0].startsWith("fph:") ? PlayerAnim.CHOP_HIGH_CHARGE : PlayerAnim.CHOP_LOG_CHARGE;
            float v = Float.parseFloat(lines[0].substring(lines[0].indexOf(':') + 1).trim()), turn = 0;
            for (String l : lines) {
                String[] a = l.trim().split(" ");
                if (a[0].equals("fpturn")) turn = Float.parseFloat(a[1]);
                if (a[0].equals("fpv")) FP.put(a[1], new float[]{ Float.parseFloat(a[2]), Float.parseFloat(a[3]), Float.parseFloat(a[4]) });
            }
            return v >= 0 ? Fp.mix(Fp.idle(), raised(tree, turn), v, 0) : Fp.mix(raised(tree, turn), hit(tree, turn, pitch), -v, FP.get("log")[2]);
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
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!mc.options.getCameraType().isFirstPerson()) { SandingScreen.sideView(e); return; }
        Track tr = TRACKS.get(mc.player.getId());
        float drop = tr == null ? 0 : sitDrop(tr, now((float) e.getPartialTick()));
        if (drop <= 0) return;
        Camera cam = e.getCamera();
        moveCamera(cam, cam.getPosition().add(0, -drop, 0));
    }

    static void moveCamera(Camera cam, Vec3 to) {
        try {
            if (setPosition == null) setPosition = ObfuscationReflectionHelper.findMethod(Camera.class, "m_90584_", double.class, double.class, double.class);
            setPosition.invoke(cam, to.x, to.y, to.z);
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
