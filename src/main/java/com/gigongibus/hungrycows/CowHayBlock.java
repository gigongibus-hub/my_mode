package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HayBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Сіно мода (план Fij «блоки сіна, плісняве сіно, гриби»). ОДИН блок із властивостями, а не 60 блоків:
 *  - стадія (stage): свіже → підсохле → сухе → пересохле (висушене на сонці, для сну);
 *  - стан (condition): чисте, трохи брудне, дуже брудне, пліснява з брудом, пліснява, гниле, мокре,
 *    зірочник (гниле свіже), вогняний гриб (гниле сухе), з яблуком, з морквою;
 *  - нитки (bound): зв'язане (ПКМ ниткою або павутиною) не розпадається; незв'язане через 5 хв розпадається на 9 пшениці,
 *    якщо воно не в купі з 4+ блоків сіна.
 * Усе, що змінюється з часом, — випадкові тіки блока (у середньому раз на ~68 с; дешево для гри), лише розпад — точний таймер.
 * Ванільний блок сіна лишається як був.
 */
public class CowHayBlock extends HayBlock implements net.minecraft.world.level.block.LiquidBlockContainer {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // зв'язування й розпад (Fij)
    public static final int UNBOUND_DECAY_SECONDS = 300;   // незв'язане розпадається через 5 хв ...
    public static final int HAY_PILE_MIN = 4;              // ... хіба що в купі з 4+ блоків сіна (сусідство гранями)
    public static final int DECAY_WHEAT = 9;               // розпалось — 9 пшениці (свіже — 9 пучків свіжої трави)
    // шанси за один випадковий тік (≈ раз на 68 с) — ПРОПОЗИЦІЯ Claude, Fij може змінити
    // вода, дощ і вогонь (Fij, 9.11) — точні часи, перевірка раз на 5 с
    public static final int CHECK_SECONDS = 5;             // сіно перевіряє воду/дощ/вогонь раз на 5 с
    public static final int WET_AFTER_SECONDS = 60;        // торкається води (будь-яким боком) чи під дощем 1 хв → мокре
    public static final int ROT_AFTER_WET_SECONDS = 120;   // мокре ще 2 хв → гниле (або пліснява)
    public static final int DRY_NEAR_FIRE_SECONDS = 30;    // біля вогню чи лави 30 с → висохло (мокре знову чисте)
    public static final int FIRE_RADIUS = 2;               // «біля вогню» — вогонь/лава/вогнище не далі 2 бл. (Fij: «приблизно за блок»)
    public static final double RAIN_MORE_DIRT = 0.10;      // трохи брудне під дощем → дуже брудне
    public static final double MOLD_ON_WET = 0.25;         // мокре зіпсувалось — з шансом 25% пліснява (Fij), інакше гниле
    public static final double MOLD_SPREAD_WET = 0.5;      // пліснява заражає сусіда: мокрого швидко ...
    public static final double MOLD_SPREAD_DRY = 0.1;      // ... сухого повільно
    public static final double AGE_ROOF_FRESH = 0.10;      // під навісом: свіже → підсохле
    public static final double AGE_ROOF_WILTED = 0.06;     // під навісом: підсохле → сухе
    public static final double AGE_OPEN_FRESH = 0.05;      // надворі сохне повільніше (а гниє швидше)
    public static final double AGE_OPEN_WILTED = 0.03;
    public static final double OVERDRY_IN_SUN = 0.10;      // сухе на сонці → пересохле
    // гниття — лише від вологи (Fij: суху, що не мокла, зберігати безкінечно)
    public static final double FUNGUS = 0.05;              // гниле свіже → зірочник, гниле сухе → вогняний гриб (правило Fij)
    // бруд від корів (Fij: де ходять і лежать — брудніше, у кутку — чистіше)
    // Fij (14.11): таймер — скільки корови простояли на блоці (стоїть — іде, пішла — стоїть на місці; лежить — удвічі швидше).
    // Ігрових діб до «трохи брудне» / «дуже брудне» за стадією: свіже, підсохле, сухе, пересохле
    public static final int[] DIRT_SLIGHT_DAYS = { 3, 4, 5, 10 };
    public static final int[] DIRT_VERY_DAYS = { 7, 8, 9, 15 };
    public static final int SECONDS_PER_DAY = 1200;        // ігрова доба = 20 хв
    public static final int AGE_SPEED_MAX = 64;            // з прискоренням світу — не більше 64 «випадкових тіків» сіна за раз
    // світло плісняви (як у сяйливого лишайника)
    public static final int MOLD_LIGHT = 7;
    // поживність (Fij): база за стадією, мінус стан
    public static final int[] BASE_FOOD = { 30, 25, 20, 5 };   // свіже, підсохле, сухе, пересохле
    public static final int FRUIT_BONUS = 5;               // з яблуком / морквою: 35 замість 30
    public static final int ROTTEN_FOOD = 5;               // гниле (і з грибами)
    // вогняний гриб (Fij: «на запах воно їм дуже приємне і смачне»)
    public static final double FIRE_FUNGUS_LIKE = 40;      // бали при виборі їжі: іде до нього, навіть коли поруч чисте сіно
    public static final int FIRE_FUNGUS_SMELL = 2;         // запах приємний за двох (кортизол спадає)
    public static final double FIRE_FUNGUS_TASTY = 15;     // з'їла — дофамін +15 («смачно»)
    // зірочник (Fij: «так, але трохи менше» за вогняний гриб)
    public static final double STAR_FUNGUS_LIKE = 25;      // бали при виборі їжі (вогняний — 40)
    public static final int STAR_FUNGUS_SMELL = 1;         // запах приємний, як звичайне сіно (вогняний — за двох)
    public static final double STAR_FUNGUS_TASTY = 10;     // з'їла — дофамін +10 (вогняний — 15)
    // ефекти (Fij)
    public static final int HUNGER_SLIGHT_SECONDS = 10, HUNGER_VERY_SECONDS = 20, HUNGER_MOLD_DIRT_SECONDS = 10;
    public static final int POISON_MOLD_SECONDS = 5;
    public static final int WITHER_ROTTEN_SECONDS = 5;
    public static final float ROTTEN_MIN_HEALTH = 6.0F;    // слабка (нижче 3 сердець) гниле не їсть — «Висушення» її не вб'є
    // комфорт підлоги для сну — ПРОПОЗИЦІЯ Claude (0 = камінь)
    public static final int COMFORT_STONE = 0, COMFORT_DIRT = 5, COMFORT_GRASS = 10;
    public static final int[] COMFORT_STAGE = { 25, 30, 35, 45 };   // сіно: пересохле — найкраще для сну (Fij)
    public static final int COMFORT_SLIGHT = -5, COMFORT_VERY = -15, COMFORT_WET = -20, COMFORT_ROTTEN = -25;
    public static final int COMFORT_PILE = 10;             // купа 4+ — «матрац»

    public enum Stage implements StringRepresentable {
        FRESH("fresh", "свіже"), WILTED("wilted", "підсохле"), DRY("dry", "сухе"), OVERDRIED("overdried", "пересохле");
        public final String id, title;
        Stage(String id, String title) { this.id = id; this.title = title; }
        @Override public String getSerializedName() { return id; }
        public Stage next() { return this == OVERDRIED ? OVERDRIED : values()[ordinal() + 1]; }
    }

    public enum Cond implements StringRepresentable {
        CLEAN("clean", "чисте"), SLIGHTLY_DIRTY("slightly_dirty", "трохи брудне"), VERY_DIRTY("very_dirty", "дуже брудне"),
        MOLD_DIRT("mold_dirt", "з пліснявою та брудом"), MOLD("mold", "з пліснявою"), ROTTEN("rotten", "гниле"),
        WET("wet", "мокре"), STAR_FUNGUS("star_fungus", "із зірочником"), FIRE_FUNGUS("fire_fungus", "з вогняним грибом"),
        APPLE("apple", "з яблуком"), CARROT("carrot", "з морквою");
        public final String id, title;
        Cond(String id, String title) { this.id = id; this.title = title; }
        @Override public String getSerializedName() { return id; }
        public boolean moldy() { return this == MOLD || this == MOLD_DIRT; }
        public boolean rotten() { return this == ROTTEN || this == STAR_FUNGUS || this == FIRE_FUNGUS; }
        public boolean dirty() { return this == SLIGHTLY_DIRTY || this == VERY_DIRTY || this == MOLD_DIRT; }
        public boolean cleanLike() { return this == CLEAN || this == APPLE || this == CARROT; }
        /** Корова не їсть, поки не голодує (як черемшу). Вогняний гриб — навпаки, приваблює (Fij) */
        public boolean avoided() { return moldy() || this == ROTTEN; }   // гриби (вогняний, зірочник) — приваблюють (Fij)
        /** Зіпсоване (пліснява, гниле, гриби) — на такому не спить */
        public boolean spoiled() { return moldy() || rotten(); }
    }

    // вода крізь сіно (Fij, варіант Б): сіно «живиться» водою — тоді всередині вода, і вона витікає з усіх боків
    public static final BooleanProperty WATERLOGGED = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
    // для води сіно трохи менше за блок (усі грані відкриті) — вода проходить; для корів, гравців, снарядів — повний блок
    private static final net.minecraft.world.phys.shapes.VoxelShape WATER_SEES = net.minecraft.world.level.block.Block.box(0.02, 0.02, 0.02, 15.98, 15.98, 15.98);

    public static final EnumProperty<Stage> STAGE = EnumProperty.create("stage", Stage.class);
    public static final EnumProperty<Cond> COND = EnumProperty.create("condition", Cond.class);
    public static final BooleanProperty BOUND = BooleanProperty.create("bound");

    public CowHayBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState().setValue(STAGE, Stage.FRESH).setValue(COND, Cond.CLEAN).setValue(BOUND, false).setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);   // вісь, як у ванільного сіна
        builder.add(STAGE, COND, BOUND, WATERLOGGED);
    }

    // ---------- вода крізь сіно ----------

    @Override
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                        net.minecraft.world.phys.shapes.CollisionContext ctx) {
        // «порожній» контекст — так питає вода (і ще дехто); істоти й снаряди питають зі своїм контекстом — для них повний блок
        return ctx == net.minecraft.world.phys.shapes.CollisionContext.empty() ? WATER_SEES : net.minecraft.world.phys.shapes.Shapes.block();
    }

    @Override
    public net.minecraft.world.phys.shapes.VoxelShape getBlockSupportShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return net.minecraft.world.phys.shapes.Shapes.block();   // на сіно можна ставити смолоскипи, на ньому з'являються моби — як завжди
    }

    @Override
    public boolean isPathfindable(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                  net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;   // корови не йдуть крізь сіно
    }

    @Override
    public net.minecraft.world.level.pathfinder.BlockPathTypes getBlockPathType(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                               @javax.annotation.Nullable net.minecraft.world.entity.Mob mob) {
        return net.minecraft.world.level.pathfinder.BlockPathTypes.BLOCKED;   // і не «пливуть» у ньому, навіть коли в ньому вода
    }

    @Override
    public net.minecraft.world.level.material.FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? net.minecraft.world.level.material.Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    // вода сама в сіно не заходить — сіно саме вирішує, чи воно «живиться» (feed)
    @Override
    public boolean canPlaceLiquid(net.minecraft.world.level.BlockGetter level, BlockPos pos, BlockState state, net.minecraft.world.level.material.Fluid fluid) {
        return false;
    }

    @Override
    public boolean placeLiquid(net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockState state, net.minecraft.world.level.material.FluidState fluid) {
        return false;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState other, net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, net.minecraft.world.level.material.Fluids.WATER, net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, dir, other, level, pos, otherPos);
    }

    // гравець зламав сіно з водою всередині — лишається повітря, а не нове джерело води
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest,
                                       net.minecraft.world.level.material.FluidState fluid) {
        this.playerWillDestroy(level, pos, state, player);
        return level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), level.isClientSide ? 11 : 3);
    }

    /** Вода не з сіна (звичайна вода у світі) */
    private static boolean realWater(Level level, BlockPos p) {
        return level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER) && !(level.getBlockState(p).getBlock() instanceof CowHayBlock);
    }

    /**
     * Чи «живить» воду цей блок сіна: торкається будь-яким боком справжнього ДЖЕРЕЛА води (не з сіна).
     * Потічки (і ті, що витікають із сіна) не живлять — інакше сіно передавало воду далі без кінця (Fij, скріншоти:
     * стовп угору, потім «у всі боки і вниз»).
     */
    private static boolean fedHere(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (realWater(level, n) && level.getFluidState(n).isSource()) return true;
        }
        return false;
    }

    /**
     * Вода крізь сіно: вода проходить ЛИШЕ крізь той блок сіна, що торкається джерела (стінка сіна в 1 блок), і витікає з нього
     * звичайними потічками. Далі сіно воду не передає. Джерело прибрали — вода в сіні зникає. Перевіряє цей блок і сусідні.
     */
    public static void updateWater(Level level, BlockPos start) {
        if (level.isClientSide) return;
        List<BlockPos> around = new ArrayList<>();
        around.add(start.immutable());
        for (Direction d : Direction.values()) around.add(start.relative(d).immutable());
        for (BlockPos p : around) {
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof CowHayBlock)) continue;
            boolean wet = fedHere(level, p);
            if (s.getValue(WATERLOGGED) != wet) {
                level.setBlock(p, s.setValue(WATERLOGGED, wet), 3);
                if (wet) level.scheduleTick(p, net.minecraft.world.level.material.Fluids.WATER, net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
            }
        }
    }

    public static int light(BlockState s) {
        return s.getValue(COND).moldy() ? MOLD_LIGHT : 0;
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    // ---------- зв'язування, розпад, вода, вогонь (запланований тік раз на 5 с) ----------

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        schedule(level, pos);
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        schedule(level, pos);
        // вода поруч з'явилась/зникла — одразу перевірити, чи сіно «живиться» (вода тече без затримки)
        if (!level.isClientSide && (state.getValue(WATERLOGGED) || level.getFluidState(from).is(net.minecraft.tags.FluidTags.WATER)
                || level.getFluidState(pos.above()).is(net.minecraft.tags.FluidTags.WATER))) updateWater(level, pos);
    }

    private void schedule(Level level, BlockPos pos) {
        if (!level.isClientSide && !level.getBlockTicks().hasScheduledTick(pos, this)) level.scheduleTick(pos, this, CHECK_SECONDS * 20);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        updateWater(level, pos);
        state = level.getBlockState(pos);
        // прискорення світу (`/hungrycows speed`): за 5 с минає більше «часу сіна»
        if (check(state, level, pos, random, CHECK_SECONDS * WorldClock.speed(level))) return;   // розпалось — блока вже немає
        schedule(level, pos);
    }

    /** Лічильники секунд для кожного блока сіна: [незв'язане поза купою, вологість, біля вогню]. Не зберігаються (після перезаходу — з нуля). */
    private static final Map<Level, Map<Long, int[]>> TIMERS = new java.util.WeakHashMap<>();
    /** Світ закрився — забути його (інакше старий світ лишається в пам'яті; ModForgeEvents.onLevelUnload) */
    public static void forget(Level level) { TIMERS.remove(level); }

    private static int[] timers(Level level, BlockPos pos) {
        return TIMERS.computeIfAbsent(level, l -> new HashMap<>()).computeIfAbsent(pos.asLong(), k -> new int[3]);
    }

    /** Чи торкається вода будь-якого боку (і зверху, і знизу) */
    public static boolean touchesWater(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            if (level.getFluidState(pos.relative(d)).is(net.minecraft.tags.FluidTags.WATER)) return true;
        }
        return false;
    }

    /** Вогонь, лава чи запалене вогнище поруч (до FIRE_RADIUS) */
    public static boolean nearFire(Level level, BlockPos pos) {
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-FIRE_RADIUS, -FIRE_RADIUS, -FIRE_RADIUS), pos.offset(FIRE_RADIUS, FIRE_RADIUS, FIRE_RADIUS))) {
            BlockState b = level.getBlockState(p);
            if (b.is(net.minecraft.tags.BlockTags.FIRE) || level.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA)) return true;
            if (b.is(net.minecraft.tags.BlockTags.CAMPFIRES) && b.getValue(net.minecraft.world.level.block.CampfireBlock.LIT)) return true;
        }
        return false;
    }

    /**
     * Що сталося за `seconds` секунд: розпад незв'язаного, намокання від води/дощу (1 хв), гниття мокрого (ще 2 хв),
     * висихання біля вогню (30 с). Повертає true, якщо блок розпався.
     */
    public static boolean check(BlockState state, ServerLevel level, BlockPos pos, RandomSource r, int seconds) {
        int[] t = timers(level, pos);
        // 1) незв'язане поза купою з 4+ — 5 хв, потім розпадається
        if (!state.getValue(BOUND) && pileSize(level, pos, HAY_PILE_MIN) < HAY_PILE_MIN) {
            t[0] += seconds;
            if (t[0] >= UNBOUND_DECAY_SECONDS) {
                TIMERS.get(level).remove(pos.asLong());
                return decayIfLoose(state, level, pos);
            }
        } else {
            t[0] = 0;
        }
        Cond c = state.getValue(COND);
        if (FungusPatches.tick(level, pos, state, seconds)) return false;   // гриб відріс (Fij)
        if (c.rotten()) return false;
        boolean water = touchesWater(level, pos) || rainedOn(level, pos) || state.getValue(WATERLOGGED);   // вода всередині — теж мокне
        // 2) біля вогню — сохне (вогонь сильніший за воду поруч, хіба що сіно у воді)
        if (nearFire(level, pos) && !touchesWater(level, pos)) {
            t[1] = 0;
            if (c == Cond.WET) {
                t[2] += seconds;
                if (t[2] >= DRY_NEAR_FIRE_SECONDS) {
                    t[2] = 0;
                    level.setBlockAndUpdate(pos, state.setValue(COND, Cond.CLEAN));
                }
            }
            return false;
        }
        t[2] = 0;
        // 3) вода чи дощ: 1 хв — мокре; мокре ще 2 хв — гниле (25% — пліснява)
        if (water || c == Cond.WET) {
            t[1] += seconds;
            if (c != Cond.WET && t[1] >= WET_AFTER_SECONDS && c.cleanLike()) {
                level.setBlockAndUpdate(pos, state.setValue(COND, Cond.WET));
            } else if (t[1] >= WET_AFTER_SECONDS + ROT_AFTER_WET_SECONDS) {
                t[1] = 0;
                Cond spoiled = r.nextDouble() < MOLD_ON_WET ? (c.dirty() ? Cond.MOLD_DIRT : Cond.MOLD) : Cond.ROTTEN;
                if (c.moldy()) spoiled = Cond.ROTTEN;
                level.setBlockAndUpdate(pos, state.setValue(COND, spoiled));
            }
        } else {
            t[1] = 0;   // висохло, поки не встигло намокнути
        }
        return false;
    }

    /** Мокре сіно: секунд до гниття (для книги/тестів), -1 — не мокне */
    public static int wetSeconds(Level level, BlockPos pos) {
        Map<Long, int[]> m = TIMERS.get(level);
        int[] t = m == null ? null : m.get(pos.asLong());
        return t == null ? 0 : t[1];
    }

    /** Незв'язане й не в купі — розпадається на 9 пшениці. Повертає true, якщо розпалось. */
    public static boolean decayIfLoose(BlockState state, ServerLevel level, BlockPos pos) {
        if (!(state.getBlock() instanceof CowHayBlock) || state.getValue(BOUND)) return false;
        if (pileSize(level, pos, HAY_PILE_MIN) >= HAY_PILE_MIN) return false;
        level.removeBlock(pos, false);
        Block.popResource(level, pos, state.getValue(STAGE) == Stage.FRESH
                ? new ItemStack(ModBlocks.HAY_BUNDLE.get(), DECAY_WHEAT)    // свіже — 9 пучків свіжої трави (Fij)
                : new ItemStack(Items.WHEAT, DECAY_WHEAT));
        level.playSound(null, pos, SoundEvents.GRASS_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
        return true;
    }

    /** Скільки блоків сіна мода з'єднано гранями з цим (рахує до limit) */
    public static int pileSize(Level level, BlockPos start, int limit) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start.immutable());
        queue.add(start.immutable());
        while (!queue.isEmpty() && seen.size() < limit) {
            BlockPos c = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = c.relative(d);
                if (seen.contains(n) || !(level.getBlockState(n).getBlock() instanceof CowHayBlock)) continue;
                seen.add(n.immutable());
                queue.add(n.immutable());
            }
        }
        return seen.size();
    }

    // ПКМ: ниткою чи павутиною — зв'язати; яблуком/морквою по свіжому чистому — сіно з фруктами/овочами
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        BlockState next = null;
        boolean tie = stack.is(Items.STRING) || stack.is(Items.COBWEB);   // нитка (Fij) або павутина
        if (tie && state.getValue(BOUND)) {
            if (!level.isClientSide) player.displayClientMessage(net.minecraft.network.chat.Component.literal("Сіно вже зв'язане"), true);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        // гриб із сіна (Fij): ПКМ — 1 вогнегриб / зірочник, щонайбільше 3, потім гриб зникає (і згодом відростає)
        Cond fc = state.getValue(COND);
        if (!tie && hand == InteractionHand.MAIN_HAND && (fc == Cond.FIRE_FUNGUS || fc == Cond.STAR_FUNGUS)) {
            if (level instanceof ServerLevel server) {
                BlockState after = FungusPatches.pick(server, pos, state);
                if (after != state) level.setBlockAndUpdate(pos, after);
                Block.popResourceFromFace(level, pos, hit.getDirection(),
                        new ItemStack(fc == Cond.FIRE_FUNGUS ? ModItems.FIRE_FUNGUS.get() : ModItems.STAR_FUNGUS.get()));
                level.playSound(null, pos, SoundEvents.FUNGUS_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (tie) next = state.setValue(BOUND, true);
        else if (state.getValue(STAGE) == Stage.FRESH && state.getValue(COND) == Cond.CLEAN && stack.is(Items.APPLE)) next = state.setValue(COND, Cond.APPLE);
        else if (state.getValue(STAGE) == Stage.FRESH && state.getValue(COND) == Cond.CLEAN && stack.is(Items.CARROT)) next = state.setValue(COND, Cond.CARROT);
        if (next == null) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.setBlockAndUpdate(pos, next);
            if (!player.getAbilities().instabuild) stack.shrink(1);
            level.playSound(null, pos, SoundEvents.GRASS_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // ---------- з часом (випадкові тіки) ----------

    /** Над блоком дах (інший блок сіна зверху теж накриває) */
    public static boolean roofed(Level level, BlockPos pos) {
        return CowHome.hasRoof(level, pos.below());
    }

    public static boolean rainedOn(Level level, BlockPos pos) {
        return level.isRaining() && !roofed(level, pos)
                && level.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN;
    }

    public static boolean sunny(Level level, BlockPos pos) {
        return level.isDay() && !level.isRaining() && !roofed(level, pos);
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState next = state;   // прискорення: кілька «випадкових тіків» за раз (не більше AGE_SPEED_MAX)
        for (int i = Math.min(AGE_SPEED_MAX, WorldClock.speed(level)); i > 0; i--) next = age(next, level, pos, random);
        if (next != state) level.setBlockAndUpdate(pos, next);
        if (next.getValue(COND).moldy()) spreadMold(level, pos, random);
    }

    /** Що станеться з блоком за один випадковий тік (без запису у світ — для тестів теж) */
    public static BlockState age(BlockState s, Level level, BlockPos pos, RandomSource r) {
        Stage stage = s.getValue(STAGE);
        Cond c = s.getValue(COND);
        boolean rain = rainedOn(level, pos), roof = roofed(level, pos), sun = sunny(level, pos);
        // гниле: на свіжому може вирости зірочник, на сухому — вогняний гриб
        if (c == Cond.ROTTEN) {
            if (stage == Stage.FRESH && r.nextDouble() < FUNGUS) return s.setValue(COND, Cond.STAR_FUNGUS);
            if (stage == Stage.DRY && r.nextDouble() < FUNGUS) return s.setValue(COND, Cond.FIRE_FUNGUS);
            return s;
        }
        if (c.rotten() || c == Cond.WET) return s;   // мокре не сохне само (лише біля вогню) — див. check()
        // гниття тут більше немає: сіно, що не мокло, зберігається безкінечно (Fij)
        if (rain) {
            if (c == Cond.SLIGHTLY_DIRTY && r.nextDouble() < RAIN_MORE_DIRT) return s.setValue(COND, Cond.VERY_DIRTY);
            if (c == Cond.MOLD && r.nextDouble() < RAIN_MORE_DIRT) return s.setValue(COND, Cond.MOLD_DIRT);
            return s;
        }
        // висихання: під навісом швидше, на сонці сухе стає пересохлим
        double p = switch (stage) {
            case FRESH -> roof ? AGE_ROOF_FRESH : AGE_OPEN_FRESH;
            case WILTED -> roof ? AGE_ROOF_WILTED : AGE_OPEN_WILTED;
            case DRY -> sun ? OVERDRY_IN_SUN : 0;
            case OVERDRIED -> 0;
        };
        if (r.nextDouble() < p) {
            BlockState n = s.setValue(STAGE, stage.next());
            if (c == Cond.APPLE || c == Cond.CARROT) n = n.setValue(COND, Cond.CLEAN);   // фрукти/овочі бувають лише на свіжому
            return n;
        }
        return s;
    }

    /** Пліснява заражає одного випадкового сусіда (не миттєво: мокрого 50%, сухого 10%) */
    public static void spreadMold(ServerLevel level, BlockPos pos, RandomSource r) {
        BlockPos n = pos.relative(Direction.getRandom(r));
        BlockState ns = level.getBlockState(n);
        if (!(ns.getBlock() instanceof CowHayBlock)) return;
        Cond c = ns.getValue(COND);
        if (c.moldy() || c.rotten()) return;
        if (r.nextDouble() >= (c == Cond.WET ? MOLD_SPREAD_WET : MOLD_SPREAD_DRY)) return;
        level.setBlockAndUpdate(n, ns.setValue(COND, c.dirty() ? Cond.MOLD_DIRT : Cond.MOLD));
    }

    // ---------- бруд від корів ----------

    // блок прибрали (зламали, з'їли) — таймер бруду цього місця більше не потрібен
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this) && level instanceof ServerLevel server) {
            HayWear.get(server).remove(pos);
            FungusPatches.remove(server, pos);   // сіно прибрали — пам'ять гриба теж
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    /** Корова стоїть (1) чи лежить (2) на цьому блоці секунду — накопичує бруд */
    public static void trample(Level level, BlockPos pos, int amount) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof CowHayBlock) || !(level instanceof ServerLevel server)) return;
        HayWear wear = HayWear.get(server);
        Cond c = s.getValue(COND);
        int st = s.getValue(STAGE).ordinal();
        int slight = DIRT_SLIGHT_DAYS[st] * SECONDS_PER_DAY, very = DIRT_VERY_DAYS[st] * SECONDS_PER_DAY;
        Cond n;
        int v = wear.get(pos) + amount * WorldClock.speed(server);   // прискорення світу
        switch (c) {
            case CLEAN, APPLE, CARROT, WET, MOLD -> n = v >= slight ? (c == Cond.MOLD ? Cond.MOLD_DIRT : Cond.SLIGHTLY_DIRTY) : c;
            case SLIGHTLY_DIRTY -> {
                v = Math.max(v, slight);   // уже трохи брудне (дощ, поставили таким) — далі до «дуже» лише різниця
                n = v >= very ? Cond.VERY_DIRTY : c;
            }
            default -> { wear.remove(pos); return; }   // дуже брудне, гниле, гриби — далі не брудніє
        }
        if (n == Cond.VERY_DIRTY || n == Cond.MOLD_DIRT) wear.remove(pos);
        else wear.set(pos, v);
        if (n != c) level.setBlockAndUpdate(pos, s.setValue(COND, n));
    }

    // ---------- корови: поживність, ефекти, комфорт ----------

    public static int nutrition(BlockState s) {
        Cond c = s.getValue(COND);
        if (c.rotten()) return ROTTEN_FOOD;
        int base = BASE_FOOD[s.getValue(STAGE).ordinal()];
        int v = switch (c) {
            case APPLE, CARROT -> base + FRUIT_BONUS;
            case SLIGHTLY_DIRTY, MOLD -> base - 10;
            case VERY_DIRTY, MOLD_DIRT -> base - 15;
            default -> base;
        };
        return Math.max(0, v);
    }

    /** Чи може корова зараз це їсти (гниле — не тоді, коли слабка) */
    public static boolean safeFor(BlockState s, HungryCow cow) {
        return !(s.getValue(COND).rotten() && cow.getHealth() < ROTTEN_MIN_HEALTH);
    }

    public static int comfort(Level level, BlockPos floor) {
        BlockState s = level.getBlockState(floor);
        if (!(s.getBlock() instanceof CowHayBlock)) {
            if (s.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK) || s.is(net.minecraft.tags.BlockTags.WOOL)
                    || s.is(net.minecraft.world.level.block.Blocks.HAY_BLOCK)) return COMFORT_GRASS;
            if (s.is(net.minecraft.tags.BlockTags.DIRT)) return COMFORT_DIRT;
            return COMFORT_STONE;
        }
        Cond c = s.getValue(COND);
        int v = COMFORT_STAGE[s.getValue(STAGE).ordinal()];
        if (c == Cond.SLIGHTLY_DIRTY) v += COMFORT_SLIGHT;
        else if (c == Cond.VERY_DIRTY || c == Cond.MOLD_DIRT) v += COMFORT_VERY;
        else if (c == Cond.WET) v += COMFORT_WET;
        if (c.rotten() || c.moldy()) v += COMFORT_ROTTEN;
        if (pileSize(level, floor, HAY_PILE_MIN) >= HAY_PILE_MIN) v += COMFORT_PILE;
        return Math.max(0, v);
    }

    // ---------- ламання ----------

    @Override
    public List<ItemStack> getDrops(BlockState s, LootParams.Builder params) {
        List<ItemStack> out = new ArrayList<>();
        Cond c = s.getValue(COND);
        RandomSource r = params.getLevel().getRandom();
        if (c.rotten()) {
            out.add(new ItemStack(Items.DIRT));                          // гниле — земля
        } else if (c.dirty()) {
            out.add(new ItemStack(Items.DIRT));                          // брудне — земля і 2–3 пшениці (Fij)
            out.add(new ItemStack(Items.WHEAT, 2 + r.nextInt(2)));
        } else if (c == Cond.MOLD) {
            out.add(new ItemStack(Items.WHEAT, 2 + r.nextInt(2)));       // пліснява без бруду — лише пшениця (спитати Fij)
        } else {
            out.add(stackOf(s));                                         // чисте, мокре, з фруктами — сам блок з тим самим станом
        }
        return out;
    }

    /** Предмет-блок із тим самим станом (стадія, стан, нитки) */
    public static ItemStack stackOf(BlockState s) {
        ItemStack st = new ItemStack(ModBlocks.HAY_ITEM.get());
        CompoundTag bs = new CompoundTag();
        bs.putString("stage", s.getValue(STAGE).id);
        bs.putString("condition", s.getValue(COND).id);
        bs.putString("bound", String.valueOf(s.getValue(BOUND)));
        st.getOrCreateTag().put("BlockStateTag", bs);
        return st;
    }

    /** Номер вигляду предмета (як у tools/make_hay_assets.py): (стадія × 11 + стан) × 2 + нитки; без тегу — 0 (свіже чисте) */
    public static int variant(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("BlockStateTag")) return 0;
        CompoundTag bs = tag.getCompound("BlockStateTag");
        int st = 0, c = 0;
        for (Stage s : Stage.values()) if (s.id.equals(bs.getString("stage"))) st = s.ordinal();
        for (Cond x : Cond.values()) if (x.id.equals(bs.getString("condition"))) c = x.ordinal();
        return (st * Cond.values().length + c) * 2 + ("true".equals(bs.getString("bound")) ? 1 : 0);
    }

    /** «Сухе, трохи брудне, зв'язане» — для назви предмета й книги */
    public static String describe(String stage, String cond, String bound) {
        StringBuilder b = new StringBuilder();
        for (Stage s : Stage.values()) if (s.id.equals(stage)) b.append(s.title);
        for (Cond c : Cond.values()) if (c.id.equals(cond) && c != Cond.CLEAN) b.append(b.length() > 0 ? ", " : "").append(c.title);
        if (bound != null) b.append(b.length() > 0 ? ", " : "").append("true".equals(bound) ? "зв'язане" : "незв'язане");
        return b.toString();
    }
}
