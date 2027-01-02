package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.ThinIce;
import com.gigongibus.hungrycows.fell.Felling;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * ФІЗИКА ТВЕРДИХ ТІЛ (Fij, 20.11: «реальна фізика дерева, що падає, і шматків, які відрубуєш»). У Майнкрафті такої немає — своя.
 * Кожне тіло (`WoodBodyEntity`) — бруски, що падають під вагою, б'ються об блоки й одне об одне, ковзають і зупиняються тертям,
 * перекидаються через край, підскакують від сильного удару. Удар — розрахунок поштовхів у точках дотику (як у справжніх
 * фізичних рушіях: кілька проходів, тертя Кулона, пружність). Важке й швидке ламає паркани, скло, дошки (не землю й камінь);
 * дерево ламається на стиках, коли згин від удару більший за міцність (гілки навскіс — слабші). Листя м'яке: тримає трохи,
 * під вагою чи від сильного удару ламається. Кого зачепило — б'є (швидкість × вага); кого штовхнуло — відкидає, гравець і моби
 * самі штовхають легкі шматки. Тіло, що лежить нерухомо, «засинає» (не рахується); удар, зламана опора — прокидається.
 */
public final class PhysicsWorld {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double GRAVITY = 15;          // бл./с² (Fij 21.11 «важче»: було 12; справжнє 9,8 — у грі так тягнеться)
    public static final double LOG_MASS = 1.0;        // колода «під яку все підібрано» — свіжий дуб, 1000 кг; справжня вага — `weight/WoodWeight` (Fij, 28.12)
    public static final double LEAF_MASS = 0.06;      // листок
    public static final int MIN_SUBSTEPS = 4, MAX_SUBSTEPS = 20;
    public static final double MAX_MOVE = 0.15;       // жодна точка не зсувається більше за підкрок (не проскакує крізь блок)
    public static final int ITERATIONS = 10;          // проходи розрахунку ударів
    public static final double FRICTION = 0.6;        // дерево по землі
    public static final double LEAF_FRICTION = 0.9;   // крона чіпляється
    public static final double RESTITUTION = 0.1;     // пружність удару (дерево ледь відскакує; Fij «відскакує» — було 0,18) …
    public static final double RESTITUTION_FROM = 3;  // … лише від удару швидше 3 бл./с (було 1,5)
    // Fij (21.11): «дерево падає на інше — з шансом 50% теж повалить»; «ламає дерев'яні блоки, але не всі разом — один-два»
    public static double KNOCK_CHANCE = 0.5;          // удар стовбура об стоячий стовбур — валить з таким шансом (раз на дерево; тест ставить 1)
    public static final double KNOCK_SPEED = 2.0;     // … якщо вдарило швидше 2 бл./с …
    public static final double KNOCK_MASS = 3;        // … і саме важке (дерево, не шматок) …
    public static final double KNOCK_MASS_RATIO = 0.5;// … і не легше за половину колод того дерева (мала ялина велику не валить)
    public static final double WOOD_BREAK_SPEED = 1.2;// дерев'яний блок ламає удар швидше 1,2 бл./с …
    public static final double WOOD_BREAK_MASS = 2;   // … тіла від 2 колод …
    public static final int WOOD_BREAK_MAX = 2;       // … не більше 2 блоків …
    public static final int WOOD_BREAK_WINDOW = 10;   // … за пів секунди
    public static final double WOOD_BREAK_KEEP = 0.4; // зламав — утрачає 40% швидкості в точці удару
    public static final double BAUMGARTE = 0.2;       // як швидко виштовхує з блока (частка за підкрок)
    public static final double SLOP = 0.005;          // таке занурення не виправляється (не тремтить)
    public static final double MAX_BIAS = 3.0;        // виштовхує з блока не швидше 3 бл./с (1,2 пробували — ялина застрягала стоячи)
    public static final double LANDED_BIAS = 1.0;     // тіло, що вже вдарилось об землю, виштовхує не швидше 1 бл./с і не відскакує
                                                      // (Fij, 21.11: «падає на щось, облягає — і тоді відскакує»)
    public static final double LANDED_DEEP = 0.15;    // … хіба що застрягло глибше 0,15 бл. — тоді як завжди (інакше ялина зависала навскіс)
    public static final double AIR_DRAG = 0.02;       // опір повітря (за с)
    // ВОДА (Fij, 21.11: «дерево на воді не повинно тонути й лишатися завжди фізичним»)
    public static final double LEAF_DENSITY = 0.65;   // листя легше за воду; деревина — за породою й вологою (`WoodWeight`)
    public static final double WATER_DRAG = 2.5;      // опір води (за с, × частка в воді) — колода гойдається й швидко вгамовується
    public static final double WATER_SPIN_DRAG = 1.5; // і обертання у воді гасне
    public static final double CURRENT = 1.2;         // течія несе зі швидкістю до 1,2 бл./с
    public static final double LEAF_DRAG = 0.5;       // крона гальмує в повітрі: × частка маси листя (Fij «важче»: було 1,2)
    public static final double LEAF_R = 0.3;          // листок торкається землі нижче свого центру
    public static final double LEAF_HOLD = 1.5;       // листок тримає не більше такої сили (сам важить ~0,7; крона не тримає стовбур) …
    public static final double LEAF_CRUSH = 0.35;     // … втиснутий глибше — розчавлено
    public static final double LEAF_BRAKE = 0.985;    // кожен листок чужої крони, крізь який пройшла, гальмує колоду на 1,5%
    public static final double LEAF_SPEED = 2;        // повільніше (бл./с) крону дерева, що стоїть, не ламає (Fij, 1.01)
    public static final float LEAF_BY_LEAF = 0.35F;   // чуже листя від гілля, що летить: з таким шансом
    public static final int LEAF_CHECKS = 60;         // нових листків за тік на тіло
    public static final float LEAF_DROP = 0.5F;       // з нього падає (саджанець, палиця, яблуко) — через раз
    public static final double LEAF_SNAP = 6.0;       // удар листком швидше 6 бл./с — ламається
    public static final double BREAK_BASE = 1.5;     // Fij «сильніше б'є» (було 2);        // зламати блок коштує енергії удару: 2 + 6 × міцність (паркан 14, скло 4) …
    public static final double BREAK_PER_HARDNESS = 4;  // (було 6)  // … (енергія = ½ × маса, що «припадає» на точку удару × швидкість²)
    public static final double JOINT_CHECK = 1.5;     // згин на стиках рахується лише від поштовху сильніше за цей
    public static final double JOINT_STRENGTH = 6000; // міцність стику колод гранню (згин; Fij «баг»: стовбур розпадався на окремі колоди — було 2200) …
    public static final double JOINT_WEAK = 0.35;     // … навскіс (гілка) — частка від неї
    public static final double HINGE_FREE = 1.3;      // поки на шарнірі — частини ближче до пня не б'ються об землю
    public static final double RIM_DEEP = 0.15;       // верхнє ребро блока тримає брусок, що влажений на нього не глибше (бл.)
    public static final double RIM_TOUCH = 0.003;     // запас, щоб ребро рівно під гранню бруска теж рахувалось (бл.)
    public static final double BALANCE_DOWN = 0.03;   // чи не перехилиться: опору шукає на стільки нижче, ніж лежить
    public static final double DEEP_FROM = 0.03, DEEP_LEFT = 0.02;   // блок зайшов у брусок ребром глибше — виштовхує, поки не лишиться стільки
    public static final double THIN = 0.6;            // тонші блоки (паркан, шибка) ловляться ще й своїми кутами
    public static final double KICK_MAX = Math.toRadians(30);   // далі 30° зарубка вже не «штовхає» (було 15 — крона, що тягне в інший бік, повертала дерево назад)
    public static final double STUMP_BIAS = 0.3;      // з власного пня низ стовбура виштовхує не швидше 0,3 бл./с (було 3 — дерево підстрибувало й хилилось назад; Fij, 26.12)
    public static final double CROWN_FROM = 0.35;     // нахилене більше ніж на ~70° і торкнулось землі — крона гасить …
    public static final double CROWN_ROLL = 12;       // … перекид через себе (частка за с) …
    public static final double CROWN_YAW = 12;        // … і розворот на землі
    // ВАГА (Fij, 1.01: «іноді вони надто дивно котяться»): на пологому схилі дерево з кроною котилось, як валик, на повний оберт
    public static final double ROLL_CROWN = 3;       // гілки впираються в землю: стільки рад/с² кочення вони гасять …
    public static final double ROLL_CROWN_FULL = 0.12;// … якщо листя — 12% ваги й більше; обдерта крона — менше
    public static final double ROLL_CROWN_DRAG = 12;   // і ще таку частку кочення за секунду
    public static final double HEAVY_RISE = 0.5;      // падаюче дерево, вдарившись об горб, не підлітає: угору не швидше 0,5 бл./с (велетень підскакував на 0,9 бл.) …
    public static final double HEAVY_BACK = 0.5;      // … і верхівка не відскакує назад швидше 0,5 рад/с
    public static final double ROLL_LOG_DRAG = 1.2;   // голий стовбур вминає землю: котиться, але важко й недовго (частка за секунду)
    public static final double HINGE_FREE_GIANT = 2.4; // … у велетня пень 2×2: інші його колоди теж (пень сам виштовхував дерево на 7° за чверть секунди)
    // зруб відкривається (скільки це триває — `Felling.OPEN_*`)
    public static final double OPEN_POW = 2.2;         // спершу ледь-ледь, під кінець швидше
    public static final double OPEN_STILL = 0.45, OPEN_JERK = 0.9, OPEN_FADE = 0.12;   // між тріском майже стоїть; тріснуло волокно — ривок, гасне за 0,12 с
    public static final double CRACKS_FROM = 2, CRACKS_TO = 12;        // скільки волокон рветься за секунду: спершу 2, під кінець 12
    public static final double HINGE_HIT_FROM = Math.toRadians(20);   // нахилене далі 20° і вдарилось стовбуром — волокна рвуться
    public static final int HINGE_STUCK_TICKS = 60;  // дерево сперлося на щось і не хилиться (3 с) — волокна рвуться під вагою
    public static final int HINGE_MAX_TICKS = 300;   // за 15 с — однаково
    public static final double SLEEP_V = 0.08, SLEEP_W = 0.1;   // повільніше — «майже стоїть»
    public static final int SLEEP_TICKS = 15;         // стільки тіків майже стоїть — засинає
    public static final double ROLL_SMALL_DRAG = 5;   // відрубане грані має рівні, не кругле: котиться ще важче (Fij, 1.01: «і з малими»)
    public static final int CALM_TICKS = 20;          // дрижить на місці (гілки під вагою), а насправді за 1 с не зсунулось …
    public static final double CALM_MOVE = 0.1, CALM_TURN = 0.02;      // … ні на 0,1 бл., ні на ~1° — теж лягло
    public static final double WAKE_V = 0.25, WAKE_W = 0.3;  // будить сплячу, лише якщо рухається швидше (бл./с, рад/с)
    public static final int LEAF_SUPPORT_POINTS = 2;  // спить на власному листі, якщо листя торкається опори хоч у 2 точках
    public static final double TOUCH_NEAR = 0.1;      // «торкається» блока: ближче стількох бл.
    public static final int SUPPORT_CHECK = 10;       // сплячі раз на 0,5 с перевіряють, чи є опора
    public static final double HIT_MIN = 2.0;         // (Fij «сильніше б'є»: було 2,5)         // повільніше — не б'є
    public static final double HIT_PER_SPEED = 1.8;   // (було 1,1)   // шкода: 1,1 × швидкість × √(вага/5) …
    public static final double HIT_MAX = 40;
    public static final double LEAF_HIT = 0.2;        // листя б'є слабше
    public static final int HIT_COOLDOWN = 10;        // ту саму істоту — не частіше раз на 0,5 с
    public static final double ENTITY_DENSITY = 0.1;  // (Fij «важче штовхнути»: було 0,17) // маса істоти: об'єм рамки × 0,17 (гравець ≈ 0,11 колоди)
    public static final double PUSHABLE_MASS = 0.6;   // легші тіла (шматки до ~половинки) істота штовхає ногою; колоду й дерево — ні (Fij «важче»: було 1,5)
    public static final double THUD_SPEED = 3.0;      // удар швидше — гупає (звук, пил)
    public static boolean DEBUG_SKIP = false;   // налагодження: чому тіло не рахується (далеко від гравців), коли світ фізики забуто
    public static final double ACTIVE_RANGE = 96;     // далі від усіх гравців — не рахується (спить)
    public static final int MAX_BODIES = 300;         // більше — найстаріші сплячі стають блоками
    public static final int MAX_LAID = 800;           // розкладених руками шматків — стільки (далі найстаріший стає купою)
    public static final double FIRM_TOUCH = 0.03;     // щойно покладений: опора не далі стількох блоків під низом

    public static boolean DEBUG = false, DEBUG_BREAK = false, DEBUG_WAKE = false;
    private static final Map<ServerLevel, PhysicsWorld> ALL = new WeakHashMap<>();
    /** Світ закрився — забути його (інакше старий світ лишається в пам'яті; ModForgeEvents.onLevelUnload) */
    public static void forget(net.minecraft.world.level.Level level) {
        PhysicsWorld w = ALL.remove(level);
        if (DEBUG_SKIP && w != null) com.mojang.logging.LogUtils.getLogger().info("[фізика] ЗАБУТО світ {} (тіл {})", level.dimension().location(), w.bodies.size(), new Throwable());
    }
    /** Чи є фізичний світ для цього світу (для тесту) */
    public static boolean exists(net.minecraft.world.level.Level level) { return ALL.containsKey(level); }

    /** Для тесту: чи веде фізика це тіло */
    public static boolean tracks(WoodBodyEntity e) {
        PhysicsWorld w = ALL.get(e.level());
        return w != null && w.bodies.contains(e);
    }

    public static PhysicsWorld of(ServerLevel level) {
        return ALL.computeIfAbsent(level, l -> {
            if (DEBUG_SKIP) com.mojang.logging.LogUtils.getLogger().info("[фізика] НОВИЙ світ {}", l.dimension().location());
            return new PhysicsWorld(l);
        });
    }

    final ServerLevel level;
    final List<WoodBodyEntity> bodies = new ArrayList<>();
    private final Map<Long, AABB[]> shapes = new HashMap<>();
    private final Map<Long, UUID> lastHitter = new HashMap<>();

    private PhysicsWorld(ServerLevel level) {
        this.level = level;
    }

    public void add(WoodBodyEntity e) {
        if (!bodies.contains(e)) bodies.add(e);
    }

    public void remove(WoodBodyEntity e) {
        bodies.remove(e);
    }

    public List<WoodBodyEntity> bodies() {
        return bodies;
    }

    /** Розбудити тіла, що торкаються місця pos (зламали опору) */
    public void wakeNear(BlockPos pos) {
        AABB box = new AABB(pos).inflate(1.1);
        for (WoodBodyEntity e : bodies) if (e.getBoundingBox().intersects(box) && (!e.frozen || touches(e, new AABB(pos).inflate(TOUCH_NEAR)))) e.body.asleep = false;
    }

    /** Опора поруч змінилась не від гравця (поршень, вогонь, вода, інший мод) — застигле дерево прокидається */
    public void changedNear(BlockPos pos) {
        AABB box = new AABB(pos).inflate(TOUCH_NEAR);
        for (WoodBodyEntity e : bodies) if (e.frozen && e.body.asleep && e.getBoundingBox().intersects(box) && touches(e, box)) e.body.asleep = false;
    }

    /** Це тіло зрушило чи зникло — застиглі, що на нього спирались, перевіряють опору */
    void recheck(WoodBodyEntity from) {
        AABB box = from.getBoundingBox().inflate(TOUCH_NEAR);
        for (WoodBodyEntity e : bodies) if (e != from && e.frozen && e.getBoundingBox().intersects(box)) e.check = true;
    }

    private static boolean touches(WoodBodyEntity e, AABB box) {
        for (Part p : e.body.hard()) if (!p.gone && BodyCollision.overlaps(box, e, p, 0)) return true;
        return false;
    }

    // ---------- блоки світу ----------

    private AABB[] shapes(int x, int y, int z) {
        long k = BlockPos.asLong(x, y, z);
        AABB[] s = shapes.get(k);
        if (s != null) return s;
        BlockPos p = new BlockPos(x, y, z);
        BlockState st = level.getBlockState(p);
        // листя (крона іншого дерева) для колод — не тверде: колода крізь нього ламає (Fij, 21.11: «падає на інше дерево — не
        // ламає листя, а відскакує доволі високо»); ламає `crushPlants`
        var shape = st.is(BlockTags.LEAVES) ? net.minecraft.world.phys.shapes.Shapes.empty() : st.getCollisionShape(level, p);
        s = shape.isEmpty() ? new AABB[0] : shape.toAabbs().stream().map(b -> b.move(p)).toArray(AABB[]::new);
        shapes.put(k, s);
        return s;
    }

    /** Тверде тут чи це верх паркана, що стоїть блоком нижче (паркан для зіткнень заввишки 1,5) */
    private boolean solidTall(double x, double y, double z) {
        if (solidAt(x, y, z)) return true;
        for (AABB b : shapes((int) Math.floor(x), (int) Math.floor(y) - 1, (int) Math.floor(z))) if (b.contains(x, y, z)) return true;
        return false;
    }

    private boolean solidAt(double x, double y, double z) {
        for (AABB b : shapes((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)))
            if (x > b.minX && x < b.maxX && y > b.minY && y < b.maxY && z > b.minZ && z < b.maxZ) return true;
        return false;
    }

    /** Чи вільно тілу e стати так (початок pos, поворот q): точки всередині твердих частин не в блоках і не в інших тілах */
    public boolean fits(WoodBodyEntity e, Vector3d pos, org.joml.Quaterniondc q, double margin, double step) {
        return fits(e, pos, q, margin, step, true);
    }

    /** Те саме, але лише проти інших тіл (блоки не рахуються) */
    boolean freeOfBodies(WoodBodyEntity e, Vector3d pos, org.joml.Quaterniondc q, double margin, double step) {
        return fits(e, pos, q, margin, step, false);
    }

    /** Форми блоків перечитати (блок щойно змінили між кроками фізики) */
    void freshShapes() {
        shapes.clear();
    }

    /**
     * Чи не перекинеться тіло звідси: під ним є опора з усіх боків від середини ваги (Fij, 27.12: «штовхаєш дерево з обриву — висить»).
     * Дотики шукає трохи нижче, ніж лежить: спокійне тіло торкається землі лише краплю.
     */
    boolean balanced(RigidBody b) {
        if (b.inWater || b.hinged) return true;
        b.pos.y -= BALANCE_DOWN;
        b.updateWorld();
        List<Contact> cs = new ArrayList<>();
        worldContacts(b, cs, true);
        for (WoodBodyEntity o : bodies) if (o.body != b && o.body.mass > 0 && close(b, o.body, 0.1)) { bodyContacts(b, o.body, cs); rested(o.body, b, cs); }
        Vector3d c = b.comWorld(new Vector3d());
        b.pos.y += BALANCE_DOWN;
        b.updateWorld();
        double[] dir = cs.stream().filter(k -> k.n.y > 0.3).mapToDouble(k -> {
            double x = k.p.x - c.x, z = k.p.z - c.z;
            return x * x + z * z < 1e-4 ? 100 : Math.atan2(z, x);
        }).sorted().toArray();
        if (dir.length == 0) return false;
        if (dir[dir.length - 1] == 100) return true;                   // опора просто під серединою
        double gap = dir[0] + 2 * Math.PI - dir[dir.length - 1];
        for (int i = 1; i < dir.length; i++) gap = Math.max(gap, dir[i] - dir[i - 1]);
        return gap < Math.PI * 1.01;                                   // є пів кола без жодної опори — перехилиться туди
    }

    /** Точки сусіда o, що втиснулись у тіло b знизу, — теж опора для b (напрям — навпаки) */
    private void rested(RigidBody o, RigidBody b, List<Contact> out) {
        List<Contact> l = new ArrayList<>();
        bodyContacts(o, b, l);
        for (Contact c : l) { c.n.negate(); out.add(c); }
    }

    /** Наскільки глибоко тіло сидить у блоках (бл.; для тестів і перед тим, як застигнути): {глибина, напрям виходу x, y, z} */
    public double[] sunk(WoodBodyEntity e) {
        double[] worst = new double[4];
        for (Part p : e.body.hard()) {
            if (p.gone || p.leaf) continue;
            Vector3d c = e.body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
            double r = Math.sqrt(p.hx * p.hx + p.hy * p.hy + p.hz * p.hz);
            for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(c.x - r, c.y - r, c.z - r), BlockPos.containing(c.x + r, c.y + r, c.z + r)))
                if (!level.getBlockState(q).is(Felling.FELLING_CUT.get()))              // зрубані краї пня й стовбура заходять один в одного
                for (AABB s : shapes(q.getX(), q.getY(), q.getZ())) {
                    double[] d = BodyCollision.depth(s, e.body, p);
                    if (d != null && d[0] > worst[0]) worst = d;
                }
        }
        return worst;
    }

    /** Чи лежить тіло з одного бруска надійно: опора під низом є з усіх боків від середини */
    boolean standsFirm(WoodBodyEntity e) {
        RigidBody b = e.body;
        Part p = b.parts.get(0);
        int up = 0;
        for (int i = 1; i < 3; i++) if (Math.abs(b.rot.get(i, 1)) > Math.abs(b.rot.get(up, 1))) up = i;
        if (Math.abs(b.rot.get(up, 1)) < 0.99) return false;
        double down = b.rot.get(up, 1) > 0 ? -1 : 1;
        int u = (up + 1) % 3, v = (up + 2) % 3;
        boolean[] side = new boolean[8];
        Vector3d t = new Vector3d(), l = new Vector3d();
        for (int i = -3; i <= 3; i++) for (int j = -3; j <= 3; j++) {
            l.set(p.c);
            l.setComponent(up, p.c(up) + down * (p.h(up) + FIRM_TOUCH));
            l.setComponent(u, p.c(u) + i / 3.0 * (p.h(u) - 0.01));
            l.setComponent(v, p.c(v) + j / 3.0 * (p.h(v) - 0.01));
            b.toWorld(l.x, l.y, l.z, t);
            boolean hold = solidAt(t.x, t.y, t.z);
            for (WoodBodyEntity o : bodies) {
                if (hold) break;
                if (o == e || o.left() || o.body.comWorld(new Vector3d()).distance(t) > o.body.radius + 0.1) continue;
                o.body.toLocal(t, l);
                for (Part op : o.body.hard()) if (!op.gone && !op.leaf && op.contains(l.x, l.y, l.z, 0)) { hold = true; break; }
            }
            if (hold) for (int d = 0; d < 8; d++) if (Math.cos(d * Math.PI / 4) * i + Math.sin(d * Math.PI / 4) * j > 0.3) side[d] = true;
        }
        for (boolean s : side) if (!s) return false;
        return true;
    }

    /** Поклали на траву, квіти чи тонкий сніг — примнув (`crushPlants` — лише для тіла, що летить) */
    void clearPlants(WoodBodyEntity e) {
        Part p = e.body.parts.get(0);
        Vector3d t = new Vector3d();
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) for (int k = -2; k <= 2; k++) {
            e.body.toWorld(p.c.x + i / 2.0 * p.hx * 0.95, p.c.y + j / 2.0 * p.hy * 0.95, p.c.z + k / 2.0 * p.hz * 0.95, t);
            BlockPos pos = BlockPos.containing(t.x, t.y, t.z);
            BlockState s = level.getBlockState(pos);
            if (!s.isAir() && s.getFluidState().isEmpty() && s.canBeReplaced()) level.destroyBlock(pos, true);
        }
    }

    private boolean fits(WoodBodyEntity e, Vector3d pos, org.joml.Quaterniondc q, double margin, double step, boolean blocks) {
        return stuck(e, pos, q, margin, step, blocks, 1) == 0;
    }

    /** Скільки точок тіла всередині блоків чи інших тіл, якби стояло так */
    int stuckPoints(WoodBodyEntity e, Vector3d pos, org.joml.Quaterniondc q, double margin, double step) {
        return stuck(e, pos, q, margin, step, true, Integer.MAX_VALUE);
    }

    private int stuck(WoodBodyEntity e, Vector3d pos, org.joml.Quaterniondc q, double margin, double step, boolean blocks, int enough) {
        int n = 0;
        List<WoodBodyEntity> near = new ArrayList<>();
        Vector3d cw = q.transform(new Vector3d(e.body.com)).add(pos), t = new Vector3d(), l = new Vector3d();
        for (WoodBodyEntity o : bodies) if (o != e && o.body.comWorld(new Vector3d()).distance(cw) < o.body.radius + e.body.radius) near.add(o);
        for (Part p : e.body.hard()) {
            if (p.gone || p.leaf) continue;
            int nx = (int) Math.ceil(2 * p.hx / step), ny = (int) Math.ceil(2 * p.hy / step), nz = (int) Math.ceil(2 * p.hz / step);
            double mx = p.hx - margin, my = p.hy - margin, mz = p.hz - margin;
            for (int i = 0; i <= nx; i++) for (int j = 0; j <= ny; j++) for (int k = 0; k <= nz; k++) {
                q.transform(t.set(p.c.x + mx * (2.0 * i / nx - 1), p.c.y + my * (2.0 * j / ny - 1), p.c.z + mz * (2.0 * k / nz - 1))).add(pos);
                if (blocks && solidAt(t.x, t.y, t.z)) { if (++n >= enough) return n; continue; }
                for (WoodBodyEntity o : near) {
                    o.body.toLocal(t, l);
                    for (Part op : o.body.hard()) if (!op.gone && !op.leaf && op.contains(l.x, l.y, l.z, -margin)) { if (++n >= enough) return n; break; }
                }
            }
        }
        return n;
    }

    /** Чим тіло вважає блок: −1 — не зламати (земля, камінь, руда, скрині, пень), інакше скільки енергії коштує зламати */
    double cost(BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        float hard = s.getDestroySpeed(level, pos);
        // Fij (21.11: «дерево має ламати речі, на які падає, не лише траву»): ламає все, на що вистачить удару (ліхтарі, ланцюги, ґрати,
        // скрині — з умістом, ліжка, таблички, стінки…), крім самої землі й природного каменю (на них лягає) та своїх пня й купи дров
        if (hard < 0 || s.is(Felling.FELLING_CUT.get()) || s.is(com.gigongibus.hungrycows.chop.Chopping.WOOD_PILE.get())) return -1;
        if (ground(s)) return -1;
        // Fij (24.12: «дивно, що ламаються мідні, цегляні й кам'яні блоки»): усе, що беруть кайлом (камінь, цегла, мідь, метал, бетон,
        // теракота…), дерево не ламає (велетень — ламає, `Crush`); крихке й висяче (ліхтар, ланцюг, сталактит, кристал, зілля) — ламає
        if (s.is(BlockTags.MINEABLE_WITH_PICKAXE) && !fragile(s.getBlock())) return -1;
        if (s.is(BlockTags.LOGS)) return -1;                  // інше дерево не ламає — зачіпається за нього
        return BREAK_BASE + BREAK_PER_HARDNESS * hard;
    }

    /** Земля й природний камінь: на них лягає будь-яке дерево */
    static boolean ground(BlockState s) {
        if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.FARMLAND)
                || s.is(Blocks.DIRT_PATH) || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE)) return true;
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER) || s.is(net.minecraftforge.common.Tags.Blocks.ORES)
                || s.is(Blocks.OBSIDIAN) || s.is(Blocks.CRYING_OBSIDIAN) || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.SANDSTONE)
                || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK);
    }

    private static boolean fragile(net.minecraft.world.level.block.Block b) {
        return b instanceof net.minecraft.world.level.block.LanternBlock || b instanceof net.minecraft.world.level.block.ChainBlock
                || b instanceof net.minecraft.world.level.block.PointedDripstoneBlock || b instanceof net.minecraft.world.level.block.AmethystClusterBlock
                || b instanceof net.minecraft.world.level.block.BrewingStandBlock;
    }

    /** Точка (світ) у блоці: куди виштовхувати (не крізь сусідній блок) і як глибоко; null — не в блоці */
    private double[] worldContact(Vector3d p) {
        int bx = (int) Math.floor(p.x), by = (int) Math.floor(p.y), bz = (int) Math.floor(p.z);
        for (AABB b : shapes(bx, by, bz)) {
            if (!(p.x > b.minX && p.x < b.maxX && p.y > b.minY && p.y < b.maxY && p.z > b.minZ && p.z < b.maxZ)) continue;
            double[] d = { b.maxX - p.x, p.x - b.minX, b.maxY - p.y, p.y - b.minY, b.maxZ - p.z, p.z - b.minZ };
            int[][] dir = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
            int best = -1;
            for (int i = 0; i < 6; i++) {
                double e = d[i] + 0.002;
                if (solidAt(p.x + dir[i][0] * e, p.y + dir[i][1] * e, p.z + dir[i][2] * e)) continue;   // там теж тверде
                if (best < 0 || d[i] < d[best]) best = i;
            }
            if (best < 0) best = 2;                                   // глибоко всередині — угору
            return new double[]{ dir[best][0], dir[best][1], dir[best][2], d[best], bx, by, bz };
        }
        return null;
    }

    // ---------- дотик ----------

    static final class Contact {
        RigidBody a, b;
        int pa = -1;
        final Vector3d p = new Vector3d(), n = new Vector3d();
        double depth;
        boolean leaf;
        BlockPos block;
        final Vector3d ra = new Vector3d(), rb = new Vector3d(), t1 = new Vector3d(), t2 = new Vector3d();
        double mn, mt1, mt2, bias, target, jn, jt1, jt2, vn0, mu, cap;
        boolean dead, stump;
    }

    // ---------- крок світу ----------

    private Crush crush;                             // коли велетень щось ламав
    private final Set<RigidBody> brokeThisTick = new HashSet<>();
    private final Map<RigidBody, Vector3d[]> ropes = new HashMap<>();
    private final Map<RigidBody, Vector3d[]> drags = new HashMap<>();     // тягне гравець: місце, швидкість, тертя
    private List<Tether.Link> tethers = List.of();

    public void tick() {
        if (!hitTimes.isEmpty() && level.getGameTime() % 1200 == 0) hitTimes.values().removeIf(t -> level.getGameTime() - t > HIT_COOLDOWN);
        shapes.clear();
        if (crush != null) crush.tick(this);
        bodies.removeIf(Entity::isRemoved);
        if (bodies.isEmpty()) return;
        SnowOnWood.tick(level, bodies);
        // лише справжні гравці (перевірка 20.12: несправжні гравці — інших модів чи тестів — «будили» облік відстані, і тіла
        // далеко від них застигали в повітрі, не засинали й не ставали блоками)
        List<? extends net.minecraft.world.entity.player.Player> real = level.players().stream()
                .filter(p -> !(p instanceof net.minecraftforge.common.util.FakePlayer)).toList();
        boolean noPlayers = real.isEmpty();
        long time = level.getGameTime();
        List<WoodBodyEntity> active = new ArrayList<>(), ice = new ArrayList<>();
        drags.clear();
        for (WoodBodyEntity e : new ArrayList<>(bodies)) {
            RigidBody b = e.body;
            if (b.dirty) b.recompute();
            if (b.mass <= 0) continue;
            if (e.frozen) {                                          // застигло — не рахується, поки щось не сталось
                if (b.asleep && !e.tied()) {
                    if (e.check) {
                        e.check = false;
                        if (!supported(b)) b.asleep = false;
                    }
                    if (b.asleep) { ice.add(e); continue; }
                }
                e.thaw();
                b.asleep = false;
            }
            if (!noPlayers && real.stream().noneMatch(p -> p.distanceToSqr(e) <= ACTIVE_RANGE * ACTIVE_RANGE)) {
                if (DEBUG_SKIP && e.tickCount % 200 == 0) com.mojang.logging.LogUtils.getLogger().info("[фізика] тіло {} пропущено: гравці {}", e.getId(),
                        real.stream().map(p -> p.getClass().getSimpleName() + " " + p.getName().getString()).toList());
                continue;
            }
            if (e.holder != null || e.easing()) {                    // гравець повертає руками — фізика не рухає (`Turning`)
                b.asleep = true;
                b.v.zero();
                b.w.zero();
                active.add(e);
                continue;
            }
            if (water(e) && (b.asleep && flowing(b))) b.asleep = false;          // течія несе — не спить
            if (b.asleep && (time + e.getId()) % SUPPORT_CHECK == 0 && !supported(b)) {
                b.asleep = false;
                if (DEBUG_WAKE) com.mojang.logging.LogUtils.getLogger().info("[фізика] тіло {} розбуджено: без опори", e.getId());
            }
            active.add(e);
        }
        if (active.isEmpty()) return;
        // застигле поруч із тілом, що рухається, — тверда опора для нього (і саме перевіряє, чи не висить)
        int moving = active.size();
        for (WoodBodyEntity f : ice) {
            for (int i = 0; i < moving; i++) {
                RigidBody a = active.get(i).body;
                if (a.asleep || !close(a, f.body, a.v.length() * 0.05 + 0.5)) continue;
                active.add(f);
                if ((time + f.getId()) % SUPPORT_CHECK == 0) f.check = true;
                break;
            }
        }
        for (int i = 0; i < moving; i++) {
            WoodBodyEntity e = active.get(i);
            if (e.dragger == null) continue;
            Vector3d[] d = Trunk.pull(level, e);
            if (d == null) continue;
            drags.put(e.body, d);
            if (Math.abs(d[2].x) >= 0.02) { e.body.asleep = false; e.body.still = 0; }
        }
        // скільки підкроків: жодна точка не зсувається більше MAX_MOVE
        double maxSpeed = 0;
        for (WoodBodyEntity e : active) {
            RigidBody b = e.body;
            double high = b.comWorld(new Vector3d()).y;
            b.peak = b.asleep || b.v.lengthSquared() < ThinIce.CALM * ThinIce.CALM && !b.hinged ? high : Math.max(b.peak, high);
            if (!b.asleep) maxSpeed = Math.max(maxSpeed, b.v.length() + b.w.length() * b.radius + GRAVITY * 0.05);
        }
        // нитки між колодами й до парканів (`Tether`)
        Map<WoodBodyEntity, List<WoodBodyEntity>> adj = new HashMap<>();
        Set<WoodBodyEntity> fenced = new HashSet<>();
        tethers = Tether.prepare(level, bodies, new HashSet<>(active), adj, fenced);
        // мотузки до коней (`Rope`): де кінь цього тіку; кінь тим повільніший, що важча вся купа пов'язаних колод
        ropes.clear();
        Map<net.minecraft.world.entity.animal.horse.AbstractHorse, Set<WoodBodyEntity>> pulled = new HashMap<>();
        Map<net.minecraft.world.entity.animal.horse.AbstractHorse, Boolean> pulledFenced = new HashMap<>();
        for (WoodBodyEntity e : active) {
            Vector3d to = Rope.anchor(level, e);
            if (to == null) continue;
            if (level.getEntity(e.ropeHorse) instanceof net.minecraft.world.entity.animal.horse.AbstractHorse horse) {
                boolean[] f = { false };
                pulled.computeIfAbsent(horse, k -> new HashSet<>()).addAll(Tether.group(e, adj, fenced, f));
                if (f[0]) pulledFenced.put(horse, true);
            }
            ropes.put(e.body, new Vector3d[]{ new Vector3d(e.ropeLocal), to, Rope.horseVelocity(level, e) });
            Vector3d knot = e.body.toWorld(e.ropeLocal.x, e.ropeLocal.y, e.ropeLocal.z, new Vector3d());
            if (knot.distance(to) > Rope.LENGTH) { e.body.asleep = false; e.body.still = 0; }
        }
        for (var en : pulled.entrySet()) {
            double m = 0;
            for (WoodBodyEntity e : en.getValue()) m += e.body.mass;
            Rope.slow(en.getKey(), pulledFenced.containsKey(en.getKey()) ? Rope.MAX_SLOW : Math.min(Rope.MAX_SLOW, m / (m + Rope.HORSE_PULL)));
        }
        int sub = (int) Math.max(MIN_SUBSTEPS, Math.min(MAX_SUBSTEPS, Math.ceil(maxSpeed * 0.05 / MAX_MOVE)));
        double dt = 0.05 / sub;
        brokeThisTick.clear();
        for (int s = 0; s < sub; s++) substep(active, dt);
        // повалені ударом дерева — після кроку (нові тіла не можна додавати посеред нього)
        for (Object[] k : knocks) {
            com.gigongibus.hungrycows.fell.TreeShape t = com.gigongibus.hungrycows.fell.TreeShape.scan(level, (BlockPos) k[0]);
            // мале дерево велике не валить: удар — від тіла, важчого за половину того дерева
            if (t != null && (double) k[2] >= t.logs.size() * LOG_MASS * KNOCK_MASS_RATIO) Felling.collapse(level, (BlockPos) k[0], (Vec3) k[1]);
        }
        knocks.clear();
        for (WoodBodyEntity e : active) {
            if (e.body.hinged) e.body.hingeTicks++;
            if (DEBUG && !e.body.asleep && e.body.mass > 3) {
                Vector3d up = e.body.rot.transform(new Vector3d(0, 1, 0));
                System.out.printf("[фізика] %d тіло %d: шарнір %s, нахил %.1f°, w %.2f (вздовж осі %.2f), v %.2f, підкроків %d%n", e.tickCount, e.getId(), e.body.hinged,
                        Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, up.y)))), e.body.w.length(), e.body.w.dot(e.body.axis), e.body.v.length(), sub);
            }
            if (e.frozen) {
                if (e.body.asleep) continue;
                e.thaw();
            }
            e.afterPhysics();
        }
        // розкладене руками рахується окремо: дрова гравця не вирівнюються через повалений поруч ліс
        for (boolean laid : new boolean[]{ false, true }) {
            if (bodies.size() <= MAX_BODIES || bodies.stream().filter(e -> e.laid == laid && (laid || !e.frozen)).count() <= (laid ? MAX_LAID : MAX_BODIES)) continue;
            WoodBodyEntity oldest = null;
            for (WoodBodyEntity e : bodies) if (e.laid == laid && (laid || !e.frozen) && e.dragger == null && e.body.asleep && e.holder == null && !e.body.inWater && !e.tethered && e.ropeHorse == null && (oldest == null || e.tickCount > oldest.tickCount)) oldest = e;
            if (oldest != null) oldest.toBlocks();
        }
    }

    /**
     * Скільки кожного бруска у воді й куди там тече вода (раз на тік). Повертає true, якщо тіло хоч трохи у воді.
     */
    boolean water(WoodBodyEntity e) {
        RigidBody b = e.body;
        boolean any = false;
        Vector3d c = new Vector3d();
        BlockPos.MutableBlockPos bp = new BlockPos.MutableBlockPos();
        for (Part p : b.parts) {
            p.wet = 0; p.flowX = 0; p.flowZ = 0;
            if (p.gone) continue;
            b.toWorld(p.c.x, p.c.y, p.c.z, c);
            double ey = Math.abs(b.rot.get(0, 1)) * p.hx + Math.abs(b.rot.get(1, 1)) * p.hy + Math.abs(b.rot.get(2, 1)) * p.hz;
            // рівень води над низом бруска (плавно — інакше колода вічно гойдалась би між «сходинками» й не засинала)
            double bottom = c.y - ey, top = c.y + ey, surface = Double.NaN;
            bp.set(c.x, bottom, c.z);
            boolean found = false;
            for (int k = 0; k < 5 && bp.getY() <= top + 1; k++, bp.move(0, 1, 0)) {
                FluidState fs = level.getFluidState(bp);
                if (!fs.is(FluidTags.WATER)) {
                    if (found) break;                                       // вище води — повітря
                    continue;                                               // низ бруска в дні (у землі) — шукати воду вище
                }
                if (!found) {
                    found = true;
                    Vec3 f = fs.getFlow(level, bp);
                    p.flowX = f.x * CURRENT;
                    p.flowZ = f.z * CURRENT;
                }
                surface = bp.getY() + fs.getHeight(level, bp);
                if (fs.getHeight(level, bp) < 0.85F) break;                 // не повний блок води — вище вже повітря
            }
            if (Double.isNaN(surface) || surface <= bottom) { p.flowX = p.flowZ = 0; continue; }
            p.wet = Math.min(1, (surface - bottom) / Math.max(1e-3, top - bottom));
            any = true;
        }
        b.sunk = any ? com.gigongibus.hungrycows.chop.Ponds.sunk(e) : List.of();          // видовбане тримається на воді, як човен
        b.inWater = any;
        return any;
    }

    /** Вода: виштовхує кожен брусок угору за часткою в воді (у його середині — тож колода сама вирівнюється), гальмує й несе течією */
    private static void buoyancy(RigidBody b, double dt) {
        Vector3d cw = b.comWorld(new Vector3d()), c = new Vector3d(), vp = new Vector3d();
        double wetMass = 0;
        for (Part p : b.parts) {
            if (p.gone || p.wet <= 0) continue;
            b.toWorld(p.c.x, p.c.y, p.c.z, c);
            b.velAt(c, cw, vp);
            double up = p.wet * p.water() * GRAVITY * dt;
            double k = Math.min(1, WATER_DRAG * p.wet * dt) * p.mass;   // опір — до повної зупинки бруска за підкрок
            Vector3d j = new Vector3d((p.flowX - vp.x) * k, up - vp.y * k, (p.flowZ - vp.z) * k);
            b.impulse(j, c, cw);
            wetMass += p.wet * p.mass;
        }
        for (var p : b.sunk) b.impulse(new Vector3d(0, p.mass() * GRAVITY * dt, 0), b.toWorld(p.at.x, p.at.y, p.at.z, c), cw);
        if (wetMass > 0) b.w.mul(Math.max(0, 1 - WATER_SPIN_DRAG * wetMass / b.mass * dt));
    }

    private static boolean flowing(RigidBody b) {
        for (Part p : b.parts) if (!p.gone && p.wet > 0 && p.flowX * p.flowX + p.flowZ * p.flowZ > 0.01) return true;
        return false;
    }

    /** Під сплячим тілом є на чому лежати */
    private boolean supported(RigidBody b) {
        if (b.inWater) {                                          // пливе — вода тримає
            double lift = 0;
            for (Part p : b.parts) if (!p.gone) lift += p.wet * p.water();
            for (var p : b.sunk) lift += p.mass();
            if (lift >= b.mass * 0.95) return true;
        }
        List<Contact> cs = new ArrayList<>();
        worldContacts(b, cs);
        for (WoodBodyEntity o : bodies) if (o.body != b && o.body.mass > 0 && close(b, o.body, 0.1)) bodyContacts(b, o.body, cs);
        for (Contact c : cs) if (c.n.y > 0.3 && !c.leaf) return true;
        // лежить на власній кроні (листя на землі) — теж опора (перевірка 20.12: такий шматок будився раз на 0,5 с, просідав
        // і ніколи не засинав — не ставав блоками); листя, що не тримає, ламається само (LEAF_HOLD)
        int leafSupport = 0;
        for (Contact c : cs) if (c.n.y > 0.3 && c.leaf) leafSupport++;
        return leafSupport >= LEAF_SUPPORT_POINTS;
    }

    /** На які блоки й скільки (тонн) тисне тіло, що лежить: вага ділиться порівну між усім, на що спирається */
    Map<BlockPos, Double> load(RigidBody b) {
        List<Contact> cs = new ArrayList<>();
        worldContacts(b, cs);
        Set<BlockPos> under = new HashSet<>();
        for (Contact c : cs) if (c.n.y > 0.5 && !c.leaf && c.block != null) under.add(c.block.immutable());
        int n = under.size();
        for (WoodBodyEntity o : bodies) if (o.body != b && o.body.mass > 0 && close(b, o.body, 0.05)) {    // частину тримають інші стовбури
            List<Contact> on = new ArrayList<>();
            bodyContacts(b, o.body, on);
            if (on.stream().anyMatch(c -> Math.abs(c.n.y) > 0.5)) n++;
        }
        Map<BlockPos, Double> l = new HashMap<>();
        for (BlockPos p : under) l.put(p, b.mass / n);
        return l;
    }

    private void substep(List<WoodBodyEntity> active, double dt) {
        List<RigidBody> moving = new ArrayList<>();
        for (WoodBodyEntity e : active) if (!e.body.asleep && e.body.mass > 0) moving.add(e.body);
        if (moving.isEmpty()) return;
        Map<RigidBody, Vector3d[]> before = new HashMap<>();
        for (RigidBody b : moving) {
            before.put(b, new Vector3d[]{ new Vector3d(b.v), new Vector3d(b.w) });
            b.v.y -= GRAVITY * dt;
            double drag = AIR_DRAG + LEAF_DRAG * b.leafMass / b.mass;
            b.v.mul(Math.max(0, 1 - drag * dt));
            b.w.mul(Math.max(0, 1 - drag * dt));
            if (drags.containsKey(b)) b.w.y *= Math.max(0, 1 - Trunk.SWING_DRAG * dt);
            b.updateWorld();
            if (b.inWater) buoyancy(b, dt);
        }
        // дотики
        List<Contact> cs = new ArrayList<>();
        for (RigidBody b : moving) worldContacts(b, cs);
        for (int i = 0; i < active.size(); i++)
            for (int j = i + 1; j < active.size(); j++) {
                RigidBody a = active.get(i).body, b = active.get(j).body;
                if (a.asleep && b.asleep) continue;
                if (!overlap(a, b)) continue;
                int n0 = cs.size();
                bodyContacts(a, b, cs);
                bodyContacts(b, a, cs);
                if (cs.size() > n0) {
                    // торкнулись: сплячу будить лише та, що справді рухається (перевірка 20.12: два шматки, що лежали впритул,
                    // будили один одного по черзі без кінця — ніколи не засинали й не ставали блоками); ледь ворушиться — сплячу
                    // вважає нерухомою опорою
                    RigidBody sleeping = a.asleep ? a : b.asleep ? b : null, awake = sleeping == a ? b : a;
                    if (sleeping != null && (awake.v.length() > WAKE_V || awake.w.length() > WAKE_W)) {
                        sleeping.asleep = false;
                        sleeping.still = 0;
                    }
                }
            }
        prestep(cs, dt);
        for (Vector3d[] d : drags.values()) { d[2].z = 0; d[3].x = 0; d[4].y = 0; }
        List<Roll> rolls = new ArrayList<>();
        for (RigidBody b : moving) if (!b.hinged) rolling(b, cs, dt, rolls);
        // поштовхи
        for (int it = 0; it < ITERATIONS; it++) {
            for (Roll r : rolls) r.solve();
            for (RigidBody b : moving) if (b.hinged) solveHinge(b, dt);
            for (Contact c : cs) if (!c.dead) solve(c);
            // мотузка до коня — разом з дотиками (як і вони): інакше тертя об землю щоразу гасило натяг і колода лишалась позаду
            for (RigidBody b : moving) { Vector3d[] rope = ropes.get(b); if (rope != null) Rope.pull(b, rope[0], rope[1], rope[2], dt); }
            for (RigidBody b : moving) { Vector3d[] d = drags.get(b); if (d != null) Trunk.pull(b, d[0], d[1], d[2], d[3], d[4], dt); }
            for (Tether.Link l : tethers) Tether.solve(l);                 // нитки між колодами — теж разом із дотиками
        }
        for (Contact c : cs) if (c.block != null && !c.dead && !c.leaf && c.jn > 0 && c.a.mass >= Crush.MASS) {
            if (crush == null) crush = new Crush(level);
            crush.press(c.block, c.jn);
        }
        if (DEBUG) for (Contact c : cs) if (c.jn > 0.3 && c.a.mass > 3)
            System.out.printf("[фізика]   удар jn %.2f vn0 %.2f глиб %.2f n (%.2f %.2f %.2f) лист %s блок %s част %d %s%n", c.jn, c.vn0, c.depth, c.n.x, c.n.y, c.n.z, c.leaf,
                    c.block == null ? "тіло" : level.getBlockState(c.block).getBlock().getName().getString() + " " + c.block, c.pa,
                    c.a.parts.get(c.pa).kind == Part.PIECE ? "обрубок" : c.a.parts.get(c.pa).state.getBlock().getName().getString());
        for (RigidBody b : moving) if (b.hinged) kick(b, cs, dt); else if (b.falling) settleCrown(b, cs, dt);
        for (RigidBody b : moving) b.integrate(dt);
        // згин на стиках — лише від сильного удару
        for (RigidBody b : moving) {
            double maxJ = 0;
            for (Contact c : cs) if (c.a == b && !c.dead) maxJ = Math.max(maxJ, c.jn);
            if (maxJ > JOINT_CHECK && !b.hinged && !brokeThisTick.contains(b)) checkJoints(b, before.get(b), cs, dt);
        }
        for (RigidBody b : moving) if (b.dirty) b.recompute();
    }

    private static boolean close(RigidBody a, RigidBody b, double gap) {
        double[] x = a.aabb(), y = b.aabb();
        for (int i = 0; i < 3; i++) if (x[i] > y[i + 3] + gap || y[i] > x[i + 3] + gap) return false;
        return true;
    }

    private static boolean overlap(RigidBody a, RigidBody b) {
        double[] x = a.aabb(), y = b.aabb();
        return x[0] < y[3] && y[0] < x[3] && x[1] < y[4] && y[1] < x[4] && x[2] < y[5] && y[2] < x[5];
    }

    private void worldContacts(RigidBody b, List<Contact> out) {
        worldContacts(b, out, false);
    }

    /** look — лише подивитись: листя не ламає */
    private void worldContacts(RigidBody b, List<Contact> out, boolean look) {
        Vector3d p = new Vector3d();
        for (Part part : b.hard()) {
            int i = part.of;
            if (part.gone) continue;
            if (part.leaf) {
                b.toWorld(part.c.x, part.c.y, part.c.z, p);
                p.y -= LEAF_R;
                double[] r = worldContact(p);
                if (r == null) continue;
                if (r[3] > LEAF_CRUSH && !look) { crushLeaf(b, i, p); continue; }
                add(out, b, null, i, p, r, true);
                continue;
            }
            double[] s = part.samples;
            if (s == null) continue;
            // на пні низ стовбура тримає шарнір (волокна), а не земля — інакше шарнір і земля тягнуть у різні боки
            double free = b.mass > Felling.GIANT_MASS ? HINGE_FREE_GIANT : HINGE_FREE;
            if (b.hinged && part.c.lengthSquared() < free * free) continue;
            for (int k = 0; k < s.length; k += 3) {
                b.toWorld(s[k], s[k + 1], s[k + 2], p);
                double[] r = worldContact(p);
                if (r != null) add(out, b, null, i, p, r, false);
            }
            blockCorners(b, part, i, out);
            blockRims(b, part, i, out);
            blockDeep(b, part, i, out);
        }
    }

    /**
     * Верхні ребра блоків під бруском — опора вздовж усього краю. Точки бруска лише по кутах, серединах і ребрах: колода, що звисла
     * за край хоч на міліметр, втрачала там опору й перекидалась довкола своєї середини (Fij, 24.12: обрубав кору — падає з колоди).
     */
    private void blockRims(RigidBody b, Part part, int i, List<Contact> out) {
        // нижня грань бруска: вісь тіла, найближча до прямовисної
        int up = 0;
        for (int a = 1; a < 3; a++) if (Math.abs(b.rot.get(a, 1)) > Math.abs(b.rot.get(up, 1))) up = a;
        double sg = b.rot.get(up, 1) > 0 ? 1 : -1;
        if (Math.abs(b.rot.get(up, 1)) < 0.7) return;
        Vector3d c = b.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d());
        double[] e = new double[3], h = { part.hx, part.hy, part.hz };
        for (int a = 0; a < 3; a++) e[a] = Math.abs(b.rot.get(0, a)) * part.hx + Math.abs(b.rot.get(1, a)) * part.hy + Math.abs(b.rot.get(2, a)) * part.hz;
        int y0 = (int) Math.floor(c.y - e[1] - 0.51), y1 = (int) Math.floor(c.y);
        Vector3d p = new Vector3d(), q = new Vector3d(), lp = new Vector3d(), lq = new Vector3d();
        for (int x = (int) Math.floor(c.x - e[0]); x <= (int) Math.floor(c.x + e[0]); x++)
            for (int z = (int) Math.floor(c.z - e[2]); z <= (int) Math.floor(c.z + e[2]); z++)
                for (int y = y0; y <= y1; y++)
                    for (AABB box : shapes(x, y, z)) {
                        if (Math.min(box.getXsize(), Math.min(box.getYsize(), box.getZsize())) <= THIN && box.getYsize() > THIN
                                && box.maxY <= y + 1) continue;                      // шибка — `blockCorners`; паркан вищий за свій блок — тримає зверху (Fij, 28.12: колода провалювалась крізь нього)
                        for (int k = 0; k < 4; k++) {                                // чотири верхні ребра
                            double ox = k == 0 ? -0.01 : k == 1 ? 0.01 : 0, oz = k == 2 ? -0.01 : k == 3 ? 0.01 : 0;
                            p.set(k == 1 ? box.maxX : box.minX, box.maxY, k == 3 ? box.maxZ : box.minZ);
                            q.set(k == 0 ? box.minX : box.maxX, box.maxY, k == 2 ? box.minZ : box.maxZ);
                            double mx = (p.x + q.x) / 2, mz = (p.z + q.z) / 2;
                            if (solidTall(mx + ox, box.maxY - 0.01, mz + oz)) continue;           // далі така сама поверхня — не край
                            if (solidTall(mx - ox, box.maxY + 0.01, mz - oz)) continue;           // згори інший блок
                            b.toLocal(p, lp);
                            b.toLocal(q, lq);
                            double t0 = 0, t1 = 1;                                    // частина ребра всередині бруска
                            for (int a = 0; a < 3 && t0 < t1; a++) {
                                double cc = a == 0 ? part.c.x : a == 1 ? part.c.y : part.c.z, hh = h[a] + (a == up ? 0 : RIM_TOUCH);
                                double from = lp.get(a) - cc, d = lq.get(a) - lp.get(a);
                                if (Math.abs(d) < 1e-9) { if (Math.abs(from) > hh) t1 = -1; continue; }
                                double u = (-hh - from) / d, v = (hh - from) / d;
                                t0 = Math.max(t0, Math.min(u, v));
                                t1 = Math.min(t1, Math.max(u, v));
                            }
                            if (t0 >= t1) continue;
                            for (int end = 0; end < 2; end++) {
                                double t = end == 0 ? t0 : t1;
                                Vector3d w = new Vector3d(p).lerp(q, t), l = b.toLocal(w, new Vector3d());
                                double depth = h[up] + sg * (l.get(up) - (up == 0 ? part.c.x : up == 1 ? part.c.y : part.c.z));
                                if (depth <= 0 || depth > RIM_DEEP) continue;
                                Vector3d under = new Vector3d(l);
                                under.setComponent(up, l.get(up) - sg * (depth + 0.01));
                                boolean inner = false;                                // під цією гранню — інший брусок цього тіла
                                for (Part o : b.hard()) if (o != part && !o.gone && !o.leaf && o.contains(under.x, under.y, under.z, 0)) { inner = true; break; }
                                if (inner) continue;
                                Vector3d n = new Vector3d();
                                n.setComponent(up, sg);
                                b.rot.transform(n);
                                add(out, b, null, i, w, new double[]{ n.x, n.y, n.z, depth, x, y, z }, false);
                            }
                        }
                    }
    }

    /**
     * Цілий блок зайшов у брусок ребром чи рогом — точки бруска його оминули (Fij, 27.12: «повалене дерево трохи утопає в блоках»; виміряно
     * до 0,34 бл.). Виштовхує найкоротшою дорогою, якщо в той бік блок справді відкритий.
     */
    private void blockDeep(RigidBody b, Part part, int i, List<Contact> out) {
        Vector3d c = b.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d()), l = new Vector3d();
        double[] e = new double[3];
        for (int a = 0; a < 3; a++) e[a] = Math.abs(b.rot.get(0, a)) * part.hx + Math.abs(b.rot.get(1, a)) * part.hy + Math.abs(b.rot.get(2, a)) * part.hz;
        for (int x = (int) Math.floor(c.x - e[0]); x <= (int) Math.floor(c.x + e[0]); x++)
            for (int y = (int) Math.floor(c.y - e[1]); y <= (int) Math.floor(c.y + e[1]); y++)
                for (int z = (int) Math.floor(c.z - e[2]); z <= (int) Math.floor(c.z + e[2]); z++)
                    for (AABB box : shapes(x, y, z)) {
                        if (Math.min(box.getXsize(), Math.min(box.getYsize(), box.getZsize())) <= THIN && box.getYsize() > THIN) continue;   // паркан — `blockCorners`
                        double[] d = BodyCollision.depth(box, b, part);
                        if (d == null || d[0] < DEEP_FROM) continue;
                        // кожен бік, у який виштовхує, має бути відкритий: інакше це шов між блоками суцільної землі
                        double cx = (box.minX + box.maxX) / 2, cy = (box.minY + box.maxY) / 2, cz = (box.minZ + box.maxZ) / 2;
                        if (Math.abs(d[1]) > 0.1 && solidAt(cx + Math.signum(d[1]) * (box.getXsize() / 2 + 0.01), cy, cz)
                                || Math.abs(d[2]) > 0.1 && solidAt(cx, cy + Math.signum(d[2]) * (box.getYsize() / 2 + 0.01), cz)
                                || Math.abs(d[3]) > 0.1 && solidAt(cx, cy, cz + Math.signum(d[3]) * (box.getZsize() / 2 + 0.01))) continue;
                        // місце дотику: між найближчими точками блока й бруска
                        Vector3d p = new Vector3d(Math.max(box.minX, Math.min(box.maxX, c.x)), Math.max(box.minY, Math.min(box.maxY, c.y)), Math.max(box.minZ, Math.min(box.maxZ, c.z)));
                        b.toLocal(p, l);
                        l.set(Math.max(part.c.x - part.hx, Math.min(part.c.x + part.hx, l.x)), Math.max(part.c.y - part.hy, Math.min(part.c.y + part.hy, l.y)),
                                Math.max(part.c.z - part.hz, Math.min(part.c.z + part.hz, l.z)));
                        p.add(b.toWorld(l.x, l.y, l.z, new Vector3d())).mul(0.5);
                        if (ownStump(b, new BlockPos(x, y, z))) continue;
                        add(out, b, null, i, p, new double[]{ d[1], d[2], d[3], d[0] - DEEP_LEFT, x, y, z }, false);
                    }
    }

    /**
     * Кути блоків, що влізли в брусок (тонкий паркан, ребро сходинки — точки бруска їх можуть «оминути»): виштовхнути брусок
     * від кута крізь найближчу його грань.
     */
    private void blockCorners(RigidBody b, Part part, int i, List<Contact> out) {
        Vector3d c = b.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d());
        double[] e = new double[3];
        for (int a = 0; a < 3; a++) e[a] = Math.abs(b.rot.get(0, a)) * part.hx + Math.abs(b.rot.get(1, a)) * part.hy + Math.abs(b.rot.get(2, a)) * part.hz;
        int x0 = (int) Math.floor(c.x - e[0]), x1 = (int) Math.floor(c.x + e[0]), y0 = (int) Math.floor(c.y - e[1]), y1 = (int) Math.floor(c.y + e[1]),
                z0 = (int) Math.floor(c.z - e[2]), z1 = (int) Math.floor(c.z + e[2]);
        if ((x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 64) return;
        Vector3d corner = new Vector3d(), lp = new Vector3d();
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    for (AABB box : shapes(x, y, z)) {
                        // лише тонке (паркан, стіна, шибка, плита): цілі блоки досить ловлять точки бруска, а кути цілих блоків
                        // штовхали б брусок убік замість угору
                        if (Math.min(box.getXsize(), Math.min(box.getYsize(), box.getZsize())) > THIN) continue;
                        for (int k = 0; k < 8; k++) {
                            corner.set((k & 1) == 0 ? box.minX : box.maxX, (k & 2) == 0 ? box.minY : box.maxY, (k & 4) == 0 ? box.minZ : box.maxZ);
                            b.toLocal(corner, lp);
                            double dx = lp.x - part.c.x, dy = lp.y - part.c.y, dz = lp.z - part.c.z;
                            double ex = part.hx - Math.abs(dx), ey = part.hy - Math.abs(dy), ez = part.hz - Math.abs(dz);
                            if (ex <= 0.01 || ey <= 0.01 || ez <= 0.01) continue;     // лише торкається — не удар
                            // кут блока, що торкається іншого блока (у суцільній землі) — нецікавий: його закриває сусід
                            if (solidAt(corner.x + 0.01, corner.y + 0.01, corner.z + 0.01) && solidAt(corner.x - 0.01, corner.y + 0.01, corner.z - 0.01)
                                    && solidAt(corner.x + 0.01, corner.y + 0.01, corner.z - 0.01) && solidAt(corner.x - 0.01, corner.y + 0.01, corner.z + 0.01)) continue;
                            double[] pen = { ex, ey, ez };
                            // кут рівно посередині бруска: signum дає 0 → напрям (0, 0, 0) → NaN, і шматок зникав назавжди (Fij, 23.12)
                            double[] sg = { dx < 0 ? -1 : 1, dy < 0 ? -1 : 1, dz < 0 ? -1 : 1 };
                            int best = -1;
                            for (int a = 0; a < 3; a++) {
                                // вихід крізь грань, за якою інший брусок цього ж тіла, — не вихід
                                double ox = lp.x + (a == 0 ? sg[0] * (pen[0] + 0.01) : 0), oy = lp.y + (a == 1 ? sg[1] * (pen[1] + 0.01) : 0),
                                        oz = lp.z + (a == 2 ? sg[2] * (pen[2] + 0.01) : 0);
                                boolean inner = false;
                                for (Part o : b.hard()) if (o != part && !o.gone && !o.leaf && o.contains(ox, oy, oz, 0)) { inner = true; break; }
                                if (inner) continue;
                                // у той бік паркан іде далі (з'єднаний із сусіднім) — там не край: інакше стовбур, що падав рівно на
                                // паркан, «протискався» між стовпчиками й не ламав його (26.12)
                                Vector3d side = b.rot.transform(new Vector3d(a == 0 ? -sg[0] : 0, a == 1 ? -sg[1] : 0, a == 2 ? -sg[2] : 0)).mul(0.03);
                                if (solidTall(corner.x + side.x + ((k & 1) == 0 ? 0.01 : -0.01), corner.y + side.y + ((k & 2) == 0 ? 0.01 : -0.01),
                                        corner.z + side.z + ((k & 4) == 0 ? 0.01 : -0.01))) continue;
                                if (best < 0 || pen[a] < pen[best]) best = a;
                            }
                            if (best < 0) continue;
                            Vector3d n = new Vector3d(best == 0 ? -sg[0] : 0, best == 1 ? -sg[1] : 0, best == 2 ? -sg[2] : 0);
                            b.rot.transform(n);
                            add(out, b, null, i, corner, new double[]{ n.x, n.y, n.z, pen[best], x, y, z }, false);
                        }
                    }
    }

    private void add(List<Contact> out, RigidBody a, RigidBody b, int pa, Vector3d p, double[] r, boolean leaf) {
        Contact c = new Contact();
        c.a = a;
        c.b = b;
        c.pa = pa;
        c.p.set(p);
        c.n.set(r[0], r[1], r[2]);
        c.depth = r[3];
        c.leaf = leaf;
        if (r.length > 4) c.block = new BlockPos((int) r[4], (int) r[5], (int) r[6]);
        // власний пень тримає лише знизу, на висоті зрубу: форми зрубаних країв заходять одна в одну, і пень тягнув низ стовбура
        // вбік чи донизу — крона, що вже лягла, знову піднімалась (Fij, 26.12: «може впасти назад»)
        if (!a.hinged && a.fallDir.lengthSquared() > 0 && c.block != null && ownStump(a, c.block)) {
            c.n.set(0, 1, 0);
            c.depth = a.pivot.y - p.y;
            if (c.depth <= 0) return;
            c.stump = true;
        }
        out.add(c);
    }

    private boolean ownStump(RigidBody b, BlockPos pos) {
        return pos.getY() == (int) Math.floor(b.pivot.y) && Math.abs(pos.getX() + 0.5 - b.pivot.x) < 2 && Math.abs(pos.getZ() + 0.5 - b.pivot.z) < 2
                && level.getBlockState(pos).is(Felling.FELLING_CUT.get());
    }

    /** Точки тіла a, що всередині брусків тіла b */
    private void bodyContacts(RigidBody a, RigidBody b, List<Contact> out) {
        Vector3d p = new Vector3d(), lp = new Vector3d();
        double[] bb = b.aabb();
        for (Part part : a.hard()) {
            int i = part.of;
            if (part.gone || part.leaf || part.samples == null) continue;
            double[] s = part.samples;
            for (int k = 0; k < s.length; k += 3) {
                a.toWorld(s[k], s[k + 1], s[k + 2], p);
                if (p.x < bb[0] || p.x > bb[3] || p.y < bb[1] || p.y > bb[4] || p.z < bb[2] || p.z > bb[5]) continue;
                b.toLocal(p, lp);
                for (Part o : b.hard()) {
                    if (o.gone || o.leaf || !o.contains(lp.x, lp.y, lp.z, 0)) continue;
                    double[] d = { o.c.x + o.hx - lp.x, lp.x - (o.c.x - o.hx), o.c.y + o.hy - lp.y, lp.y - (o.c.y - o.hy),
                            o.c.z + o.hz - lp.z, lp.z - (o.c.z - o.hz) };
                    int best = -1;
                    for (int f = 0; f < 6; f++) {
                        double e = d[f] + 0.005, sg = f % 2 == 0 ? 1 : -1;
                        double ex = lp.x + (f / 2 == 0 ? sg * e : 0), ey = lp.y + (f / 2 == 1 ? sg * e : 0), ez = lp.z + (f / 2 == 2 ? sg * e : 0);
                        boolean inner = false;
                        for (Part o2 : b.hard()) if (o2 != o && !o2.gone && !o2.leaf && o2.contains(ex, ey, ez, 0)) { inner = true; break; }
                        if (inner) continue;
                        if (best < 0 || d[f] < d[best]) best = f;
                    }
                    if (best < 0) continue;
                    double sg = best % 2 == 0 ? 1 : -1;
                    Vector3d n = new Vector3d(best / 2 == 0 ? sg : 0, best / 2 == 1 ? sg : 0, best / 2 == 2 ? sg : 0);
                    b.rot.transform(n);
                    add(out, a, b, i, p, new double[]{ n.x, n.y, n.z, d[best] }, false);
                    break;
                }
            }
        }
    }

    private void prestep(List<Contact> cs, double dt) {
        Vector3d ca = new Vector3d(), cb = new Vector3d(), va = new Vector3d(), vb = new Vector3d();
        Set<BlockPos> broken = new HashSet<>();
        for (Contact c : cs) {
            c.a.comWorld(ca);
            c.ra.set(c.p).sub(ca);
            c.a.velAt(c.p, ca, va);
            if (c.b != null) {
                c.b.comWorld(cb);
                c.rb.set(c.p).sub(cb);
                c.b.velAt(c.p, cb, vb);
            } else vb.zero();
            Vector3d dv = new Vector3d(va).sub(vb);
            c.vn0 = dv.dot(c.n);
            double k = c.a.invMassAlong(c.ra, c.n) + (c.b != null && !c.b.asleep ? c.b.invMassAlong(c.rb, c.n) : 0);
            c.mn = k > 0 ? 1 / k : 0;
            if (Math.abs(c.n.y) < 0.9) c.t1.set(c.n.z, 0, -c.n.x).normalize(); else c.t1.set(1, 0, 0).sub(new Vector3d(c.n).mul(c.n.x)).normalize();
            c.t2.set(c.n).cross(c.t1);
            double k1 = c.a.invMassAlong(c.ra, c.t1) + (c.b != null && !c.b.asleep ? c.b.invMassAlong(c.rb, c.t1) : 0);
            double k2 = c.a.invMassAlong(c.ra, c.t2) + (c.b != null && !c.b.asleep ? c.b.invMassAlong(c.rb, c.t2) : 0);
            c.mt1 = k1 > 0 ? 1 / k1 : 0;
            c.mt2 = k2 > 0 ? 1 / k2 : 0;
            boolean landed = c.a.landed && !c.a.hinged;
            c.bias = Math.min(landed && (c.depth < LANDED_DEEP || c.a.falling && Math.abs(c.a.rot.get(1, 1)) < CROWN_FROM) ? LANDED_BIAS : MAX_BIAS, BAUMGARTE / dt * Math.max(0, c.depth - SLOP));
            c.target = !landed && c.vn0 < -RESTITUTION_FROM ? -RESTITUTION * c.vn0 : 0;
            // відірвалось від пня — низ стовбура ще в ньому: з'їжджає, а не вистрілює вгору
            if (c.stump) { c.bias = Math.min(c.bias, STUMP_BIAS); c.target = 0; }
            c.mu = c.leaf ? LEAF_FRICTION : FRICTION;
            if (c.a.slick && c.block != null && level.getBlockState(c.block).is(BlockTags.ICE)) c.mu = Trunk.ICE_HIT_FRICTION;
            Vector3d[] drag = drags.get(c.a);
            if (drag != null) c.mu = drag[2].y;                       // тягнуть по льоду чи снігу
            c.cap = LEAF_HOLD * dt;
            if (c.block != null && broken.contains(c.block)) { c.dead = true; continue; }
            // листок від сильного удару ламається
            if (c.leaf && c.vn0 < -LEAF_SNAP) { crushLeaf(c.a, c.pa, c.p); c.dead = true; continue; }
            // упало з висоти на лід — проломлює (Fij, 27.12); поставлене чи просто зрубане на льоду — ні
            if (c.block != null && !c.leaf && c.vn0 < -ThinIce.SPEED && c.a.mass >= ThinIce.MASS && c.a.peak - ca.y >= ThinIce.FALL_FROM - ThinIce.SLACK) {
                List<BlockPos> holes = ThinIce.smash(level, c.block);
                if (!holes.isEmpty()) {
                    for (BlockPos p : holes) {
                        shapes.remove(p.asLong());
                        broken.add(p);
                        wakeNear(p);
                    }
                    c.a.impulse(new Vector3d(c.n).mul(-c.vn0 * ThinIce.KEEP * c.mn), c.p, ca);
                    c.dead = true;
                    continue;
                }
            }
            // дерево вдарило стовбур іншого дерева — з шансом 50% повалить і його (раз на кожне дерево)
            if (c.block != null && !c.leaf && c.vn0 < -KNOCK_SPEED && c.a.mass >= KNOCK_MASS) tryKnock(c);
            // велетень ламає все збудоване, на що вистачить енергії (Fij, 31.12)
            if (c.block != null && !c.leaf && c.vn0 < -Crush.SPEED && c.a.mass >= Crush.MASS) {
                if (crush == null) crush = new Crush(level);
                double cost = crush.cost(this, c.block);
                if (cost >= 0 && Crush.grazes(c.a, c.block, c.p)) { c.dead = true; continue; }
                if (cost >= 0 && 0.5 * c.mn * c.vn0 * c.vn0 > cost) {
                    BlockPos at = c.block.immutable();
                    level.destroyBlock(at, true);
                    List<BlockPos> all = crush.splash(this, at, -c.vn0);
                    all.add(at);
                    for (BlockPos p : all) { shapes.remove(p.asLong()); broken.add(p); wakeNear(p); }
                    double vn1 = -Math.sqrt(Math.max(0, c.vn0 * c.vn0 - 2 * cost / c.mn));
                    c.a.impulse(new Vector3d(c.n).mul((vn1 - c.vn0) * c.mn), c.p, ca);
                    c.dead = true;
                    if (c.vn0 < -THUD_SPEED && c.b == null) thud(c);
                    continue;
                }
            }
            // дерев'яний блок (дошки, паркан, двері…) — важке дерево ламає, але не всі разом: до 2 за удар (Fij, 21.11)
            if (c.block != null && !c.leaf && c.vn0 < -0.5 && wooden(c.block)) {
                boolean hard = c.vn0 < -WOOD_BREAK_SPEED && c.a.mass >= WOOD_BREAK_MASS;
                double cost = cost(c.block);
                if ((hard || cost >= 0 && 0.5 * c.mn * c.vn0 * c.vn0 > cost) && woodBudget(c.a)) {
                    BlockState st = level.getBlockState(c.block);
                    level.destroyBlock(c.block, true);
                    shapes.remove(c.block.asLong());
                    broken.add(c.block.immutable());
                    c.a.impulse(new Vector3d(c.n).mul(-c.vn0 * WOOD_BREAK_KEEP * c.mn), c.p, ca);   // утратив частину швидкості
                    c.dead = true;
                    if (!st.isAir()) wakeNear(c.block);
                }
                if (c.vn0 < -THUD_SPEED && c.b == null) thud(c);
                continue;
            }
            // блок, який можна зламати, — ламає, якщо вистачає енергії удару
            if (c.block != null && !c.leaf && c.vn0 < -0.5) {
                double cost = cost(c.block);
                double e = 0.5 * c.mn * c.vn0 * c.vn0;
                if (DEBUG_BREAK && cost >= 0) System.out.printf("[фізика] ламати %s: енергія %.1f, треба %.1f%n", level.getBlockState(c.block).getBlock().getName().getString(), e, cost);
                if (cost >= 0 && e > cost) {
                    BlockState st = level.getBlockState(c.block);
                    level.destroyBlock(c.block, true);
                    shapes.remove(c.block.asLong());
                    broken.add(c.block.immutable());
                    double vn1 = -Math.sqrt(Math.max(0, c.vn0 * c.vn0 - 2 * cost / c.mn));
                    c.a.impulse(new Vector3d(c.n).mul((vn1 - c.vn0) * c.mn), c.p, ca);
                    c.dead = true;
                    if (!st.isAir()) wakeNear(c.block);
                }
            }
            if (c.vn0 < -THUD_SPEED && c.b == null) thud(c);
        }
        for (Contact c : cs) if (c.block != null && broken.contains(c.block)) c.dead = true;
    }

    /** Дерев'яний блок, що його ламає падаюче дерево (не колода — інше дерево так не ламається) */
    private boolean wooden(BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.is(BlockTags.LOGS) || s.hasBlockEntity() || s.is(Felling.FELLING_CUT.get()) || s.getDestroySpeed(level, pos) < 0) return false;
        return s.getSoundType() == net.minecraft.world.level.block.SoundType.WOOD || s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_FENCES)
                || s.is(BlockTags.WOODEN_DOORS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_TRAPDOORS);
    }

    private final Map<RigidBody, long[]> woodBroken = new WeakHashMap<>();

    /** Скільки дерев'яних блоків тіло ще може зламати в цьому ударі (до 2 за пів секунди) */
    private boolean woodBudget(RigidBody b) {
        long now = level.getGameTime();
        long[] w = woodBroken.computeIfAbsent(b, k -> new long[]{ now, 0 });
        if (now - w[0] > WOOD_BREAK_WINDOW) { w[0] = now; w[1] = 0; }
        if (w[1] >= WOOD_BREAK_MAX) return false;
        w[1]++;
        return true;
    }

    private final Map<RigidBody, Set<Long>> knockTried = new WeakHashMap<>();
    private final List<Object[]> knocks = new ArrayList<>();

    /** Удар у колоду: якщо це стовбур стоячого дерева — раз на дерево кидок 50%, повалити (після кроку фізики) */
    private void tryKnock(Contact c) {
        BlockState s = level.getBlockState(c.block);
        if (!s.is(BlockTags.LOGS) || !s.hasProperty(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)
                || s.getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS) != net.minecraft.core.Direction.Axis.Y) return;
        BlockPos base = c.block;
        for (int i = 0; i < 40 && level.getBlockState(base.below()).is(BlockTags.LOGS); i++) base = base.below();
        if (FallenLogs.get(level).isFallen(level, base)) return;
        Set<Long> tried = knockTried.computeIfAbsent(c.a, k -> new HashSet<>());
        if (!tried.add(base.asLong())) return;
        if (level.random.nextDouble() >= KNOCK_CHANCE) return;
        Vector3d v = c.a.velAt(c.p, c.a.comWorld(new Vector3d()), new Vector3d());
        knocks.add(new Object[]{ base.below(), new Vec3(v.x, 0, v.z), c.a.mass });
    }

    private void solve(Contact c) {
        RigidBody a = c.a, b = c.b != null && !c.b.asleep ? c.b : null;
        Vector3d ca = a.comWorld(new Vector3d()), cb = b != null ? b.comWorld(new Vector3d()) : null;
        Vector3d dv = a.velAt(c.p, ca, new Vector3d());
        if (b != null) dv.sub(b.velAt(c.p, cb, new Vector3d()));
        double vn = dv.dot(c.n);
        double lambda = (Math.max(c.bias, c.target) - vn) * c.mn;
        double jn = Math.max(0, c.jn + lambda);
        if (c.leaf) jn = Math.min(jn, c.cap);
        lambda = jn - c.jn;
        c.jn = jn;
        Vector3d j = new Vector3d(c.n).mul(lambda);
        a.impulse(j, c.p, ca);
        if (b != null) b.impulse(j.negate(), c.p, cb);
        // тертя
        dv = a.velAt(c.p, ca, new Vector3d());
        if (b != null) dv.sub(b.velAt(c.p, cb, new Vector3d()));
        double l1 = -dv.dot(c.t1) * c.mt1, l2 = -dv.dot(c.t2) * c.mt2;
        double n1 = c.jt1 + l1, n2 = c.jt2 + l2, lim = c.mu * c.jn, len = Math.sqrt(n1 * n1 + n2 * n2);
        if (len > lim && len > 0) { n1 *= lim / len; n2 *= lim / len; }
        l1 = n1 - c.jt1;
        l2 = n2 - c.jt2;
        c.jt1 = n1;
        c.jt2 = n2;
        Vector3d jt = new Vector3d(c.t1).mul(l1).fma(l2, c.t2);
        a.impulse(jt, c.p, ca);
        if (b != null) b.impulse(jt.negate(), c.p, cb);
    }

    /**
     * Крона вдарилась об землю (Fij, 26.12: «скакає настільки, що може впасти назад»): гілки гнуться й тріщать — дерево не котиться через
     * крону, не задирає пень угору й не розвертається на землі. Лише перше падіння, поки торкається землі.
     */
    private static void settleCrown(RigidBody b, List<Contact> cs, double dt) {
        boolean touch = false;
        for (Contact c : cs) if (c.a == b && !c.dead && c.jn > 0) { touch = true; break; }
        if (!touch) return;
        double up = b.rot.get(1, 1), pitch = b.w.dot(b.axis);           // up — косинус нахилу; pitch — перекидається вперед
        if (up < 0.6 && b.mass >= KNOCK_MASS) {                       // важке не підлітає
            if (b.v.y > HEAVY_RISE) b.v.y = HEAVY_RISE;
            if (up > 0 && pitch < -HEAVY_BACK) b.w.fma(-pitch - HEAVY_BACK, b.axis);
        }
        if (up < CROWN_FROM && pitch > 0) b.w.fma(-pitch * Math.min(1, CROWN_ROLL * dt), b.axis);
        b.w.y -= b.w.y * Math.min(1, CROWN_YAW * dt);
    }

    /** Гальмо кочення довкола власного стовбура: рахується разом із дотиками (окремо після них — дерево тихенько повзло вбік) */
    private static final class Roll {
        final RigidBody b;
        final Vector3d axis, turn;                                      // стовбур; як відповідає поворот на момент довкола нього
        final double cap;                                               // найбільше за крок (рад/с)
        double sum;

        Roll(RigidBody b, Vector3d axis, double cap) {
            this.b = b; this.axis = axis; this.cap = cap;
            turn = b.iWorldInv.transform(new Vector3d(axis));
            turn.div(Math.max(1e-9, turn.dot(axis)));
        }

        void solve() {
            double next = Math.max(-cap, Math.min(cap, sum - b.w.dot(axis)));
            b.w.fma(next - sum, turn);
            sum = next;
        }
    }

    /** Кочення, поки лежить: крона не дає, голий стовбур гальмує сам */
    private void rolling(RigidBody b, List<Contact> cs, double dt, List<Roll> out) {
        if (b.inWater || drags.containsKey(b)) return;
        boolean touch = false;
        for (Contact c : cs) if ((c.a == b || c.b == b) && !c.dead) { touch = true; break; }
        if (!touch) return;
        Vector3d trunk = b.rot.getColumn(b.grain(), new Vector3d());
        if (Math.abs(trunk.y) > 0.8) return;                            // ще стоїть
        double crown = Math.min(1, b.leafMass / b.mass / ROLL_CROWN_FULL);
        double light = Math.max(0, 1 - b.mass / KNOCK_MASS);
        out.add(new Roll(b, trunk, ((ROLL_LOG_DRAG + ROLL_SMALL_DRAG * light + ROLL_CROWN_DRAG * crown) * Math.abs(b.w.dot(trunk)) + ROLL_CROWN * crown) * dt));
    }

    // ---------- шарнір на пні ----------

    private void solveHinge(RigidBody b, double dt) {
        // обертання лише довкола осі шарніра
        double wa = b.w.dot(b.axis);
        b.w.set(b.axis).mul(wa);
        Vector3d cw = b.comWorld(new Vector3d());
        Vector3d anchorW = b.toWorld(b.anchor.x, b.anchor.y, b.anchor.z, new Vector3d());
        Vector3d r = new Vector3d(anchorW).sub(cw);
        Vector3d vel = b.velAt(anchorW, cw, new Vector3d());
        Vector3d drift = new Vector3d(anchorW).sub(b.pivot).mul(BAUMGARTE / dt);
        vel.add(drift);
        // K = 1/m·E − [r]× I⁻¹ [r]×
        Matrix3d rx = new Matrix3d(0, r.z, -r.y, -r.z, 0, r.x, r.y, -r.x, 0);
        Matrix3d k = new Matrix3d(rx).mul(b.iWorldInv).mul(rx);
        k.scale(-1);
        k.m00 += b.invMass;
        k.m11 += b.invMass;
        k.m22 += b.invMass;
        Vector3d j = k.invert().transform(vel.negate());
        b.impulse(j, anchorW, cw);
    }

    /**
     * Перші градуси: зарубка не тримає, дерево ледь-ледь хилиться (тріщить) і щоразу швидше, поки центр ваги не перейде через
     * край пня — далі падає само. Хилиться далі hingeRelease — волокна рвуться, дерево відривається від пня.
     */
    private void kick(RigidBody b, List<Contact> cs, double dt) {
        Vector3d cw = b.comWorld(new Vector3d());
        Vector3d up = b.rot.transform(new Vector3d(0, 1, 0));
        double tilt = Math.acos(Math.max(-1, Math.min(1, up.y)));
        boolean hit = false;                                      // стовбур чи гілка вже вдарились об щось — далі пень не тримає
        if (tilt > HINGE_HIT_FROM) for (Contact c : cs) if (c.a == b && !c.dead && !c.leaf && c.jn > 0) { hit = true; break; }
        if (hit || tilt > b.hingeRelease || b.hingeTicks > HINGE_STUCK_TICKS && b.w.length() < 0.3 || b.hingeTicks > HINGE_MAX_TICKS) {
            b.hinged = false;
            level.playSound(null, BlockPos.containing(b.pivot.x, b.pivot.y, b.pivot.z), com.gigongibus.hungrycows.ModSounds.CRACK.get(),
                    SoundSource.BLOCKS, 1.3F, 0.8F);
            return;
        }
        if (b.openFor > 0 && tilt < b.openTo) {                    // зруб відкривається ривками: волокна рвуться одне за одним
            b.openTime += dt;
            b.hingeTicks = 0;
            double x = Math.min(1.5, b.openTime / b.openFor);
            b.jerk *= Math.exp(-dt / OPEN_FADE);
            if (level.random.nextDouble() < (CRACKS_FROM + (CRACKS_TO - CRACKS_FROM) * Math.min(1, x)) * dt) b.jerk = 1;
            double turn = OPEN_POW * b.openTo / b.openFor * Math.pow(x, OPEN_POW - 1) * (OPEN_STILL + OPEN_JERK * b.jerk);
            b.w.set(b.axis).mul(turn);
            b.v.set(new Vector3d(b.w).cross(new Vector3d(cw).sub(b.pivot)));
            b.kickOmega = OPEN_POW * b.openTo / b.openFor;
            return;
        }
        double ahead = (cw.x - b.pivot.x) * b.fallDir.x + (cw.z - b.pivot.z) * b.fallDir.z;
        if (ahead > 0.05 || tilt > KICK_MAX) return;               // центр ваги вже над краєм — падає само
        double slow = b.mass > Felling.GIANT_MASS ? Felling.GIANT_KICK : 1;        // велетень спершу ледь хилиться й довго тріщить
        b.kickOmega = Math.max(Felling.START_OMEGA * slow, b.kickOmega + Felling.KICK_ALPHA * slow * dt);
        double wa = b.w.dot(b.axis);
        if (wa < b.kickOmega) {
            b.w.set(b.axis).mul(b.kickOmega);
            Vector3d r = new Vector3d(cw).sub(b.pivot);
            b.v.set(new Vector3d(b.w).cross(r));
        }
    }

    // ---------- згин і злам ----------

    /**
     * Чи не зламалось тіло на якомусь стику: для кожного «містка» (стик, без якого тіло розпадається) — яку силу згину мусив
     * передати стик, щоб частина за ним рухалась разом з тілом (зміна її моменту імпульсу мінус удари й вага на неї). Більше
     * міцності — ламається: частина відлітає окремим тілом.
     */
    private void checkJoints(RigidBody b, Vector3d[] before, List<Contact> cs, double dt) {
        int n = b.parts.size();
        int[] disc = new int[n], low = new int[n], par = new int[n], size = new int[n];
        java.util.Arrays.fill(disc, -1);
        List<List<int[]>> adj = new ArrayList<>();
        for (int i = 0; i < n; i++) adj.add(new ArrayList<>());
        for (int e = 0; e < b.ea.length; e++) {
            if (b.parts.get(b.ea[e]).gone || b.parts.get(b.eb[e]).gone) continue;
            adj.get(b.ea[e]).add(new int[]{ b.eb[e], e });
            adj.get(b.eb[e]).add(new int[]{ b.ea[e], e });
        }
        int root = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            Part p = b.parts.get(i);
            if (p.gone || p.leaf) continue;
            double d = p.c.distanceSquared(b.com);
            if (d < best) { best = d; root = i; }
        }
        if (root < 0) return;
        // DFS без рекурсії
        int[] order = new int[n];
        int[] parEdge = new int[n];
        int t = 0;
        java.util.ArrayDeque<int[]> st = new java.util.ArrayDeque<>();
        st.push(new int[]{ root, -1, 0 });
        disc[root] = low[root] = t;
        order[t++] = root;
        par[root] = -1;
        parEdge[root] = -1;
        while (!st.isEmpty()) {
            int[] f = st.peek();
            int u = f[0];
            if (f[2] < adj.get(u).size()) {
                int[] e = adj.get(u).get(f[2]++);
                int v = e[0];
                if (e[1] == parEdge[u]) continue;
                if (disc[v] < 0) {
                    disc[v] = low[v] = t;
                    order[t++] = v;
                    par[v] = u;
                    parEdge[v] = e[1];
                    st.push(new int[]{ v, e[1], 0 });
                } else low[u] = Math.min(low[u], disc[v]);
            } else {
                st.pop();
                size[u] += 1;
                if (par[u] >= 0) {
                    low[par[u]] = Math.min(low[par[u]], low[u]);
                    size[par[u]] += size[u];
                }
            }
        }
        Vector3d cw = b.comWorld(new Vector3d());
        Vector3d dV = new Vector3d(b.v).sub(before[0]), dW = new Vector3d(b.w).sub(before[1]);
        double worst = 1;
        int worstChild = -1;
        Vector3d pw = new Vector3d(), tmp = new Vector3d();
        for (int i = 0; i < n; i++) {
            if (i == root || disc[i] < 0 || low[i] <= disc[par[i]]) continue;     // не місток
            int lo = disc[i], hi = disc[i] + size[i];
            Part pc = b.parts.get(i), pp = b.parts.get(par[i]);
            // обрубок над зарубкою — та сама деревина, що й колода над ним (Fij, 21.11: обрубок відламувався, падав окремо й
            // лягав «стоячи» купою біля стовбура): цей стик не ламається
            if (pc.kind == Part.PIECE && pp.kind == Part.BLOCK && !pp.leaf || pp.kind == Part.PIECE && pc.kind == Part.BLOCK && !pc.leaf) continue;
            Vector3d joint = b.toWorld((pc.c.x + pp.c.x) / 2, (pc.c.y + pp.c.y) / 2, (pc.c.z + pp.c.z) / 2, new Vector3d());
            Vector3d dL = new Vector3d();
            for (int k = 0; k < n; k++) {
                Part p = b.parts.get(k);
                if (p.gone) continue;
                int o = b.owner.length > k ? b.owner[k] : k;
                if (disc[o] < lo || disc[o] >= hi) continue;
                b.toWorld(p.c.x, p.c.y, p.c.z, pw);
                Vector3d r = new Vector3d(pw).sub(joint);
                Vector3d dv = new Vector3d(dW).cross(tmp.set(pw).sub(cw)).add(dV);
                dv.y += GRAVITY * dt;                                     // вага — не з стику
                dL.add(r.cross(dv).mul(p.mass));
            }
            for (Contact c : cs) {
                if (c.a != b || c.dead || c.pa < 0) continue;
                int o = b.owner.length > c.pa ? b.owner[c.pa] : c.pa;
                if (disc[o] < lo || disc[o] >= hi) continue;
                Vector3d jc = new Vector3d(c.n).mul(c.jn).fma(c.jt1, c.t1).fma(c.jt2, c.t2);
                dL.sub(new Vector3d(c.p).sub(joint).cross(jc));
            }
            double m = dL.length() / dt;
            boolean wk = false;
            for (int e = 0; e < b.ea.length; e++)
                if (b.ea[e] == i && b.eb[e] == par[i] || b.eb[e] == i && b.ea[e] == par[i]) { wk = b.weak[e]; break; }
            double ratio = m / (JOINT_STRENGTH * (wk ? JOINT_WEAK : 1));
            if (ratio > worst) { worst = ratio; worstChild = i; }
        }
        if (worstChild < 0) return;
        BitSet side = new BitSet();
        int lo = disc[worstChild], hi = disc[worstChild] + size[worstChild];
        for (int k = 0; k < n; k++) {
            if (b.parts.get(k).gone) continue;
            int o = b.owner.length > k ? b.owner[k] : k;
            if (disc[o] >= lo && disc[o] < hi) side.set(k);
        }
        WoodBodyEntity owner = entityOf(b);
        if (owner == null) return;
        brokeThisTick.add(b);
        Part pc = b.parts.get(worstChild);
        Vector3d at = b.toWorld(pc.c.x, pc.c.y, pc.c.z, new Vector3d());
        RigidBody piece = b.split(side);
        owner.partsChanged();
        WoodBodyEntity e = new WoodBodyEntity(level, piece, owner.kind);
        level.addFreshEntity(e);
        add(e);
        level.playSound(null, BlockPos.containing(at.x, at.y, at.z), com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 1.5F, 0.75F);
        level.playSound(null, BlockPos.containing(at.x, at.y, at.z), com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 1.5F, 0.8F);
        BlockState chips = pc.state != null ? pc.state : Blocks.OAK_LOG.defaultBlockState();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, chips), at.x, at.y, at.z, 20, 0.3, 0.3, 0.3, 0.1);
    }

    private WoodBodyEntity entityOf(RigidBody b) {
        for (WoodBodyEntity e : bodies) if (e.body == b) return e;
        return null;
    }

    // ---------- листя ----------

    private void crushLeaf(RigidBody b, int i, Vector3d at) {
        Part p = b.parts.get(i);
        if (p.gone) return;
        p.gone = true;
        b.dirty = true;
        WoodBodyEntity e = entityOf(b);
        if (e != null) e.partsChanged();
        BlockPos pos = BlockPos.containing(at.x, at.y + LEAF_R, at.z);
        if (p.state != null && p.state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock && level.random.nextFloat() < 0.5F)
            Block.dropResources(p.state, level, pos, null);
        if (p.state != null && level.random.nextInt(3) == 0)
            level.sendParticles(com.gigongibus.hungrycows.fell.Felling.leafFx(p.state, ParticleTypes.BLOCK), at.x, at.y + LEAF_R, at.z, 4, 0.3, 0.3, 0.3, 0.05);
    }

    // ---------- гупання ----------

    private void thud(Contact c) {
        if (!c.a.hinged) c.a.landed = true;
        WoodBodyEntity e = entityOf(c.a);
        if (e == null) return;
        double energy = -c.vn0 * c.a.mass;
        e.impact(c.p, -c.vn0, energy, c.block);
    }

    // ---------- істоти ----------

    /**
     * Після кроку (рамки частин уже на місці): кого зачепило швидке тіло — удар; хто опинився всередині твердої рамки (тіло на
     * нього наїхало) — виштовхнути одразу на поверхню (на колоду, якщо невисоко, інакше вбік), без «пружини», що трясла б екран;
     * хто йде на легке тіло — штовхає його. Fij (20.11): «гравець в'язне в дереві, тяжко вибратись, екран бігає вгору-вниз» — раніше
     * сервер щотіку підкидав гравцю швидкість, а гравець (рух рахується в нього) з нею боровся.
     */
    void entities(WoodBodyEntity owner) {
        RigidBody b = owner.body;
        double[] bb = b.aabb();
        AABB box = new AABB(bb[0], bb[1], bb[2], bb[3], bb[4], bb[5]).inflate(0.1);
        List<Entity> list = level.getEntities(owner, box, x -> x instanceof LivingEntity || x instanceof net.minecraft.world.entity.item.ItemEntity);
        if (list.isEmpty()) return;
        Vector3d cw = b.comWorld(new Vector3d()), lp = new Vector3d(), vp = new Vector3d();
        double weight = Math.max(0.5, Math.min(3, Math.sqrt(b.mass / 5)));
        for (Entity en : list) {
            if (en instanceof Player pl && pl.isSpectator()) continue;
            AABB eb = en.getBoundingBox();
            Vector3d center = new Vector3d(eb.getCenter().x, eb.getCenter().y, eb.getCenter().z);
            b.velAt(center, cw, vp);
            double speed = vp.length();
            Vec3 ev = en instanceof Player ? new Vec3(en.getX() - en.xo, en.getY() - en.yo, en.getZ() - en.zo) : en.getDeltaMovement();
            Vector3d evd = new Vector3d(ev.x * 20, ev.y * 20, ev.z * 20);
            // 1) удар — лише швидке тіло, за справжнім (повернутим) бруском
            // свого коня колода на мотузці не б'є (Fij: «б'є коня до смерті»)
            if (speed > HIT_MIN && en instanceof LivingEntity le && !(en instanceof Player pl && pl.isCreative()) && !en.getUUID().equals(owner.ropeHorse) && en != owner.dragger) {
                b.toLocal(center, lp);
                double hw = eb.getXsize() / 2, hh = eb.getYsize() / 2;
                for (Part p : b.hard()) {
                    if (p.gone) continue;
                    boolean touch = true;
                    for (int a2 = 0; a2 < 3 && touch; a2++) {
                        double e = Math.abs(b.rot.get(a2, 0)) * hw + Math.abs(b.rot.get(a2, 1)) * hh + Math.abs(b.rot.get(a2, 2)) * hw;
                        double d = a2 == 0 ? lp.x - p.c.x : a2 == 1 ? lp.y - p.c.y : lp.z - p.c.z;
                        if (Math.abs(d) - p.h(a2) - e >= 0) touch = false;
                    }
                    if (!touch) continue;
                    long now = level.getGameTime();
                    String key = en.getUUID() + ":" + owner.getId();
                    Long last = hitTimes.get(key);
                    if (last == null || now - last >= HIT_COOLDOWN) {
                        double rel = new Vector3d(vp).sub(evd).length();
                        float dmg = (float) Math.min(HIT_MAX, HIT_PER_SPEED * rel * weight * (p.leaf ? LEAF_HIT : 1));
                        if (dmg >= 1) {
                            hitTimes.put(key, now);
                            le.hurt(level.damageSources().fallingBlock(owner), dmg);
                            if (!p.leaf) {
                                en.setDeltaMovement(en.getDeltaMovement().add(vp.x * 0.05 * 0.6, Math.max(0, vp.y) * 0.05 * 0.6 + 0.1, vp.z * 0.05 * 0.6));
                                en.hurtMarked = true;
                            }
                        }
                    }
                    break;
                }
            }
            // 2) застрягла в тілі (тіло наїхало) — виштовхує сам крок істоти (`BodyCollision`), тут нічого
            // 3) істота йде на легке тіло — штовхає його (лише вбік; хто стоїть зверху — не тисне)
            // розкладене руками й спокійне — не розштовхується ногами (Fij, 24.12: лежить, як поклав)
            if (!(en instanceof net.minecraft.world.entity.item.ItemEntity) && !(owner.laid && b.asleep) && b.mass < PUSHABLE_MASS && BodyCollision.standsOn(en) != owner) {
                AABB reach = eb.inflate(0.06, -0.05, 0.06);
                for (Part p : b.hard()) {
                    if (p.gone || p.leaf || !BodyCollision.overlaps(reach, owner, p, -1)) continue;
                    double hx = evd.x - vp.x, hz = evd.z - vp.z;
                    Vector3d pc = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                    double tx = pc.x - center.x, tz = pc.z - center.z;
                    double into = (hx * tx + hz * tz) / Math.max(1e-6, Math.sqrt(tx * tx + tz * tz));
                    if (into > 0.3) {
                        double em = eb.getXsize() * eb.getYsize() * eb.getZsize() * ENTITY_DENSITY;
                        double len = Math.sqrt(hx * hx + hz * hz);
                        Vector3d j = new Vector3d(hx / len, 0, hz / len).mul(into * em);
                        b.impulse(j, pc, cw);
                        if (b.asleep && j.length() * b.invMass > 0.05) { b.asleep = false; b.still = 0; }
                    }
                    break;
                }
            }
        }
    }

    private final Map<String, Long> hitTimes = new HashMap<>();

    /** Трава, квіти, сніг на шляху колод — трощить */
    void crushPlants(WoodBodyEntity owner) {
        RigidBody b = owner.body;
        if (b.v.lengthSquared() + b.w.lengthSquared() * b.radius * b.radius < 0.25) return;
        Vector3d p = new Vector3d();
        int n = 0;
        for (Part part : b.hard()) {
            if (part.gone || part.leaf || part.samples == null) continue;
            for (int k = 0; k < part.samples.length && n < LEAF_CHECKS; k += 3) {
                b.toWorld(part.samples[k], part.samples[k + 1], part.samples[k + 2], p);
                BlockPos pos = BlockPos.containing(p.x, p.y, p.z);
                BlockState s = level.getBlockState(pos);
                if (s.isAir() || !s.getFluidState().isEmpty() || s.is(BlockTags.SNOW)) continue;      // сніг не зникає: по ньому тягнуть (Fij, 27.12)
                if (s.is(BlockTags.LEAVES)) {
                    // Fij (1.01): листя інших дерев ламається там, де його зачепило; поволі (дерево лише хилиться, його тягнуть) — крона
                    // того, що стоїть, ціла. Забирати чуже листя з собою (24.12) — ні, як було
                    if (owner.brushed.contains(pos.asLong())) continue;
                    if (speedAt(b, p) < LEAF_SPEED && com.gigongibus.hungrycows.fell.TreeShape.standingLeaf(level, pos, q -> FallenLogs.get(level).isFallen(level, q))) continue;
                    owner.brushed.add(pos.asLong());
                    level.destroyBlock(pos, level.random.nextFloat() < LEAF_DROP);
                    b.v.mul(LEAF_BRAKE);
                    b.w.mul(LEAF_BRAKE);
                    n++;
                } else if (s.canBeReplaced() || s.getCollisionShape(level, pos).isEmpty() && s.getDestroySpeed(level, pos) >= 0) {   // і таблички, прапори (Fij «ламати речі»)
                    level.destroyBlock(pos, true);
                    n++;
                }
            }
        }
        // крона об крону: гілля, що летить, обламує частину чужого листя
        for (Part part : b.parts) {
            if (part.gone || !part.leaf || n >= LEAF_CHECKS) continue;
            b.toWorld(part.c.x, part.c.y, part.c.z, p);
            BlockPos pos = BlockPos.containing(p.x, p.y, p.z);
            if (!level.getBlockState(pos).is(BlockTags.LEAVES) || speedAt(b, p) < LEAF_SPEED || !owner.brushed.add(pos.asLong())) continue;
            if (level.random.nextFloat() >= LEAF_BY_LEAF) continue;
            level.destroyBlock(pos, level.random.nextFloat() < LEAF_DROP);
            n++;
        }
    }

    /** Швидкість точки тіла p (бл./с) */
    private static double speedAt(RigidBody b, Vector3d p) {
        return b.velAt(p, b.comWorld(new Vector3d()), new Vector3d()).length();
    }

    /** Чи стоїть тут сплячий бік (для тестів) */
    public static Vec3 vec(Vector3d v) {
        return new Vec3(v.x, v.y, v.z);
    }
}
