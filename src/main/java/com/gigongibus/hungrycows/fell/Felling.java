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
    // Fij (25.12): «щоб випадали опілки … їх можна було підбирати і рубати» — справжні тріски-шматки
    public static final float CHIP_CHANCE = 0.6F;    // повний удар вибиває тріску з шансом 60%
    public static final int[][] CHIPS = { { 2, 3, 1 }, { 3, 4, 1 }, { 4, 6, 2 } };   // їхні розміри, пікс. (ширина, довжина вздовж волокон, товщина)
    public static final double CHIP_SPEED = 1.6, CHIP_SIDE = 1.3, CHIP_UP = 1.4;     // летять назад, убік і вгору (бл./с)
    public static final float AXE_BASE = 0.5F, AXE_PER_SPEED = 1 / 12F;   // сокира: ×(0,5 + швидкість/12) — дерев'яна 0,67, кам'яна 0,83, залізна 1, алмазна 1,17, незеритова 1,25
    public static final float AXE_PER_EFFICIENCY = 0.06F;                 // «Ефективність»: +6% за рівень
    public static final int TOUGH_FROM = 8;          // дерево понад 8 колод рубати довше …
    public static final float TOUGH_PER_LOG = 0.04F, TOUGH_MAX = 1.7F;    // … на 4% за кожну колоду, до ×1,7
    public static final float TOUGH_BIG = 0.75F;     // велика ялина 2×2: кожен із 4 стовбурів — ×0,75 (разом утричі довше за звичайну)
    public static final float TIRED = 0.16F;         // повний удар стомлює, як 1,6 удару мечем: ціле дерево — близько 1 голоду
    public static final int MIN_AT = 3, MAX_AT = 13; // висота розрубу в колоді (пікс.): не біля самого краю
    public static final int DEFAULT_AT = 5;          // спершу рамка низько — пень невисокий
    public static final double NOTCH_WEIGHT = 1.0;   // напрям падіння: бік зарубки …
    public static final double LEAN_WEIGHT = 0.6;    // … + нахил крони (на кожен блок зсуву центру ваги) …
    public static final double WIND_WEIGHT = 0.25;   // … + вітер
    public static final int WEAR_EVERY = 5;          // сокира −1 за кожен п'ятий удар (ударів тепер близько 25)
    // Fij (20.11, «реальна фізика»): дерево хилиться на «шарнірі» — недорубаних волокнах — і відривається від пня
    public static final double HINGE_RELEASE_DEG = 21;   // волокна рвуться на 21° (падає, коли лишилось ¼ — разом 33°, як і до 1.0.8) …
    public static final double HINGE_PER_PX = 3;         // … +3° за кожен недорубаний піксель (товща зарубка тримає довше)
    public static final double KICK_ALPHA = 0.6;         // поки центр ваги не перейшов через край пня — хилиться з таким прискоренням (рад/с²; Fij 25.12 «довго не падає»: було 0,25)
    public static final double START_OMEGA = 0.07;       // з чого починає (рад/с) — тріщить і хилиться (було 0,03)

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, HungryCowsMod.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, HungryCowsMod.MODID);

    public static final RegistryObject<Block> FELLING_CUT = HungryCowsMod.BLOCKS.register("felling_cut", () ->
            // без dynamicShape навмисно: пень для фізики — цілий блок, на це налаштоване падіння дерев (перевірено 23.12)
            new FellingCutBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0F).sound(SoundType.WOOD).noOcclusion()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<FellingCutBlockEntity>> FELLING_CUT_BE = BLOCK_ENTITIES.register("felling_cut", () ->
            BlockEntityType.Builder.of(FellingCutBlockEntity::new, FELLING_CUT.get()).build(null));

    public static void init() {
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
        ENTITIES.register(bus);
    }

    // ---------- що можна валити ----------

    /** Нижня колода стовбура (дуб, ялина; стоїть, під нею не колода, над нею — дерево з листям) або вже почата зарубка */
    public static boolean isTrunk(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) return !be.felled();
        String wood = TreeShape.woodOf(s);
        if (wood == null || s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) return false;
        if (TreeShape.isLog(level.getBlockState(pos.below()), wood) || !TreeShape.isLog(level.getBlockState(pos.above()), wood)) return false;
        // під нею вже зарубка чи пень — це не низ стовбура (Fij, 21.11: дві зарубки одна над одною — дерево падало з однієї, а
        // друга колода з зарубкою лишалась висіти в повітрі над пнем)
        if (level.getBlockState(pos.below()).is(FELLING_CUT.get())) return false;
        return cachedScan(level, pos);
    }

    /** Вид дерева стовбура / зарубки */
    public static String woodAt(BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) return be.wood();
        String w = TreeShape.woodOf(level.getBlockState(pos));
        return w == null ? "oak" : w;
    }

    // огляд дерева — недешевий; клієнт питає щотіку, поки дивишся на стовбур
    private static BlockPos lastPos;
    private static BlockGetter lastLevel;
    private static long lastTime;
    private static boolean lastResult;

    private static boolean cachedScan(BlockGetter level, BlockPos pos) {
        long now = level instanceof Level l ? l.getGameTime() : 0;
        if (level == lastLevel && pos.equals(lastPos) && now - lastTime < 20) return lastResult;
        lastLevel = level;
        lastPos = pos.immutable();
        lastTime = now;
        lastResult = TreeShape.scan(level, pos) != null;
        return lastResult;
    }

    private static void startCut(Level level, BlockPos pos, Direction side, int at) {
        String wood = woodAt(level, pos);
        TreeShape t = TreeShape.scan(level, pos);
        float tough = t == null ? 1 : t.cuts.size() + t.holders.size() > 1 ? TOUGH_BIG
                : Math.min(TOUGH_MAX, 1 + TOUGH_PER_LOG * Math.max(0, t.logs.size() + 1 - TOUGH_FROM));
        level.setBlock(pos, FELLING_CUT.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) be.start(side, Math.max(MIN_AT, Math.min(MAX_AT, at)), wood, tough);
    }

    /** Удар сокирою по стовбуру (з `Chopping.chop`): зарубка глибшає; досить глибока — дерево падає */
    public static Chopping.Result cut(ServerLevel level, Player player, BlockPos pos, int at, float power) {
        if (!isTrunk(level, pos)) return Chopping.Result.NONE;
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity)) {
            Vec3 to = player.position().subtract(Vec3.atCenterOf(pos));
            startCut(level, pos, Direction.getNearest(to.x, 0, to.z), at);
        }
        if (!(level.getBlockEntity(pos) instanceof FellingCutBlockEntity be)) return Chopping.Result.NONE;
        power = Math.max(0, Math.min(1, power));
        // куди влучив: звідки гравець дивиться і куди (лише горизонтально) — у пікселях перерізу
        Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
        float force = Notch.CHIP * (Notch.CHIP_WEAK + (1 - Notch.CHIP_WEAK) * power) * axeSpeed(player.getMainHandItem()) / be.tough();
        var chip = be.strike((player.getX() - pos.getX()) * 16, (player.getZ() - pos.getZ()) * 16, look.x, look.z, force, level.random);
        if (chip != null) {
            // тріски летять з місця удару назад, до гравця
            Vec3 at0 = new Vec3(pos.getX() + chip.x / 16, pos.getY() + be.at() / 16.0, pos.getZ() + chip.y / 16);
            Vec3 out = at0.subtract(look.scale(0.35)).add(0, 0.05, 0);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, WoodPiece.block(be.wood(), true).defaultBlockState()),
                    out.x, out.y, out.z, 4 + Math.round(12 * power), 0.12, 0.06, 0.12, 0.08);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, WoodPiece.block(be.wood(), false).defaultBlockState()),
                    out.x, out.y, out.z, 2, 0.1, 0.05, 0.1, 0.05);
            if (level.random.nextFloat() < CHIP_CHANCE * power) chip(level, pos, be, at0, look, power);
        }
        level.playSound(null, pos, SoundEvents.AXE_STRIP, SoundSource.BLOCKS, 1F, 0.7F + power * 0.3F);
        player.swing(InteractionHand.MAIN_HAND, true);
        player.causeFoodExhaustion(TIRED * power);
        if (!player.getAbilities().instabuild && be.hits() % WEAR_EVERY == 0)
            player.getMainHandItem().hurtAndBreak(1, player, pl -> pl.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        boolean gives = be.depth() >= FELL_DEPTH
                || level.random.nextFloat() < GIVE_CHANCE * power * (be.depth() - GIVE_FROM) / (FELL_DEPTH - GIVE_FROM);
        if (!gives || !readyToFall(level, pos, be.depth() >= FELL_DEPTH ? FELL_DEPTH : GIVE_FROM)) {
            if (be.depth() > FELL_DEPTH * 0.6F) {        // уже тріщить — попередження
                level.playSound(null, pos, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.BLOCKS, 0.4F, 0.5F);
                shedLeaves(level, pos, 6);
            }
            AxeStuck.roll(level, player, pos, power, be.depth());
            return Chopping.Result.STUCK;
        }
        fell(level, pos, be);
        return Chopping.Result.CLEAN;
    }

    /** Наскільки швидше рубає ця сокира (залізна — 1) */
    public static float axeSpeed(net.minecraft.world.item.ItemStack axe) {
        return AXE_BASE + AXE_PER_SPEED * axe.getDestroySpeed(Blocks.OAK_LOG.defaultBlockState())
                + AXE_PER_EFFICIENCY * net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(net.minecraft.world.item.enchantment.Enchantments.BLOCK_EFFICIENCY, axe);
    }

    /** Тріска — справжній шматок дерева: летить з-під сокири до гравця, лягає; можна забрати й рубати (Fij, 25.12) */
    private static void chip(ServerLevel level, BlockPos pos, FellingCutBlockEntity be, Vec3 at, Vec3 look, float power) {
        var rnd = level.random;
        int[] s = CHIPS[Math.min(CHIPS.length - 1, (int) (rnd.nextFloat() * (0.6F + 0.4F * power) * CHIPS.length))];
        boolean alongX = Math.abs(look.x) < Math.abs(look.z);                // широкий бік — до гравця
        WoodPiece w = new WoodPiece(0, 0, 0, alongX ? s[0] : s[2], s[1], alongX ? s[2] : s[0], Direction.Axis.Y);
        w.wood = be.wood();
        for (Direction d : Direction.values()) w.faces[d.get3DDataValue()] = d.getAxis() == Direction.Axis.Y ? WoodPiece.END : WoodPiece.SPLIT;
        // з місця удару назад — поки не вийде зі стовбура
        Vec3 out = at;
        for (int i = 0; i < 24 && new net.minecraft.world.phys.AABB(pos).inflate(0.12).contains(out); i++) out = out.subtract(look.scale(0.08));
        Vec3 side = new Vec3(-look.z, 0, look.x).scale((rnd.nextDouble() * 2 - 1) * CHIP_SIDE);
        Vec3 v = look.scale(-CHIP_SPEED * (0.3 + 0.4 * power + 0.3 * rnd.nextDouble())).add(side).add(0, CHIP_UP * (0.5 + 0.5 * rnd.nextDouble()), 0);
        WoodBodyEntity.spawnPiece(level, w, new Vector3d(out.x - w.sx / 32.0, out.y - w.sy / 32.0, out.z - w.sz / 32.0), new Vector3d(v.x, v.y, v.z),
                new Vector3d(rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5, rnd.nextDouble() - 0.5).mul(8));
    }

    /** З крони сиплеться листя — дерево здригнулось */
    static void shedLeaves(ServerLevel level, BlockPos pos, int n) {
        for (int i = 0; i < n * 4 && n > 0; i++) {
            BlockPos p = pos.offset(level.random.nextInt(7) - 3, 3 + level.random.nextInt(6), level.random.nextInt(7) - 3);
            BlockState s = level.getBlockState(p);
            if (!s.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, s), p.getX() + 0.5, p.getY() - 0.1, p.getZ() + 0.5, 1, 0.4, 0, 0.4, 0);
            n--;
        }
    }

    /**
     * Наполовину дорубане дерево (Fij, 25.12): щотіку з блока зарубки. Стоїть тим довше, чим більше цілого дерева лишилось; вітер і
     * гроза пришвидшують; за кілька секунд до падіння тріщить і сипле листям. Далі падає, як від удару, — до глибшої зарубки.
     */
    static void weaken(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        if (be.felled() || be.depth() < WEAK_DEPTH) return;
        if (be.standFor <= 0) be.standFor = standTicks(be.depth(), level.random);
        float before = be.standFor;
        Wind w = Wind.of(level);
        be.standFor -= 1 + (w.calm() ? 0 : WEAK_WIND) + (level.isThundering() ? WEAK_STORM : 0);
        if (be.standFor > WARN_TICKS) return;
        if ((int) (before / 30) != (int) (be.standFor / 30)) {
            level.playSound(null, pos, level.random.nextBoolean() ? SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR : SoundEvents.WOOD_BREAK,
                    SoundSource.BLOCKS, 0.7F, 0.4F + level.random.nextFloat() * 0.2F);
            shedLeaves(level, pos, 8);
        }
        if (be.standFor > 0) return;
        be.standFor = 1;                                                      // нікого поруч — чекає
        if (level.getGameTime() % 20 != 0 || !level.players().isEmpty()
                && !level.hasNearbyAlivePlayer(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, WEAK_PLAYER)) return;
        if (readyToFall(level, pos, WEAK_DEPTH)) fell(level, pos, be);
        else be.standFor = 0;                                                 // ще тримають інші стовбури — відлік знову
    }

    /** Скільки тіків простоїть підрубане дерево */
    static float standTicks(float depth, net.minecraft.util.RandomSource rnd) {
        float k = Math.max(0, Math.min(1, (depth - WEAK_DEPTH) / (FELL_DEPTH - WEAK_DEPTH)));
        return (float) (WEAK_TICKS * Math.pow((double) WEAK_TICKS_DEEP / WEAK_TICKS, k)) * (0.6F + 0.8F * rnd.nextFloat());
    }

    /** Велику ялину (2×2) тримає кожен стовбур: падає, лише коли всі підрубані досить глибоко */
    public static boolean readyToFall(ServerLevel level, BlockPos pos, float depth) {
        TreeShape t = TreeShape.scan(level, pos);
        if (t == null) return true;
        if (!t.holders.isEmpty()) return false;
        for (BlockPos c : t.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity be && be.depth() < depth) return false;
        return true;
    }

    /** Звалити одразу (команда, тести): зарубка з боку side на звичайній висоті (у всіх стовбурах) — і падає */
    public static WoodBodyEntity fellAt(ServerLevel level, BlockPos pos, Direction side) {
        if (!isTrunk(level, pos)) return null;
        TreeShape t = TreeShape.scan(level, pos);
        if (t == null) return null;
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
        double cx = 0, cz = 0, minAt = 16, maxDepth = 0;
        for (BlockPos c : tree.cuts) {
            cx += c.getX() + 0.5;
            cz += c.getZ() + 0.5;
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) { minAt = Math.min(minAt, cb.at()); maxDepth = Math.max(maxDepth, cb.depth()); }
        }
        cx /= tree.cuts.size();
        cz /= tree.cuts.size();
        Vec3 center = new Vec3(cx, pos.getY() + be.at() / 16.0, cz);
        Vec3 dir = fallDirection(level, tree, center, push != null ? push : notchSide(level, tree, cx, cz), be.side());
        double half = 0;
        for (BlockPos c : tree.cuts) half = Math.max(half, (c.getX() + 0.5 - cx) * dir.x + (c.getZ() + 0.5 - cz) * dir.z + 0.5);
        Vec3 pivot = center.add(dir.scale(half * 0.9));                 // шарнір — край пня з того боку, куди падає
        Vector3d o = new Vector3d(pivot.x, pivot.y, pivot.z);
        RigidBody body = new RigidBody();
        for (BlockPos p : tree.logs)
            body.parts.add(Part.block(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o), PhysicsWorld.LOG_MASS, false));
        for (BlockPos c : tree.cuts) {                                  // обрубок над зарубкою — частина дерева
            int at = level.getBlockEntity(c) instanceof FellingCutBlockEntity cb ? cb.at() : be.at();
            Part stub = Part.piece(butt(at, tree.wood), new Vector3d(c.getX(), c.getY(), c.getZ()).sub(o), PhysicsWorld.LOG_MASS);
            if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) stub.carve = cb.profile()[1].clone();   // низ стовбура — вирубаний
            body.parts.add(stub);
        }
        for (BlockPos p : tree.leaves)
            body.parts.add(Part.block(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o), PhysicsWorld.LEAF_MASS, true));
        lift(level, tree);
        for (BlockPos c : tree.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb) cb.fell();
        body.pos.set(o);
        body.hinged = true;
        body.pivot.set(o);
        body.anchor.zero();
        body.fallDir.set(dir.x, 0, dir.z);
        body.axis.set(dir.z, 0, -dir.x);
        body.hingeRelease = Math.toRadians(HINGE_RELEASE_DEG + HINGE_PER_PX * Math.max(0, 16 - Math.max(FELL_DEPTH, maxDepth)));
        body.recompute();
        WoodBodyEntity e = new WoodBodyEntity(level, body, WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        level.playSound(null, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.2F, 0.5F);
        level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1.5F, 0.4F);
        return e;
    }

    /** Дерево зникає зі світу (стало тілом); сусідньому лишається спільне листя, а чого бракує — з'являється тієї ж миті (Fij, 24.12) */
    private static void lift(ServerLevel level, TreeShape tree) {
        for (BlockPos p : tree.leaves)
            if (!tree.shared.contains(p)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        for (BlockPos p : tree.logs) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        BlockState leaf = ("spruce".equals(tree.wood) ? Blocks.SPRUCE_LEAVES : Blocks.OAK_LEAVES).defaultBlockState();
        for (BlockPos p : tree.fill) {
            if (!level.getBlockState(p).isAir()) continue;
            level.setBlock(p, leaf, Block.UPDATE_ALL);
            level.scheduleTick(p, leaf.getBlock(), 1);                   // відстань до колод листок порахує сам
        }
    }

    /** Дерева над зарубкою вже немає: лишається пень, а верх колоди над зарубкою відвалюється окремим шматком */
    private static void tearStump(ServerLevel level, BlockPos cut) {
        if (!(level.getBlockEntity(cut) instanceof FellingCutBlockEntity be) || be.felled()) return;
        WoodPiece butt = butt(be.at(), be.wood());
        be.fell();
        WoodBodyEntity.spawnPiece(level, butt, new Vector3d(cut.getX(), cut.getY() + be.at() / 16.0 + 0.02, cut.getZ()), new Vector3d(), new Vector3d());
    }

    /** Верх колоди над розрубом на висоті at */
    private static WoodPiece butt(int at, String wood) {
        WoodPiece butt = WoodPiece.whole(Direction.Axis.Y, true, false, wood);
        butt.y = at;
        butt.sy = 16 - at;
        butt.cut = (byte) (1 << Direction.DOWN.get3DDataValue());
        butt.faces[Direction.DOWN.get3DDataValue()] = WoodPiece.END;
        return butt;
    }

    /** Зарубка просто під цією колодою стовбура: дивишся трохи вище зарубки — рубаєш її, а не ламаєш колоду над нею; null — немає */
    public static BlockPos cutUnder(BlockGetter level, BlockPos pos) {
        return TreeShape.woodOf(level.getBlockState(pos)) != null && level.getBlockEntity(pos.below()) instanceof FellingCutBlockEntity be && !be.felled() ? pos.below() : null;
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
        if (level.getBlockEntity(base) instanceof FellingCutBlockEntity be && !be.felled()) {
            Vec3 flat = push.multiply(1, 0, 1);
            if (tree.holders.isEmpty()) return fell(level, base, be, flat.lengthSqr() < 1e-6 ? null : flat.normalize());
            tearStump(level, base);
        } else tearStump(level, base.below());
        tree.takeHanging(level);
        Vector3d o = new Vector3d(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
        Direction side = Direction.getNearest(push.x, 0, push.z);
        Vec3 dir = fallDirection(level, tree, new Vec3(o.x, o.y, o.z), side);
        RigidBody body = new RigidBody();
        for (BlockPos p : tree.logs)
            body.parts.add(Part.block(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o), PhysicsWorld.LOG_MASS, false));
        for (BlockPos p : tree.leaves)
            body.parts.add(Part.block(level.getBlockState(p), new Vector3d(p.getX(), p.getY(), p.getZ()).sub(o), PhysicsWorld.LEAF_MASS, true));
        lift(level, tree);
        body.pos.set(o);
        body.recompute();
        body.w.set(dir.z, 0, -dir.x).mul(COLLAPSE_SPIN);               // хилиться в бік dir
        WoodBodyEntity e = new WoodBodyEntity(level, body, WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        level.playSound(null, base, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.2F, 0.5F);
        return e;
    }

    /**
     * З якого боку вирубано більше (Fij, 25.12: «до глибшої зарубки»): геть від того дерева, що ще тримає. Довжина 1 — рубав з одного
     * боку, 0 — рівно по колу (тоді вирішують крона й вітер).
     */
    private static Vec3 notchSide(Level level, TreeShape tree, double cx, double cz) {
        double x = 0, z = 0;
        int n = 0;
        for (BlockPos c : tree.cuts) if (level.getBlockEntity(c) instanceof FellingCutBlockEntity cb)
            for (int i = 0; i < 256; i++) if (!cb.notch().isCut(i % 16, i / 16)) {
                x += c.getX() + (i % 16 + 0.5) / 16 - cx;
                z += c.getZ() + (i / 16 + 0.5) / 16 - cz;
                n++;
            }
        if (n == 0) return Vec3.ZERO;
        double k = -1 / (n * 0.375 * (tree.cuts.size() > 1 ? 2 : 1));    // 6 з 16 пікс. — тримає лише дальній край
        Vec3 v = new Vec3(x * k, 0, z * k);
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
        Vec3 d = notch.scale(NOTCH_WEIGHT).add(lean.scale(LEAN_WEIGHT)).add(wind.scale(WIND_WEIGHT));
        if (d.lengthSqr() < 1e-6) d = Vec3.atLowerCornerOf(side.getNormal());
        return d.normalize();
    }
}
