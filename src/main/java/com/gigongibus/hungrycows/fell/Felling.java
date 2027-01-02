package com.gigongibus.hungrycows.fell;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.Wind;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.PhysicsWorld;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import org.joml.Vector3d;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ПАДІННЯ ДЕРЕВА (Fij, 19.11: «як Tree Physics, але в десятки разів краще: смак, тяжкість дерева, його руйнівна сила»).
 * Дуб і ялина (Fij, 20.11: «додай ще сосну»; сосни в грі немає). Нижню колоду стовбура рубають нашою розрубкою (затиснув ЛКМ сокирою, шкала сили) — лише горизонтально: кожен удар
 * вибирає дерево там, куди дивишся, і з того боку, де стоїш (`Notch`; обходити по колу швидше). Вирубано ¾ перерізу — дерево тріщить і падає цілком — фізичним тілом (`phys/WoodBodyEntity`):
 * у бік глибшої зарубки, трохи туди, куди нахилена крона, і за вітром. Лишається пень.
 */
public final class Felling {
    private Felling() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // Fij (25.12): «ходити вкруг дерева і довго його рубати» — що вибирає один удар, рахує `Notch`
    public static final float FELL_DEPTH = 12;       // вирубано 12/16 (¾) перерізу стовбура — дерево падає
    public static final float GIVE_FROM = 10;        // уже з 10/16 може не витримати від самого удару …
    public static final float GIVE_CHANCE = 0.3F;    // … шанс росте від 0 до 30% за удар
    // Fij (25.12): «якщо залишити дерево наполовину дорубане, з часом воно впаде»
    public static final float WEAK_DEPTH = 8;        // з половини перерізу стовбур уже не вічний …
    public static final int WEAK_TICKS = 4800, WEAK_TICKS_DEEP = 300;    // … на половині стоїть близько 4 хв, майже дорубане — 15 с (±40%)
    public static final float WEAK_WIND = 0.5F, WEAK_STORM = 1F;         // вітер — у півтора раза швидше, гроза — ще на стільки ж удвічі
    public static final int WARN_TICKS = 160;        // за 8 с до падіння тріщить і сипле листям
    public static final int WEAK_PLAYER = 64;        // само падає, лише коли гравець ближче 64 бл. (щоб було кому побачити)
    // Fij (25.12): тирса — частинками, а не шматками (`client/SawdustParticle`)
    public static final int DUST_MIN = 8, DUST_POWER = 22;               // стільки частинок за удар: 8, за повний — ще 22
    public static final double DUST_BACK = 0.09, DUST_SIDE = 0.08, DUST_UP = 0.1;    // летять до гравця, убік і вгору (бл./тік)
    public static final float AXE_BASE = 0.5F, AXE_PER_SPEED = 1 / 12F;   // сокира: ×(0,5 + швидкість/12) — дерев'яна 0,67, кам'яна 0,83, залізна 1, алмазна 1,17, незеритова 1,25
    public static final float AXE_PER_EFFICIENCY = 0.06F;                 // «Ефективність»: +6% за рівень
    public static final int TOUGH_FROM = 8;          // дерево понад 8 колод рубати довше …
    public static final float TOUGH_PER_LOG = 0.04F, TOUGH_MAX = 1.7F;    // … на 4% за кожну колоду, до ×1,7
    // Fij (30.12): велетень (велика ялина, темний дуб) — стовбур 2×2, одна зарубка на всі 4 колоди; рубати справжні 7–10 хвилин
    public static final float TOUGH_GIANT = 3.2F;    // удар вибирає у стільки разів менше (залізною сокирою — близько 230–330 повних ударів)
    public static final float GIVE_GIANT = 0.12F;    // ударів багато — кожен валить завчасно вдесятеро рідше
    public static final float STAND_GIANT = 5;       // підрубане наполовину стоїть у 5 разів довше: ~20 хв, майже дорубане — ~75 с
    public static final float TIRED_GIANT = 0.08F;   // один удар стомлює вдвічі менше (усе дерево — близько 6 голоду)
    public static final float STUCK_GIANT = 0.4F;    // і сокира застрягає рідше: ×0,4
    public static final double GIANT_KICK = 0.35;    // велетень хилиться поволі: спершу втричі повільніше за звичайне дерево …
    public static final double GIANT_MASS = 20;      // … від 20 т
    public static final float TIRED = 0.16F;         // повний удар стомлює, як 1,6 удару мечем: ціле дерево — близько 1 голоду
    // Fij (25.12): підрубане з одного боку можна штовхати кулаком з іншого — впаде швидше
    public static final int PUSH_EVERY = 8;          // штовхати не частіше, ніж раз на 0,4 с
    public static final float PUSHES_HALF = 14, PUSHES_DEEP = 3;         // скільки поштовхів звалять: підрубане наполовину — 14, майже дорубане — 3
    public static final float PUSH_WRONG = 0.5F;     // штовхає з боку зарубки — удвічі довше (було 0,15 — виходило «ніколи»; Fij, 26.12), і впаде від гравця
    public static final float PUSH_CALM = 1F / 500;  // перестав — розхитане заспокоюється за ~25 с …
    public static final int PUSH_CALM_AFTER = 40;    // … але не раніше, ніж за 2 с після останнього поштовху
    public static final float PUSH_STAND = 0.12F;    // і кожен поштовх скорочує час, поки впаде само, на 12%
    public static final double SWAY = 0.12;          // рубане з одного боку падає до зарубки: крона й вітер відхиляють не більше, ніж на ~7° (Fij, 26.12)
    public static final float PUSH_TIRED = 0.1F;     // стомлює
    public static final double STRAIGHT = 0.8;       // лягає трохи рівніше вздовж блоків: від відхилення лишається 80% (було 35% — Fij, 26.12: «не падає по зрубу»; у ряд його ставить `Lattice`)
    public static final int MIN_AT = 1, MAX_AT = 15; // висота розрубу в колоді (пікс.): будь-яка (Fij, 26.12: «рубати де завгодно»; було 3–13)
    public static final int SLIDE_LOGS = 4;          // голий верх до 4 колод над зарубкою, упавши, з'їжджає з пня геть, а не спирається на нього навскіс (`WoodBodyEntity.slideOff`)
    public static final double SLICE_SPEED = 1.2;    // відрубане від пня відсувається від гравця (бл./с)
    public static final int DEFAULT_AT = 5;          // спершу рамка низько — пень невисокий
    public static final double NOTCH_WEIGHT = 1.0;   // напрям падіння: бік зарубки …
    public static final double LEAN_WEIGHT = 0.6;    // … + нахил крони (на кожен блок зсуву центру ваги) …
    public static final double WIND_WEIGHT = 0.25;   // … + вітер
    public static final int WEAR_EVERY = 5;          // сокира −1 за кожен п'ятий удар (ударів тепер близько 25)
    // Fij (20.11, «реальна фізика»): дерево хилиться на «шарнірі» — недорубаних волокнах — і відривається від пня
    public static final double HINGE_RELEASE_DEG = 70;   // волокна рвуться, коли стовбур чи гілка торкнулись землі, або з 70° … (було 33° — далі дерево крутило крону вбік, підстрибувало на пні й падало назад; Fij, 26.12)
    public static final double HINGE_PER_PX = 3;         // … +3° за кожен недорубаний піксель (товща зарубка тримає довше)
    public static final double KICK_ALPHA = 0.6;         // поки центр ваги не перейшов через край пня — хилиться з таким прискоренням (рад/с²; Fij 25.12 «довго не падає»: було 0,25)
    // Як на відео Fij (1.01): волокна рвуться, зруб поволі відкривається ривками — і лише тоді дерево пішло. Було: будь-яке дерево на землі за 2 с
    public static final double OPEN_BASE = 1.4, OPEN_PER_DOUBLE = 0.6, OPEN_MASS = 6;   // 6 т відкривається 1,4 с, удвічі важче — на 0,6 с довше (велетень 73 т — 3,6 с) …
    public static final double OPEN_MIN = 1.0, OPEN_MAX = 4.0;                           // … межі (с)
    public static final double OPEN_TO_DEG = 9;          // до такого нахилу; далі падає вагою
    public static final double START_OMEGA = 0.07;       // з чого починає (рад/с) — тріщить і хилиться (було 0,03)

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, HungryCowsMod.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, HungryCowsMod.MODID);

    public static final RegistryObject<Block> FELLING_CUT = HungryCowsMod.BLOCKS.register("felling_cut", () ->
            new FellingCutBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0F).sound(SoundType.WOOD).noOcclusion().dynamicShape()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<FellingCutBlockEntity>> FELLING_CUT_BE = BLOCK_ENTITIES.register("felling_cut", () ->
            BlockEntityType.Builder.of(FellingCutBlockEntity::new, FELLING_CUT.get()).build(null));

    public static final RegistryObject<net.minecraft.core.particles.ParticleType<BlockParticleOption>> SAWDUST =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("sawdust", () -> new net.minecraft.core.particles.ParticleType<>(false, BlockParticleOption.DESERIALIZER) {
                @Override
                public com.mojang.serialization.Codec<BlockParticleOption> codec() {
                    return BlockParticleOption.codec(this);
                }
            });

    /** Курява й бризки, коли дерево гупнуло (Fij, 1.01, відео) — `client/TreeFall` */
    public static final RegistryObject<net.minecraft.core.particles.SimpleParticleType> HAZE =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("haze", () -> new net.minecraft.core.particles.SimpleParticleType(false));
    public static final RegistryObject<net.minecraft.core.particles.SimpleParticleType> SPRAY =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("spray", () -> new net.minecraft.core.particles.SimpleParticleType(false));

    /** Листок дуба, що падає (Fij, 26.12, 9 текстур) — `client/OakLeafParticle` */
    public static final RegistryObject<net.minecraft.core.particles.SimpleParticleType> OAK_LEAF =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("oak_leaf", () -> new net.minecraft.core.particles.SimpleParticleType(false));

    /** Глиця ялини, що падає (Fij, 27.12, 3 текстури) — той самий `client/OakLeafParticle` зі своїми числами */
    public static final RegistryObject<net.minecraft.core.particles.SimpleParticleType> SPRUCE_NEEDLE =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("spruce_needle", () -> new net.minecraft.core.particles.SimpleParticleType(false));

    /** Чим сиплеться крона: дуб — листками Fij, ялина — глицею Fij, решта — старими частинками гри old */
    public static net.minecraft.core.particles.ParticleOptions leafFx(BlockState leaf, net.minecraft.core.particles.ParticleType<BlockParticleOption> old) {
        return leaf.is(Blocks.OAK_LEAVES) ? OAK_LEAF.get() : leaf.is(Blocks.SPRUCE_LEAVES) ? SPRUCE_NEEDLE.get() : new BlockParticleOption(old, leaf);
    }

    public static void init() {
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
        ENTITIES.register(bus);
    }

    // ---------- що можна валити ----------

    /**
     * Колода дерева, що стоїть (дуб, ялина; і обтесана), — БУДЬ-ЯКА: низ, середина, верхівка стовбура, гілка (Fij, 26.12: «немає
     * обмежень у рубці, почати можна де завгодно і скільки завгодно») — або вже почата зарубка. Стовп будинку без листя — ні.
     */
    public static boolean isTrunk(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) return !be.felled();
        String wood = TreeShape.woodAt(level, pos);
        if (wood == null) return false;
        // лежить на землі, а не на іншій колоді дерева, — повалена чи поставлена, рубається як колода
        if (s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y && !TreeShape.logAt(level, pos.below(), wood)
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false;
        return cachedScan(level, pos);
    }

    /** Пень чи цурпалок гілки, від якого ще можна відрубати (Fij, 26.12: «скільки завгодно»); Shift + ЛКМ чи по зрізу — ламається сокирою */
    public static boolean isStump(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.stumpChops();
    }

    /** Поперек чого рубають це місце дерева: стовбур — угору, гілка — уздовж неї */
    public static Direction.Axis cutAxis(BlockGetter level, BlockPos pos) {
        return TreeShape.axisAt(level, pos);
    }

    /** Вид дерева стовбура / зарубки */
    public static String woodAt(BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) return be.wood();
        String w = TreeShape.woodAt(level, pos);
        return w == null ? "oak" : w;
    }

    // огляд дерева — недешевий; клієнт питає щотіку, поки дивишся на стовбур
    private record Seen(BlockGetter level, BlockPos pos, long time, boolean tree) {}
    // у грі для одного гравець і сервер — різні потоки: у кожного свій запис, інакше один підміняв відповідь іншому
    private static final ThreadLocal<Seen> SEEN = new ThreadLocal<>();

    private static boolean cachedScan(BlockGetter level, BlockPos pos) {
        long now = level instanceof Level l ? l.getGameTime() : 0;
        Seen s = SEEN.get();
        if (level instanceof ServerLevel || s == null || s.level != level || !s.pos.equals(pos) || now - s.time >= 20 || now < s.time)
            SEEN.set(s = new Seen(level, pos.immutable(), now, TreeShape.scan(level, pos) != null));
        return s.tree;
    }

    /** Колода дерева, по якій ударили зубилом, стає колодою, на якій видно вирізане */
    public static FellingCutBlockEntity carvable(ServerLevel level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity)) {
            Vec3 to = player.position().subtract(Vec3.atCenterOf(pos));
            startCut(level, pos, Direction.getNearest(to.x, 0, to.z), 8);
        }
        return level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? be : null;
    }

    /** Вирізано до самого стику колод (hi — угорі): і сусідня колода малюється наша — у заглибині видно свіже дерево, а не торець з кільцями */
    public static void openSeam(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, boolean hi) {
        BlockPos n = pos.relative(be.axis(), hi ? 1 : -1);
        if (goesOn(level, pos, be, hi) && !(level.getBlockEntity(n) instanceof FellingCutBlockEntity)) startCut(level, n, be.side(), 8);
    }

    /** Зубилом обстругали з усіх боків майже до серцевини — верх падає (Fij, 1.01: «якщо сильно і цілу колоду підстригти, то й воно впаде») */
    public static void chiselled(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        if (TreeShape.quad(level, pos) != null) return;                    // серцевина велетня вдвічі ширша, ніж дістає зубило
        int y = be.thinnest(com.gigongibus.hungrycows.chop.Chiseling.FALL);
        if (y < 0) return;
        be.trimmed(y);
        if (!be.felled()) { if (readyToFall(level, pos, 0)) fell(level, pos, be); return; }
        WoodBodyEntity.spawnPiece(level, be.slice(), new Vector3d(pos.getX(), pos.getY() + 0.02, pos.getZ()), new Vector3d(), new Vector3d());
    }

    private static void startCut(Level level, BlockPos pos, Direction side, int at) {
        String wood = woodAt(level, pos);
        TreeShape t = TreeShape.scan(level, pos);
        float tough = t == null ? 1 : Math.min(TOUGH_MAX, 1 + TOUGH_PER_LOG * Math.max(0, t.logs.size() + 1 - TOUGH_FROM));
        WoodPiece log = Chopping.pieceOfLog(level.getBlockState(pos));
        Direction.Axis axis = cutAxis(level, pos);
        if (level instanceof ServerLevel l) com.gigongibus.hungrycows.weight.WetLogs.take(l, pos);
        level.setBlock(pos, FELLING_CUT.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be)
            be.start(side, Math.max(MIN_AT, Math.min(MAX_AT, at)), wood, tough, axis, log != null && !log.anyBark());
    }

    /** Та сама колода йде далі вздовж осі (hi — угору) — клин може розкритись через стик */
    private static boolean goesOn(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, boolean hi) {
        if (be.felled() && hi != be.hiStays()) return false;
        BlockPos n = pos.relative(be.axis(), hi ? 1 : -1);
        return be.wood().equals(TreeShape.woodAt(level, n)) && cutAxis(level, n) == be.axis()
                && !(level.getBlockEntity(n) instanceof FellingCutBlockEntity o && o.felled());
    }

    /** Зарубка розкривається через стик колод (Fij, 26.12: «дерево — одне ціле»): її край вирізається й у сусідній колоді */
    static void spread(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        spread(level, pos, be, goesOn(level, pos, be, true), goesOn(level, pos, be, false));
    }

    private static void spread(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, boolean up, boolean down) {
        be.open(up, down);
        for (int k = 0; k < 2; k++) {
            boolean hi = k == 0;
            if (!(hi ? up : down)) continue;
            BlockPos n = pos.relative(be.axis(), hi ? 1 : -1);
            if (!(level.getBlockEntity(n) instanceof FellingCutBlockEntity) && be.crosses(hi)) startCut(level, n, be.side(), 8);
            if (!(level.getBlockEntity(n) instanceof FellingCutBlockEntity o)) continue;
            o.share(be, hi ? -16 : 16);
            be.share(o, hi ? 16 : -16);
        }
    }

    public static final int HOLD_LOGS = 2;           // зламали одну з 4 колод велетня: поки на тому рівні стоїть хоч 2 — тримається

    /** Замість колоди pos порожньо, та решта колод велетня ще тримає дерево над нею */
    public static boolean held(ServerLevel level, BlockPos pos) {
        BlockPos[] up = TreeShape.quad(level, pos.above());
        int n = 0;
        if (up != null) for (BlockPos c : up) if (c != null && TreeShape.woodAt(level, c.below()) != null
                && !(level.getBlockEntity(c.below()) instanceof FellingCutBlockEntity f && f.felled())) n++;
        return n >= HOLD_LOGS;
    }

    /** Колоди велетня із зарубкою на тій самій висоті, що й у pos (де не було — з'являється); null — звичайне дерево */
    private static FellingCutBlockEntity[] giant(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        BlockPos[] at = be.axis() == Direction.Axis.Y ? TreeShape.quad(level, pos) : null;
        if (at == null) return null;
        FellingCutBlockEntity[] q = new FellingCutBlockEntity[4];
        int me = 0;
        for (int i = 0; i < 4; i++) if (at[i] != null) {
            if (at[i].equals(pos)) me = i;
            if (!(level.getBlockEntity(at[i]) instanceof FellingCutBlockEntity)) startCut(level, at[i], be.side(), be.at());
            q[i] = level.getBlockEntity(at[i]) instanceof FellingCutBlockEntity b ? b : null;
        }
        be.join(q, me, TOUGH_GIANT);
        return q;
    }

    /** Після удару зарубка велетня однакова в усіх його колодах — і вгорі, і внизу розкривається разом */
    private static void spreadGiant(ServerLevel level, FellingCutBlockEntity be, FellingCutBlockEntity[] q) {
        be.mirror(q);
        boolean up = true, down = true;
        for (FellingCutBlockEntity b : q) if (b != null) {
            up &= goesOn(level, b.getBlockPos(), b, true);
            down &= goesOn(level, b.getBlockPos(), b, false);
        }
        for (FellingCutBlockEntity b : q) if (b != null) {
            spread(level, b.getBlockPos(), b, up, down);
            b.changed();
        }
    }

    /** Удар сокирою по стовбуру (з `Chopping.chop`): зарубка глибшає; досить глибока — дерево падає */
    public static Chopping.Result cut(ServerLevel level, Player player, BlockPos pos, int at, float power) { return cut(level, player, pos, at, power, null); }

    /** hit — точка, у яку гравець цілиться (з його гри); null — за його поглядом */
    public static Chopping.Result cut(ServerLevel level, Player player, BlockPos pos, int at, float power, Vec3 hit) {
        boolean stump = isStump(level, pos);
        if (!stump && !isTrunk(level, pos)) return Chopping.Result.NONE;
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity)) {
            Vec3 to = player.position().subtract(Vec3.atCenterOf(pos));
            startCut(level, pos, Direction.getNearest(to.x, 0, to.z), at);
        }
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity be)) return Chopping.Result.NONE;
        be.aim(at);
        FellingCutBlockEntity[] quad = giant(level, pos, be);
        BlockPos org = quad == null ? pos : pos.offset(-(be.quadrant() & 1), 0, -(be.quadrant() >> 1));      // звідки рахуються пікселі перерізу
        power = Math.max(0, Math.min(1, power));
        // куди влучив: звідки гравець дивиться і куди (лише горизонтально) — у пікселях перерізу
        Vec3 look = Vec3.directionFromRotation(0, player.getYRot()), aim = player.getLookAngle();
        if (hit != null) {
            Vec3 to = hit.subtract(player.getEyePosition()), flat = to.multiply(1, 0, 1);
            if (to.lengthSqr() > 1e-4) aim = to.normalize();
            if (flat.lengthSqr() > 1e-4) look = flat.normalize();
        }
        float force = Notch.CHIP * (Notch.CHIP_WEAK + (1 - Notch.CHIP_WEAK) * power) * axeSpeed(Chopping.axe(player)) / be.tough();
        boolean branch = be.axis() != Direction.Axis.Y, tall = !branch && swing(player, pos.getY() + be.at() / 16.0) != Swing.SIDE;
        int hand = branch || tall ? 0 : Chopping.left(player) ? -1 : 1;
        Vec3 from = branch ? be.toLog(player.getEyePosition().subtract(pos.getX(), pos.getY(), pos.getZ()).scale(16)) : null, along = branch ? be.dirToLog(aim) : null;
        int strong = strength(Chopping.axe(player));
        net.minecraft.world.phys.Vec2 chip = null;
        for (int i = 0; i < (strong >= STRENGTH_MAX ? ONE_HIT_TRIES : 1) && (i == 0 || be.depth() < FELL_DEPTH); i++) {
            // сильніша сокира вибирає більше, але не більше, ніж треба, щоб упало (інакше від зрубу нічого б не лишилось)
            float need = (float) Math.ceil((FELL_DEPTH - be.depth()) * (quad == null ? 16 : 64)), now = strong <= 1 ? force : Math.max(Math.min(force, need), Math.min(strong >= STRENGTH_MAX ? need : force * strong, need));
            var one = branch ? be.strike(from.x, from.z, along.x, along.z, now, 0, false, level.random)
                    : be.strike((player.getX() - org.getX()) * 16, (player.getZ() - org.getZ()) * 16, look.x, look.z, now, hand, tall, level.random);
            if (chip == null) chip = one;
        }
        if (quad != null) spreadGiant(level, be, quad);
        if (chip != null && branch) {
            Vec3 c = be.fromLog(new Vec3(chip.x, be.at(), chip.y)).scale(1 / 16.0).add(pos.getX(), pos.getY(), pos.getZ());
            sawdust(level, be.wood(), c.subtract(player.getLookAngle().scale(0.35)), look, power);
        } else if (chip != null) {
            // тріски летять з місця удару назад, до гравця
            Vec3 at0 = new Vec3(org.getX() + chip.x / 16, pos.getY() + be.at() / 16.0, org.getZ() + chip.y / 16);
            Vec3 out = at0.subtract(look.scale(0.35)).add(0, 0.05, 0);
            sawdust(level, be.wood(), out, look, power);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, WoodPiece.block(be.wood(), false).defaultBlockState()),
                    out.x, out.y, out.z, 2, 0.1, 0.05, 0.1, 0.05);
        }
        level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CHOP.get(), SoundSource.BLOCKS, 1F, 0.7F + power * 0.3F);
        player.swing(Chopping.axeHand(player), true);
        player.causeFoodExhaustion((quad == null ? TIRED : TIRED_GIANT) * power);
        if (!player.getAbilities().instabuild && be.hits() % WEAR_EVERY == 0)
            Chopping.wear(player, 1);
        com.gigongibus.hungrycows.axe.HandAxe.splinter(player);          // шорсткий держак — часом скалка
        boolean gives = be.depth() >= FELL_DEPTH
                || !bare(level, pos) && level.random.nextFloat() < GIVE_CHANCE * (quad == null ? 1 : GIVE_GIANT) * power * (be.depth() - GIVE_FROM) / (FELL_DEPTH - GIVE_FROM);
        if (stump) {
            if (!gives) return Chopping.Result.STUCK;
            level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.SPLIT.get(), SoundSource.BLOCKS, 1F, 0.9F);
            Vector3d out = new Vector3d(look.x, 0.5, look.z).mul(SLICE_SPEED);
            if (quad != null) { sliceGiant(level, be, quad, out.mul(0.5)); return Chopping.Result.CLEAN; }
            WoodBodyEntity.spawnPiece(level, be.slice(), new Vector3d(pos.getX(), pos.getY() + 0.02, pos.getZ()), out, new Vector3d());
            return Chopping.Result.CLEAN;
        }
        if (!gives || !readyToFall(level, pos, be.depth() >= FELL_DEPTH ? FELL_DEPTH : GIVE_FROM)) {
            if (be.depth() > FELL_DEPTH * 0.6F) {        // уже тріщить — попередження
                level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 0.6F, 0.8F);
                shedLeaves(level, pos, 6);
            }
            if (!branch && !tall && (quad == null || AxeStuck.testChance >= 0 || level.random.nextFloat() < STUCK_GIANT)) AxeStuck.roll(level, player, pos, power, be.depth());
            return Chopping.Result.STUCK;
        }
        fell(level, pos, be);
        return Chopping.Result.CLEAN;
    }

    public static final float NOTHING = 0.05F;       // від чверті стовбура лишилось менше 5% — її вже немає

    private static void piece(RigidBody body, WoodPiece w, Vector3d corner) {
        if (w.carve == null || w.carve.quad < 0 || w.carve.filled() >= NOTHING) body.parts.add(Part.piece(w, corner));
    }

    /** Верх пня велетня відрубано — один товстий кругляк з 4 частин */
    private static void sliceGiant(ServerLevel level, FellingCutBlockEntity be, FellingCutBlockEntity[] quad, Vector3d v) {
        RigidBody body = new RigidBody();
        Vector3d o = new Vector3d(be.getBlockPos().getX(), be.getBlockPos().getY() + 0.02, be.getBlockPos().getZ());
        for (FellingCutBlockEntity b : quad) if (b != null) {
            BlockPos p = b.getBlockPos();
            b.same(be);
            piece(body, b.slice(), new Vector3d(p.getX(), p.getY() + 0.02, p.getZ()).sub(o));
        }
        if (body.parts.isEmpty()) return;
        body.pos.set(o);
        body.recompute();
        body.v.set(v);
        level.addFreshEntity(new WoodBodyEntity(level, body, WoodBodyEntity.TREE));
    }

    /** Як дістає до цього місця стовбура: SIDE — збоку, HIGH — над головою, згори вниз, NO — не дістає */
    public enum Swing { SIDE, HIGH, NO }

    // Fij (27.12): «рубати можна максимум в два блоки, на третій гравець починає бити вертикально, а до четвертого не дістає»
    public static final double HIGH_FROM = 2, HIGH_TO = 3;     // від ніг гравця (бл.)
    public static final double HIGH_LAG = 0.3;                 // сервер вірить грі гравця з таким запасом (сходить зі сходинки)

    public static Swing swing(Player p, double y) {
        double up = y - feet(p);
        return up <= HIGH_FROM ? Swing.SIDE : up <= HIGH_TO ? Swing.HIGH : Swing.NO;
    }

    // Fij (30.12): рубати стовбур можна, лише коли стоїш приблизно за блок від нього: ближче сокирою не розмахнешся, далі — не дістанеш.
    // Від середини гравця до кори, рівно вбік (бл.): впритул — 0,3; у сусідньому блоці — 0,5; через блок — 1,5
    public static final double STAND_MIN = 0.7, STAND_MAX = 1.6;
    public static final double STAND_HOLD = 0.12;              // уже замахнувся — стільки ще можна зсунутись (щоб на межі не блимало)
    public static final double STAND_LAG = 0.4;                // сервер вірить грі гравця з таким запасом

    // Fij (31.12): «біля дерева, яке прям добре порубане, можна стояти ближче, і чим більше — тим ближче»: сокира вже йде вглиб зрубу
    public static final float STAND_DEEP_FROM = 2, STAND_DEEP_TO = 9;   // вирубано стільки (з 16; падає з 12): починає пускати ближче … можна й упритул
    public static final double STAND_DEEP = 0.25;                       // упритул до кори — 0,3

    /** Ближче за скільки блоків до кори тут ще не рубають: за найглибшою зарубкою на цій колоді й сусідніх (хоч куди на них цілиться) */
    public static double standMin(BlockGetter level, BlockPos pos) {
        float deep = 0;
        for (int d = -1; d <= 1; d++) if (level.getBlockEntity(pos.above(d)) instanceof FellingCutBlockEntity be)
            for (int i = be.felled() ? 1 : 0; i < be.cuts().size(); i++) deep = Math.max(deep, be.cuts().get(i).depth());   // у пня перша — та, по якій упало
        double k = Math.max(0, Math.min(1, (deep - STAND_DEEP_FROM) / (STAND_DEEP_TO - STAND_DEEP_FROM)));
        return STAND_MIN + (STAND_DEEP - STAND_MIN) * k;
    }

    /** Чи стоїть гравець на такій відстані від стовбура, щоб рубати (гілки рубають згори — там не важливо) */
    public static boolean stands(Player p, BlockGetter level, BlockPos pos, double slack) {
        if (p instanceof net.minecraftforge.common.util.FakePlayer || cutAxis(level, pos) != Direction.Axis.Y) return true;
        double d = gap(p, level, pos);
        return d >= standMin(level, pos) - slack && d <= STAND_MAX + slack;
    }

    /** Від середини гравця до стовбура (велетень — до всіх 4 колод разом), лише вбік */
    public static double gap(Player p, BlockGetter level, BlockPos pos) {
        double x0 = pos.getX(), z0 = pos.getZ(), x1 = x0 + 1, z1 = z0 + 1;
        BlockPos[] quad = TreeShape.quad(level, pos);
        if (quad != null) for (BlockPos q : quad) if (q != null) {
            x0 = Math.min(x0, q.getX()); z0 = Math.min(z0, q.getZ());
            x1 = Math.max(x1, q.getX() + 1); z1 = Math.max(z1, q.getZ() + 1);
        }
        double dx = Math.max(0, Math.max(x0 - p.getX(), p.getX() - x1)), dz = Math.max(0, Math.max(z0 - p.getZ(), p.getZ() - z1));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** На чому стоїть гравець: у стрибку — земля під ним, інакше, підстрибнувши, діставав би вище */
    private static double feet(Player p) {
        if (p.onGround() || p.getAbilities().flying || p.isInWater() || p.onClimbable() || p.isPassenger() || p instanceof net.minecraftforge.common.util.FakePlayer) return p.getY();
        BlockPos b = p.blockPosition();
        for (int i = 0; i <= 2; i++) {
            var s = p.level().getBlockState(b.below(i)).getCollisionShape(p.level(), b.below(i));
            if (!s.isEmpty()) return Math.min(p.getY(), b.getY() - i + s.max(Direction.Axis.Y));
        }
        return p.getY();
    }

    // Fij (31.12): команда `/hungrycows axe <1–100>` — сила сокири в руці: 1 — як у виживанні, 100 — будь-яке дерево з одного удару
    public static final int STRENGTH_MAX = 100;      // між ними — удар вибирає у стільки разів більше
    private static final int ONE_HIT_TRIES = 60;     // сила 100: стільки разів поспіль вибирає за один удар, поки не дорубає
    private static final String STRENGTH = "HcPower";

    public static int strength(net.minecraft.world.item.ItemStack axe) {
        return axe.hasTag() && axe.getTag().contains(STRENGTH) ? Math.max(1, Math.min(STRENGTH_MAX, axe.getTag().getInt(STRENGTH))) : 1;
    }

    public static void strength(net.minecraft.world.item.ItemStack axe, int v) {
        if (v > 1) axe.getOrCreateTag().putInt(STRENGTH, v); else axe.removeTagKey(STRENGTH);
    }

    /** Наскільки швидше рубає ця сокира (залізна — 1) */
    public static float axeSpeed(net.minecraft.world.item.ItemStack axe) {
        return AXE_BASE + AXE_PER_SPEED * axe.getDestroySpeed(Blocks.OAK_LOG.defaultBlockState())
                + AXE_PER_EFFICIENCY * net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(net.minecraft.world.item.enchantment.Enchantments.BLOCK_EFFICIENCY, axe);
    }

    /** Тирса з-під сокири: летить назад до гравця */
    public static void sawdust(ServerLevel level, String wood, Vec3 at, Vec3 look, float power) {
        var rnd = level.random;
        var kind = new BlockParticleOption(SAWDUST.get(), WoodPiece.block(wood, true).defaultBlockState());
        for (int i = DUST_MIN + Math.round(DUST_POWER * power); i > 0; i--) {
            double back = DUST_BACK * (0.2 + 0.8 * rnd.nextDouble()) * (0.4 + 0.6 * power), side = DUST_SIDE * rnd.nextGaussian() * 0.6;
            level.sendParticles(kind, at.x + rnd.nextGaussian() * 0.08, at.y + rnd.nextGaussian() * 0.04, at.z + rnd.nextGaussian() * 0.08, 0,
                    -look.x * back - look.z * side, DUST_UP * rnd.nextDouble(), -look.z * back + look.x * side, 1);
        }
    }

    /** З крони сиплеться листя — дерево здригнулось */
    static void shedLeaves(ServerLevel level, BlockPos pos, int n) {
        for (int i = 0; i < n * 4 && n > 0; i++) {
            BlockPos p = pos.offset(level.random.nextInt(7) - 3, 3 + level.random.nextInt(6), level.random.nextInt(7) - 3);
            BlockState s = level.getBlockState(p);
            if (!s.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
            level.sendParticles(leafFx(s, ParticleTypes.FALLING_DUST), p.getX() + 0.5, p.getY() - 0.1, p.getZ() + 0.5, 1, 0.4, 0, 0.4, 0);
            n--;
        }
    }

    /**
     * Наполовину дорубане дерево (Fij, 25.12): щотіку з блока зарубки. Стоїть тим довше, чим більше цілого дерева лишилось; вітер і
     * гроза пришвидшують; за кілька секунд до падіння тріщить і сипле листям. Далі падає, як від удару, — до глибшої зарубки.
     */
    static void weaken(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        for (int i = 0; i < be.cuts().size() && !be.felled(); i++) {
            be.select(be.cuts().get(i));
            weakenOne(level, pos, be);
        }
    }

    private static void weakenOne(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        if (be.depth() < WEAK_DEPTH) return;
        for (int k = 0; be.giant() && k < be.quadrant(); k++) {              // велетень: час рахує одна з 4 колод
            BlockPos c = pos.offset((k & 1) - (be.quadrant() & 1), 0, (k >> 1) - (be.quadrant() >> 1));
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity o && !o.felled() && o.quadrant() == k) return;
        }
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.bare = bare(level, pos);
        if (be.bare) return;
        if (be.standFor() <= 0) be.standFor(standTicks(be.depth(), level.random) * (be.giant() ? STAND_GIANT : 1));
        if (level.getGameTime() - be.lastPush > PUSH_CALM_AFTER) be.pushed(Math.max(0, be.pushed() - PUSH_CALM));
        float before = be.standFor();
        Wind w = Wind.of(level);
        be.standFor(before - (1 + (w.calm() ? 0 : WEAK_WIND) + (level.isThundering() ? WEAK_STORM : 0)));
        if (be.standFor() > WARN_TICKS) return;
        if ((int) (before / 30) != (int) (be.standFor() / 30)) {
            level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CREAK.get(),
                    SoundSource.BLOCKS, 1F, 0.7F + level.random.nextFloat() * 0.2F);
            shedLeaves(level, pos, 8);
        }
        if (be.standFor() > 0) return;
        be.standFor(1);                                                      // нікого поруч — чекає
        if (level.getGameTime() % 20 != 0 || !level.players().isEmpty()
                && !level.hasNearbyAlivePlayer(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, WEAK_PLAYER)) return;
        if (be.bare = bare(level, pos)) return;
        if (readyToFall(level, pos, WEAK_DEPTH)) fell(level, pos, be);
        else be.standFor(0);                                                 // ще тримають інші стовбури — відлік знову
    }

    /** Вище лише голий стовбур, без крони, — тягнути його донизу нема чому: стоїть, поки не перерубають (Fij, 26.12: пень з двох колод падав сам) */
    static boolean bare(ServerLevel level, BlockPos pos) {
        TreeShape t = TreeShape.scan(level, pos);
        return t == null || !t.branch && t.leaves.isEmpty();
    }

    /** Гравець штовхнув кулаком підрубане дерево (`Pushing`): хитається, тріщить, сипле листям — і врешті падає від нього */
    public static void push(ServerLevel level, Player player, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) || be.felled()) return;
        if (level.getGameTime() - be.lastPush < PUSH_EVERY) return;
        be.lastPush = level.getGameTime();
        be.deepest();
        player.causeFoodExhaustion(PUSH_TIRED);
        level.playSound(null, pos.above(), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.9F, 0.6F);
        TreeShape tree = TreeShape.scan(level, pos);
        if (tree == null || be.depth() < WEAK_DEPTH || be.giant()) return;             // ще міцно стоїть (а велетня руками не розхитати) — лише глухий стук
        double cx = 0, cz = 0;
        for (BlockPos c : tree.cuts) { cx += c.getX() + 0.5; cz += c.getZ() + 0.5; }
        cx /= tree.cuts.size();
        cz /= tree.cuts.size();
        Vec3 dir = new Vec3(cx - player.getX(), 0, cz - player.getZ());
        dir = dir.lengthSqr() < 1e-6 ? Vec3.directionFromRotation(0, player.getYRot()) : dir.normalize();
        Vec3 notch = notchSide(level, tree, cx, cz);
        double one = Math.min(1, notch.length() * 2);                    // рубане по колу — штовхати можна звідки завгодно
        double along = 1 - one + one * (notch.lengthSqr() < 1e-6 ? 1 : (1 + dir.dot(notch.normalize())) / 2);
        float k = PUSH_WRONG + (1 - PUSH_WRONG) * (float) along;
        float deep = Math.max(0, Math.min(1, (be.depth() - WEAK_DEPTH) / (FELL_DEPTH - WEAK_DEPTH)));
        be.pushed(be.pushed() + k / ((PUSHES_HALF + (PUSHES_DEEP - PUSHES_HALF) * deep) * be.tough()));
        be.standFor(be.standFor() * (1 - PUSH_STAND * k));
        float shown = Math.min(1, be.pushed());
        level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS,
                0.3F + 0.7F * shown, 1F - 0.3F * shown);
        shedLeaves(level, pos, 2 + Math.round(8 * shown * k));
        level.sendParticles(new BlockParticleOption(SAWDUST.get(), WoodPiece.block(be.wood(), true).defaultBlockState()),
                pos.getX() + 0.5, pos.getY() + be.at() / 16.0, pos.getZ() + 0.5, 3 + Math.round(8 * shown), 0.25, 0.03, 0.25, 0.02);
        if (be.pushed() < 1 || !readyToFall(level, pos, WEAK_DEPTH)) return;
        fell(level, pos, be, dir);                                           // куди штовхнув — туди й падає (Fij, 26.12)
    }

    /** Скільки тіків простоїть підрубане дерево */
    static float standTicks(float depth, net.minecraft.util.RandomSource rnd) {
        float k = Math.max(0, Math.min(1, (depth - WEAK_DEPTH) / (FELL_DEPTH - WEAK_DEPTH)));
        return (float) (WEAK_TICKS * Math.pow((double) WEAK_TICKS_DEEP / WEAK_TICKS, k)) * (0.6F + 0.8F * rnd.nextFloat());
    }

    /** Дерево падає, лише коли досить глибоко підрубано все, що його тримає (у велетня зарубка на 4 колоди одна) */
    public static boolean readyToFall(ServerLevel level, BlockPos pos, float depth) {
        TreeShape t = TreeShape.scan(level, pos);
        if (t == null) return true;
        if (!t.holders.isEmpty()) return false;
        FellingCutBlockEntity me = level.getBlockEntity(pos) instanceof FellingCutBlockEntity b ? b : null;
        for (BlockPos c : t.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity be) {
            if (!c.equals(pos)) { if (me != null) be.same(me); else be.deepest(); }
            if (be.depth() < depth) return false;
        }
        return true;
    }

    /** Звалити одразу (команда, тести): зарубка з боку side на звичайній висоті (у всіх стовбурах) — і падає */
    public static WoodBodyEntity fellAt(ServerLevel level, BlockPos pos, Direction side) {
        if (!isTrunk(level, pos)) return null;
        TreeShape t = TreeShape.scan(level, pos);
        if (t == null) return null;
        if (TreeShape.quad(level, pos) != null) {                            // велетень
            if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity)) startCut(level, pos, side, DEFAULT_AT);
            if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity be)) return null;
            FellingCutBlockEntity[] q = giant(level, pos, be);
            be.deepen(FELL_DEPTH);
            if (q != null) spreadGiant(level, be, q);
            return fell(level, pos, be);
        }
        List<BlockPos> all = new ArrayList<>(t.cuts);
        all.addAll(t.holders);
        for (BlockPos c : all) {
            if (!(level.getBlockEntity(c) instanceof FellingCutBlockEntity)) startCut(level, c, side, DEFAULT_AT);
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity be) be.deepen(FELL_DEPTH);
        }
        return level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? fell(level, pos, be) : null;
    }

    /**
     * Дерево падає (Fij, 20.11): дерево зі світу стає фізичним тілом (`WoodBodyEntity`) — колоди, листя й обрубок колоди над
     * зарубкою (раніше він зникав). Тіло хилиться на пні, поки волокна шарніра не порвуться, далі летить само.
     */
    public static WoodBodyEntity fell(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        return fell(level, pos, be, null);
    }

    /** push — куди штовхнули (інше дерево, вибух); null — падає до зарубки */
    private static WoodBodyEntity fell(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, Vec3 push) {
        TreeShape tree = TreeShape.scan(level, pos);
        if (tree == null) { be.fell(); return null; }
        tree.takeHanging(level);
        // центр стовбура (у великої ялини — середина 4 стовбурів) на висоті розрубу
        for (BlockPos c : tree.cuts) if (!c.equals(pos) && level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) cb.same(be);
        if (tree.branch) return dropBranch(level, pos, be, tree, push);
        double cx = 0, cz = 0, minAt = 16, maxDepth = 0;
        for (BlockPos c : tree.cuts) {
            cx += c.getX() + 0.5;
            cz += c.getZ() + 0.5;
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) { minAt = Math.min(minAt, cb.at()); maxDepth = Math.max(maxDepth, cb.depth()); }
        }
        cx /= tree.cuts.size();
        cz /= tree.cuts.size();
        Vec3 center = new Vec3(cx, pos.getY() + be.at() / 16.0, cz);
        Vec3 dir = push != null ? straighten(push) : fallDirection(level, tree, center, notchSide(level, tree, cx, cz), be.side());
        double half = 0;
        for (BlockPos c : tree.cuts) half = Math.max(half, (c.getX() + 0.5 - cx) * dir.x + (c.getZ() + 0.5 - cz) * dir.z + 0.5);
        Vec3 pivot = center.add(dir.scale(half * 0.9));                 // шарнір — край пня з того боку, куди падає
        Vector3d o = new Vector3d(pivot.x, pivot.y, pivot.z);
        RigidBody body = new RigidBody();
        for (BlockPos p : tree.logs) body.parts.add(logPart(level, p, new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        for (BlockPos c : tree.cuts) {                                  // обрубок над зарубкою — частина дерева
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb)
                piece(body, cb.part(true), new Vector3d(c.getX(), c.getY(), c.getZ()).sub(o));
        }
        for (BlockPos p : tree.leaves)
            body.parts.add(Part.leaf(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        lift(level, tree);
        for (BlockPos c : tree.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) cb.fell();
        body.pos.set(o);
        body.hinged = true;
        body.pivot.set(o);
        body.anchor.zero();
        body.fallDir.set(dir.x, 0, dir.z);
        body.axis.set(dir.z, 0, -dir.x);
        body.falling = true;
        body.hingeRelease = Math.toRadians(HINGE_RELEASE_DEG + HINGE_PER_PX * Math.max(0, 16 - Math.max(FELL_DEPTH, maxDepth)));
        body.recompute();
        body.openTo = Math.toRadians(OPEN_TO_DEG);
        body.openFor = Math.max(OPEN_MIN, Math.min(OPEN_MAX, OPEN_BASE + OPEN_PER_DOUBLE * Math.log(body.mass / OPEN_MASS) / Math.log(2)));
        body.hingeHalf = half;
        WoodBodyEntity e = new WoodBodyEntity(level, body, WoodBodyEntity.TREE);
        if (tree.leaves.isEmpty() && tree.logs.size() <= SLIDE_LOGS) e.slideOff(cx, cz, dir, half);
        level.addFreshEntity(e);
        level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 1.5F, 0.7F + level.random.nextFloat() * 0.15F);
        boolean giant = body.mass > GIANT_MASS;
        level.playSound(null, pos, (giant ? com.gigongibus.hungrycows.ModSounds.FALL_BIG : com.gigongibus.hungrycows.ModSounds.FALL).get(), SoundSource.BLOCKS,
                giant ? 4F : 2.5F, 0.95F + level.random.nextFloat() * 0.1F);
        return e;
    }

    /** Колода дерева, що падає: ціла — блоком, із зарубкою чи пень угорі — шматком з тим самим зрубом */
    private static Part logPart(ServerLevel level, BlockPos p, Vector3d corner) {
        int heart = com.gigongibus.hungrycows.phys.Giant.heart(level, p);      // велетень: чверть одного товстого стовбура (Fij, 2.01)
        if (level.getBlockEntity(p) instanceof FellingCutBlockEntity c) {
            WoodPiece w = c.rest();
            return Part.piece(w.heart == 0 && heart != 0 ? w.heart(heart) : w, corner);
        }
        Part log = Part.log(level.getBlockState(p), corner, null);
        log.heart = (byte) heart;
        return log;
    }

    /** Гілка перерубана (Fij, 26.12): усе, що трималось лише за неї, падає вільно, без шарніра; на дереві лишається цурпалок */
    private static WoodBodyEntity dropBranch(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, TreeShape tree, Vec3 push) {
        Vector3d o = new Vector3d(pos.getX(), pos.getY(), pos.getZ());
        RigidBody body = new RigidBody();
        for (BlockPos p : tree.logs) body.parts.add(logPart(level, p, new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        body.parts.add(Part.piece(be.part(tree.hiFalls), new Vector3d()));
        for (BlockPos p : tree.leaves)
            body.parts.add(Part.leaf(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        lift(level, tree);
        be.fell(!tree.hiFalls);
        body.pos.set(o);
        body.recompute();
        // кінець гілки важчий — вона клює донизу довкола зрубу
        Vec3 out = Chopping.unit(be.axis()).scale(tree.hiFalls ? 1 : -1), dir = push == null ? out : push;
        body.w.set(dir.z, 0, -dir.x).mul(COLLAPSE_SPIN);
        WoodBodyEntity e = new WoodBodyEntity(level, body, tree.logs.isEmpty() && tree.leaves.isEmpty() ? WoodBodyEntity.PIECE : WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 1F, 0.9F + level.random.nextFloat() * 0.15F);
        return e;
    }

    /** Дерево зникає зі світу (стало тілом); сусідньому лишається спільне листя, а чого бракує — з'являється тієї ж миті (Fij, 24.12) */
    private static void lift(ServerLevel level, TreeShape tree) {
        com.gigongibus.hungrycows.phys.Burning.remember(level, tree.logs);
        com.gigongibus.hungrycows.phys.Burning.remember(level, tree.leaves);
        for (BlockPos p : tree.leaves)
            if (!tree.shared.contains(p)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        for (BlockPos p : tree.logs) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        BlockState leaf = TreeShape.leafOf(tree.wood).defaultBlockState();
        for (BlockPos p : tree.fill) {
            if (!level.getBlockState(p).isAir()) continue;
            level.setBlock(p, leaf, Block.UPDATE_ALL);
            level.scheduleTick(p, leaf.getBlock(), 1);                   // відстань до колод листок порахує сам
        }
        com.gigongibus.hungrycows.phys.Physics.shedOver(level, tree.leaves);
        com.gigongibus.hungrycows.phys.Physics.shedOver(level, tree.logs);
    }

    /** Дерева над зарубкою вже немає: лишається пень, а верх колоди над зарубкою відвалюється окремим шматком */
    private static void tearStump(ServerLevel level, BlockPos cut) {
        if (!(level.getBlockEntity(cut) instanceof FellingCutBlockEntity be) || be.felled() || !be.real()) return;
        if (be.axis() != Direction.Axis.Y) return;                       // гілка нікуди не ділась
        WoodPiece butt = be.deepest().part(true);
        be.fell();
        if (butt.carve != null && butt.carve.quad >= 0 && butt.carve.filled() < NOTHING) return;
        WoodBodyEntity.spawnPiece(level, butt, new Vector3d(cut.getX(), cut.getY() + 0.02, cut.getZ()), new Vector3d(), new Vector3d());
    }

    public static final double NEAR_CUT = 3;           // дивишся в саму зарубку (де вона розкрита) чи ближче 3 пікс. до неї — рубаєш її; на кору — починаєш нову

    public static final double HITS_CLEAR = 0.25;      // рубали переважно з одного боку — напрям падіння за ударами; рівно по колу — за формою зрубу, як було
    public static final double NEAR_TALL = 6;           // вертикальний зруб високий — і поруч із ним рубаєш його ж, а не починаєш новий

    /** Зарубка й колода, в якій вона */
    public record Near(BlockPos pos, int at) {}

    /**
     * Зарубка, на яку насправді показує гравець (hit — точка прицілу): у цій колоді чи в сусідній — стовбур суцільний, меж між колодами для
     * рубки немає; null — поруч такої немає, тут починається нова (Fij, 26.12)
     */
    public static Near nearCut(BlockGetter level, BlockPos pos, Vec3 hit) {
        if (TreeShape.woodAt(level, pos) == null) return null;
        Direction.Axis axis = cutAxis(level, pos);
        Near best = null;
        double dist = 1e9;
        for (int d = -1; d <= 1; d++) {
            BlockPos c = pos.relative(axis, d);
            if (!(level.getBlockEntity(c) instanceof FellingCutBlockEntity be) || be.axis() != axis) continue;
            Vec3 in = be.toLog(hit.subtract(c.getX(), c.getY(), c.getZ()).scale(16));
            int corner = Math.max(0, Math.min(16, (int) Math.round(in.z))) * 17 + Math.max(0, Math.min(16, (int) Math.round(in.x)));
            for (int i = be.felled() ? 1 : 0; i < be.cuts().size(); i++) {      // у пня перша — та, по якій упало
                FellingCutBlockEntity.Cut cut = be.cuts().get(i);
                if (cut.depth() <= 0) continue;
                double off = in.y - cut.at();
                float[][] open = cut.profile();
                double by = cut.tall() ? NEAR_TALL : NEAR_CUT;
                if (off > Math.max(by, open[1][corner] - cut.at()) || off < -Math.max(by, cut.at() - open[0][corner]) || Math.abs(off) >= dist) continue;
                dist = Math.abs(off);
                best = new Near(c, cut.at());
            }
        }
        return best;
    }

    /**
     * Куди влучить удар по дереву, що стоїть (hit — точка прицілу): у зарубку поруч або в новому місці; null — рубати тут нічого. На стовбурі
     * немає місця, де б удар пропав (Fij, 26.12): тонкий залишок пня рубається разом із колодою під ним.
     */
    public static Near aimAt(BlockGetter level, BlockPos pos, Vec3 hit) {
        Near near = nearCut(level, pos, hit);
        if (near != null) return near;
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.felled() && !be.stumpChops()) {
            BlockPos next = pos.relative(be.axis(), be.hiStays() ? 1 : -1);
            if (!isTrunk(level, next) || cutAxis(level, next) != be.axis()) return null;
            return new Near(next, be.hiStays() ? MIN_AT : MAX_AT);
        }
        if (!isStump(level, pos) && !isTrunk(level, pos)) return null;
        Direction.Axis a = cutAxis(level, pos);
        double at = (hit.get(a) - pos.get(a)) * 16;
        return new Near(pos, (int) Math.max(MIN_AT, Math.min(MAX_AT, Math.round(at))));
    }

    public static final double COLLAPSE_SPIN = 0.35;    // дерево без опори (зламали колоду під ним) починає хилитися з 0,35 рад/с

    /**
     * Під деревом зламали колоду чи зарубку (Fij, 21.11): дерево над base падає фізичним тілом — без шарніра, хилиться туди, куди
     * штовхнули (від того, хто ламав) і куди тягне крона. Не дерево (стовп будинку, мало листя) — нічого.
     */
    public static WoodBodyEntity collapse(ServerLevel level, BlockPos base, Vec3 push) {
        TreeShape tree = TreeShape.scan(level, base);
        if (tree == null) return null;
        // Fij (25.12): підрубане дерево падало, а колода з зарубкою лишалась цілою стояти — тепер ламається там, де підрубано
        if (level.getBlockEntity(base) instanceof FellingCutBlockEntity be && !be.felled() && be.real()) {
            Vec3 flat = push.multiply(1, 0, 1);
            if (tree.holders.isEmpty()) return fell(level, base, be.deepest(), flat.lengthSqr() < 1e-6 ? null : flat.normalize());
            tearStump(level, base);
        } else {
            BlockPos[] low = TreeShape.quad(level, base.below());            // велетень порвався там, де підрубаний, — усіма 4 колодами
            if (low == null) tearStump(level, base.below());
            else for (BlockPos c : low) if (c != null) tearStump(level, c);
        }
        tree.takeHanging(level);
        Vector3d o = new Vector3d(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
        Direction side = Direction.getNearest(push.x, 0, push.z);
        Vec3 dir = fallDirection(level, tree, new Vec3(o.x, o.y, o.z), side);
        RigidBody body = new RigidBody();
        for (BlockPos p : tree.logs) body.parts.add(logPart(level, p, new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        for (BlockPos p : tree.leaves)
            body.parts.add(Part.leaf(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o)));
        lift(level, tree);
        body.pos.set(o);
        body.recompute();
        body.axis.set(dir.z, 0, -dir.x);
        body.falling = true;
        body.w.set(dir.z, 0, -dir.x).mul(COLLAPSE_SPIN);               // хилиться в бік dir
        WoodBodyEntity e = new WoodBodyEntity(level, body, WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        level.playSound(null, base, com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 1.5F, 0.7F + level.random.nextFloat() * 0.15F);
        return e;
    }

    /**
     * З якого боку вирубано більше (Fij, 25.12: «до глибшої зарубки»): геть від того дерева, що ще тримає. Довжина 1 — рубав з одного
     * боку, 0 — рівно по колу (тоді вирішують крона й вітер).
     */
    private static Vec3 notchSide(Level level, TreeShape tree, double cx, double cz) {
        double x = 0, z = 0;
        int n = 0;
        Vec3 hits = Vec3.ZERO;                       // звідки бив: сокира в правій чи лівій руці робить зруб глибшим збоку, але падає дерево туди, звідки рубали (Fij, 27.12)
        for (BlockPos c : tree.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) hits = hits.add(cb.from2d().scale(1.0 / tree.cuts.size()));
        for (BlockPos c : tree.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb)
            for (int i = 0; i < 256; i++) if (!cb.notch().isCut(i % 16, i / 16)) {
                x += c.getX() + (i % 16 + 0.5) / 16 - cx;
                z += c.getZ() + (i / 16 + 0.5) / 16 - cz;
                n++;
            }
        if (n == 0) return Vec3.ZERO;
        double k = -1 / (n * 0.375 * (tree.cuts.size() > 1 ? 2 : 1));    // 6 з 16 пікс. — тримає лише дальній край
        Vec3 v = new Vec3(x * k, 0, z * k);
        if (hits.length() > HITS_CLEAR && v.dot(hits) > 0) v = hits.normalize().scale(v.length());
        return v.lengthSqr() > 1 ? v.normalize() : v;
    }

    public static Vec3 fallDirection(Level level, TreeShape tree, Vec3 pivot, Direction side) {
        return fallDirection(level, tree, pivot, Vec3.atLowerCornerOf(side.getNormal()), side);
    }

    /** Куди впаде: бік зарубки + нахил крони (зсув центру ваги) + вітер */
    public static Vec3 fallDirection(Level level, TreeShape tree, Vec3 pivot, Vec3 notch, Direction side) {
        double mx = 0, mz = 0, m = 0;
        for (BlockPos p : tree.logs) { mx += (p.getX() + 0.5 - pivot.x) * PhysicsWorld.LOG_MASS; mz += (p.getZ() + 0.5 - pivot.z) * PhysicsWorld.LOG_MASS; m += PhysicsWorld.LOG_MASS; }
        for (BlockPos p : tree.leaves) { mx += (p.getX() + 0.5 - pivot.x) * PhysicsWorld.LEAF_MASS; mz += (p.getZ() + 0.5 - pivot.z) * PhysicsWorld.LEAF_MASS; m += PhysicsWorld.LEAF_MASS; }
        Vec3 lean = m > 0 ? new Vec3(mx / m, 0, mz / m) : Vec3.ZERO;
        Wind w = Wind.of(level);
        Vec3 wind = w.calm() ? Vec3.ZERO : w.direction().multiply(1, 0, 1);
        // є явний бік зарубки — вирішує він, крона й вітер лише трохи відхиляють; рубане рівно по колу — вирішують вони
        double one = Math.min(1, notch.length() * 2);
        Vec3 sway = lean.scale(LEAN_WEIGHT).add(wind.scale(WIND_WEIGHT));
        double most = SWAY + (1 - one) * 2;
        if (sway.length() > most) sway = sway.scale(most / sway.length());
        Vec3 d = (one > 0 ? notch.normalize().scale(one * NOTCH_WEIGHT) : Vec3.ZERO).add(sway);
        if (d.lengthSqr() < 1e-6) d = Vec3.atLowerCornerOf(side.getNormal());
        return straighten(d);
    }

    /** Трохи рівніше вздовж блоків: повалене зовсім навскіс довго довертається, стаючи рядом колод */
    private static Vec3 straighten(Vec3 d) {
        double a = Math.atan2(d.z, d.x), grid = Math.rint(a / (Math.PI / 2)) * Math.PI / 2;
        a = grid + (a - grid) * STRAIGHT;
        return new Vec3(Math.cos(a), 0, Math.sin(a));
    }
}
