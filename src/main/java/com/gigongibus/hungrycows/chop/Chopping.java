package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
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
 * РОЗРУБКА ДЕРЕВА (Fij, 18.11: «Charged Attack + Power Gauge»). Колода темного дуба на землі (під нею твердий блок, над нею —
 * не стовбур і не листя) або шматок у купі. Затиснув ЛКМ із сокирою (не присівши) — з'являється рамка розрубу й шкала сили, що
 * наповнюється, поки тримаєш (`client/ChopClient`); рамка йде за поглядом гравця (Fij, 23.12), ↑/↓ — вздовж чи впоперек; пласко (горизонтально) рубається лише стовбур; відпустив — удар (`ChopPacket` → `chop`).
 * Розруб уздовж волокон легший за поперечний, більший шматок — важчий. Замало сили — сокира застрягає (наступний удар туди ж
 * доповнює); вистачило — розруб рівно по рамці; засильно — так само рівно, але тріски летять і сокира зношується вдвічі. Обидві частини лишаються лежати купою (`WoodPileBlock`): рубай далі
 * (половини → четвертини → … → 16), забирай ПКМ, складай будь-які разом.
 */
public final class Chopping {
    private Chopping() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int GAUGE_TICKS = 30;                // шкала сили наповнюється за 1,5 с, далі стоїть повна
    public static final float ALONG_BASE = 0.2F;             // скільки сили треба: уздовж волокон (розколоти) — від 0,2…
    public static final float ACROSS_BASE = 0.45F;           // …упоперек (перерубати) — від 0,45
    public static final float AREA_NEED = 0.5F;              // + 0,5 × площа розрубу / площа колоди (більше дерева — важче)
    // Fij (18.11: «рубиться криво й не по лінії») — розруб ЗАВЖДИ точно по рамці; було: забагато сили — лінія з'їжджала на 1–2
    // і губилось по пікселю. Тепер забагато — лише тріски летять і сокира зношується вдвічі.
    public static final float GOOD_RANGE = 0.2F;             // понад потрібне більше, ніж на стільки, — «засильно»
    public static final int HARD_EXTRA_WEAR = 1;             // засильний удар — сокира −1 ще
    public static final int MIN_PIECE = 1;                   // тонше 1 пікселя не рубається
    public static final double REACH = 6.0;                  // блоків
    public static final int AXE_WEAR = 1;                    // сокира −1 за удар
    // Fij (23.12): «прибрати можливість рубати горизонтально» — площина розрубу не може лежати пласко (крім стовбура дерева);
    // «лінія — там, куди гравець дивиться»
    public static final double FLAT_FROM = 0.75;             // вісь розрубу дивиться вгору більше, ніж на стільки (1 = прямо вгору), — «пласко»
    public static final int NOTCH_SNAP = 2;                  // дивишся ближче 2 пікс. до засічки — лінія стає точно на неї

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, HungryCowsMod.MODID);

    public static final RegistryObject<Block> WOOD_PILE = HungryCowsMod.BLOCKS.register("wood_pile", () ->
            // dynamicShape: форма залежить від вмісту — інакше гра запам'ятовує одну форму-заглушку як тверду (Fij, 23.12: шматки падали всередину купи)
            new WoodPileBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(1.0F).sound(SoundType.WOOD).noOcclusion().dynamicShape()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<WoodPileBlockEntity>> WOOD_PILE_BE = BLOCK_ENTITIES.register("wood_pile", () ->
            BlockEntityType.Builder.of(WoodPileBlockEntity::new, WOOD_PILE.get()).build(null));
    public static final RegistryObject<Item> WOOD_PIECE = HungryCowsMod.ITEMS.register("wood_piece", () ->
            new WoodPieceItem(new Item.Properties().stacksTo(16)));
    /** Перев'язана купа (Fij, 18.11): зламав перев'язану — вся купа одним предметом, поставив — стоїть так само */
    public static final RegistryObject<Item> WOOD_BUNDLE = HungryCowsMod.ITEMS.register("wood_bundle", () ->
            new WoodBundleItem(new Item.Properties().stacksTo(1)));

    public static void init() {
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
    }

    // ---------- що можна рубати ----------

    /** Ванільна колода темного дуба (Fij: «поки темний дуб») */
    public static boolean isDarkOak(BlockState s) {
        return s.is(Blocks.DARK_OAK_LOG) || s.is(Blocks.DARK_OAK_WOOD) || s.is(Blocks.STRIPPED_DARK_OAK_LOG) || s.is(Blocks.STRIPPED_DARK_OAK_WOOD);
    }

    /** Дуб (Fij, 19.11: повалений дуб рубається нашим способом) */
    public static boolean isOak(BlockState s) {
        return s.is(Blocks.OAK_LOG) || s.is(Blocks.OAK_WOOD) || s.is(Blocks.STRIPPED_OAK_LOG) || s.is(Blocks.STRIPPED_OAK_WOOD);
    }

    /** Ялина (Fij, 20.11: «додай ще сосну» — у грі сосни немає) */
    public static boolean isSpruce(BlockState s) {
        return s.is(Blocks.SPRUCE_LOG) || s.is(Blocks.SPRUCE_WOOD) || s.is(Blocks.STRIPPED_SPRUCE_LOG) || s.is(Blocks.STRIPPED_SPRUCE_WOOD);
    }

    /** Вид дерева колоди, яку можна рубати; null — не рубається */
    public static String woodOf(BlockState s) {
        return isDarkOak(s) ? WoodPiece.DARK_OAK : isOak(s) ? WoodPiece.OAK : isSpruce(s) ? WoodPiece.SPRUCE : null;
    }

    /**
     * Колода, що вже не росте (дерево, що стоїть, — `Felling`). Лежача — рубається будь-де, і над ямкою, на гілках чи на купі (Fij, 26.12: «є
     * місця, які неможливо розрубати»; раніше під нею мусив бути твердий верх). Та, що стоїть, — на твердому й без колоди чи листя над
     * нею (стовп будинку сокира ламає, як завжди).
     */
    public static boolean loggable(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (woodOf(s) == null) return false;
        if (s.hasProperty(RotatedPillarBlock.AXIS) && s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) return true;
        BlockState up = level.getBlockState(pos.above());
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                && !(up.is(BlockTags.LOGS) && up.hasProperty(RotatedPillarBlock.AXIS) && up.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y)
                && !up.is(BlockTags.LEAVES);
    }

    /** Шматки, які можна рубати на цьому місці (колода — одна ціла); null — тут нічого рубати */
    public static List<WoodPiece> targetPieces(BlockGetter level, BlockPos pos) {
        // стовбур дерева (Fij): ціла колода, рубати лише горизонтально (`Felling`)
        if (com.gigongibus.hungrycows.fell.Felling.isTrunk(level, pos)) {
            List<WoodPiece> l = new ArrayList<>();
            l.add(WoodPiece.whole(com.gigongibus.hungrycows.fell.Felling.cutAxis(level, pos), true, false, com.gigongibus.hungrycows.fell.Felling.woodAt(level, pos)));
            return l;
        }
        if (com.gigongibus.hungrycows.fell.Felling.isStump(level, pos)) {        // пень — те, що від колоди лишилось
            List<WoodPiece> l = new ArrayList<>();
            l.add(((com.gigongibus.hungrycows.fell.FellingCutBlockEntity) level.getBlockEntity(pos)).rest());
            return l;
        }
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) return pile.pieces().isEmpty() || pile.strings() > 0 ? null : pile.pieces();
        if (!loggable(level, pos)) return null;
        BlockState s = level.getBlockState(pos);
        Direction.Axis axis = s.hasProperty(RotatedPillarBlock.AXIS) ? s.getValue(RotatedPillarBlock.AXIS) : Direction.Axis.Y;
        String id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).getPath();
        boolean bark = !id.startsWith("stripped_");
        boolean allSides = id.endsWith("_wood");
        List<WoodPiece> l = new ArrayList<>();
        l.add(WoodPiece.whole(axis, bark, allSides, woodOf(s)));
        return l;
    }

    public static boolean holdsAxe(Player p) {
        return axe(p) != net.minecraft.world.item.ItemStack.EMPTY && !com.gigongibus.hungrycows.carry.Carrying.busy(p);   // несе колоду — руки зайняті
    }

    /** Котрою рукою рубає: перекинув сокиру в другу руку (клавіша F) — нею (Fij, 27.12); у головній руці інший інструмент — ні */
    public static InteractionHand axeHand(Player p) {
        var main = p.getMainHandItem().getItem();
        return !(main instanceof net.minecraft.world.item.TieredItem) && p.getOffhandItem().getItem() instanceof AxeItem ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    /** Сокира, якою рубає; EMPTY — немає */
    public static net.minecraft.world.item.ItemStack axe(Player p) {
        var s = p.getItemInHand(axeHand(p));
        return s.getItem() instanceof AxeItem ? s : net.minecraft.world.item.ItemStack.EMPTY;
    }

    /** Сокира в лівій руці (з огляду на те, котра рука в гравця головна) */
    public static boolean left(Player p) {
        return axeHand(p) == InteractionHand.MAIN_HAND == (p.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
    }

    /** Знос сокири */
    public static void wear(Player p, int n) {
        InteractionHand hand = axeHand(p);
        p.getItemInHand(hand).hurtAndBreak(n, p, pl -> pl.broadcastBreakEvent(hand));
    }

    /** Шматок, у який влучила точка (світові координати) на грані face; −1 — жоден */
    public static int pieceAt(List<WoodPiece> pieces, BlockPos pos, Vec3 hit, Direction face) {
        double px = (hit.x - pos.getX()) * 16 - face.getStepX() * 0.01, py = (hit.y - pos.getY()) * 16 - face.getStepY() * 0.01,
                pz = (hit.z - pos.getZ()) * 16 - face.getStepZ() * 0.01;
        for (int i = pieces.size() - 1; i >= 0; i--) if (pieces.get(i).contains(px, py, pz, 0.02)) return i;
        for (int i = pieces.size() - 1; i >= 0; i--) {                    // приціл у сніг — той шматок, на якому він лежить
            WoodPiece p = pieces.get(i);
            if (p.snow && py > p.y + p.sy && py < p.y + p.sy + 2.1 && p.contains(px, p.y + p.sy - 0.1, pz, 0.02)) return i;
        }
        return -1;
    }

    /** Куди дивиться гравець: шматок і грань (промінь крізь бруски); null — мимо */
    public static int[] pick(List<WoodPiece> pieces, BlockPos pos, Vec3 eye, Vec3 look) {
        Vec3 o = eye.subtract(pos.getX(), pos.getY(), pos.getZ()).scale(16), d = look;
        double best = Double.MAX_VALUE;
        int[] res = null;
        for (int i = 0; i < pieces.size(); i++) {
            WoodPiece p = pieces.get(i);
            double[] mn = { p.x, p.y, p.z }, mx = { p.x + p.sx, p.y + p.sy, p.z + p.sz }, oo = { o.x, o.y, o.z }, dd = { d.x, d.y, d.z };
            double tmin = 0, tmax = REACH * 16;
            int axis = -1;
            boolean ok = true;
            for (int a = 0; a < 3 && ok; a++) {
                if (Math.abs(dd[a]) < 1e-9) { if (oo[a] < mn[a] || oo[a] > mx[a]) ok = false; continue; }
                double t1 = (mn[a] - oo[a]) / dd[a], t2 = (mx[a] - oo[a]) / dd[a];
                if (t1 > t2) { double t = t1; t1 = t2; t2 = t; }
                if (t1 > tmin) { tmin = t1; axis = a; }
                tmax = Math.min(tmax, t2);
                if (tmin > tmax) ok = false;
            }
            if (!ok || axis < 0 || tmin >= best) continue;
            best = tmin;
            Direction.Axis ax = Direction.Axis.values()[axis];
            Direction face = Direction.fromAxisAndDirection(ax, dd[axis] > 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
            res = new int[]{ i, face.get3DDataValue(), (int) (tmin * 1000) };
        }
        return res;
    }

    /** Розруб пласкою (горизонтальною) площиною: axisWorld — куди вісь розрубу дивиться у світі */
    public static boolean flat(Vec3 axisWorld) {
        return Math.abs(axisWorld.y) > FLAT_FROM;
    }

    public static Vec3 unit(Direction.Axis a) {
        return new Vec3(a == Direction.Axis.X ? 1 : 0, a == Direction.Axis.Y ? 1 : 0, a == Direction.Axis.Z ? 1 : 0);
    }

    /** Чи можна так поставити лінію: не паралельно грані, на яку дивишся, не пласко, і є що ділити */
    public static boolean axisFits(WoodPiece p, Direction face, Direction.Axis a, java.util.function.Function<Direction.Axis, Vec3> world) {
        return a != face.getAxis() && p.size(a) >= 2 * MIN_PIECE && !flat(world.apply(a));
    }

    /**
     * Як поставити лінію: як уже стоїть (keep), інакше по засічці, інакше вздовж волокон, інакше впоперек; з двох однакових — та, що
     * йде від гравця вперед (як падає сокира). null — ніяк.
     */
    public static Direction.Axis chooseAxis(WoodPiece p, Direction face, Direction.Axis keep, Vec3 look, java.util.function.Function<Direction.Axis, Vec3> world) {
        if (keep != null && axisFits(p, face, keep, world)) return keep;
        if (p.notchAxis >= 0 && axisFits(p, face, Direction.Axis.values()[p.notchAxis], world)) return Direction.Axis.values()[p.notchAxis];
        Direction.Axis best = null;
        double bestScore = -1;
        for (Direction.Axis a : Direction.Axis.values()) {
            if (!axisFits(p, face, a, world)) continue;
            double score = (a == p.grain ? 0 : 10) + 1 - Math.abs(world.apply(a).dot(look));
            if (score > bestScore) { bestScore = score; best = a; }
        }
        return best;
    }

    /** Колода посеред стовбура (held) — лінія лише впоперек волокон; ніяк — null */
    public static Direction.Axis onlyAcross(WoodPiece p, Direction face, Direction.Axis a, boolean held, java.util.function.Function<Direction.Axis, Vec3> world) {
        if (!held) return a;
        // стовбур, що завис похило: уздовж він не колеться, тож упоперек — за будь-якого нахилу (Fij, 26.12)
        return p.grain != face.getAxis() && p.size(p.grain) >= 2 * MIN_PIECE ? p.grain : null;
    }

    /** Де лінія: піксель під прицілом (coord — у пікселях клітинки вздовж axis); біля засічки — точно на ній */
    public static int lineAt(WoodPiece p, Direction.Axis axis, double coord) {
        int at = (int) Math.round(coord - p.pos(axis));
        if (p.notchAxis == axis.ordinal() && Math.abs(at - p.notchAt) <= NOTCH_SNAP) return p.notchAt;
        return Math.max(MIN_PIECE, Math.min(p.size(axis) - MIN_PIECE, at));
    }

    /** Скільки сили треба, щоб розрубати шматок площиною поперек axis */
    public static float need(WoodPiece p, Direction.Axis axis) {
        return (axis == p.grain ? ACROSS_BASE : ALONG_BASE) + AREA_NEED * p.cutArea(axis) / (float) (WoodPiece.FULL * WoodPiece.FULL);
    }

    public enum Result { STUCK, CLEAN, HARD, NONE }

    /**
     * Сама розрубка (без світу): шматок index у списку, площина поперек axis на відстані at від початку шматка, сила 0…1.
     * Список змінюється: шматок замінюють дві частини (або лишається з засічкою).
     */
    public static Result chopPieces(List<WoodPiece> pieces, int index, Direction.Axis axis, int at, float power, RandomSource rnd) {
        if (index < 0 || index >= pieces.size()) return Result.NONE;
        WoodPiece p = pieces.get(index);
        int n = p.size(axis);
        if (n < 2 * MIN_PIECE || at < MIN_PIECE || at > n - MIN_PIECE) return Result.NONE;
        float need = need(p, axis);
        boolean sameNotch = p.notchAxis == axis.ordinal() && p.notchAt == at;
        float total = power + (sameNotch ? p.notch : 0);
        if (total < need) {                              // застрягла
            p.notch = total;
            p.notchAxis = axis.ordinal();
            p.notchAt = at;
            return Result.STUCK;
        }
        WoodPiece[] two = p.split(axis, at, 0);           // точно по рамці
        if (two == null) return Result.NONE;
        pieces.set(index, two[0]);
        pieces.add(index + 1, two[1]);
        return power > need + GOOD_RANGE ? Result.HARD : Result.CLEAN;
    }

    /** Удар гравця (з пакета): перевірки, розруб, звук, тріски, знос сокири */
    public static Result chop(ServerLevel level, Player player, BlockPos pos, int index, Direction.Axis axis, int at, float power) {
        return chop(level, player, pos, index, axis, at, power, null);
    }

    /** hit — точка прицілу гравця (null — за його поглядом) */
    public static Result chop(ServerLevel level, Player player, BlockPos pos, int index, Direction.Axis axis, int at, float power, Vec3 hit) {
        if (!holdsAxe(player) || player.isShiftKeyDown() || player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > REACH * REACH) return Result.NONE;
        if (com.gigongibus.hungrycows.fell.AxeStuck.is(player)) { com.gigongibus.hungrycows.fell.AxeStuck.tug(player); return Result.STUCK; }   // сокира в стовбурі
        if (com.gigongibus.hungrycows.fell.Felling.isStump(level, pos) || com.gigongibus.hungrycows.fell.Felling.isTrunk(level, pos))         // стовбур — зарубка, лише горизонтально
            return axis == com.gigongibus.hungrycows.fell.Felling.cutAxis(level, pos) && com.gigongibus.hungrycows.fell.Felling.stands(player, level, pos, com.gigongibus.hungrycows.fell.Felling.STAND_LAG) && com.gigongibus.hungrycows.fell.Felling.swing(player,
                    pos.getY() + (axis == Direction.Axis.Y ? at / 16.0 : 0) - com.gigongibus.hungrycows.fell.Felling.HIGH_LAG) != com.gigongibus.hungrycows.fell.Felling.Swing.NO ? com.gigongibus.hungrycows.fell.Felling.cut(level, player, pos, at, power, hit) : Result.NONE;
        if (flat(unit(axis))) return Result.NONE;                                // пласко — лише стовбур (Fij, 23.12)
        List<WoodPiece> pieces = targetPieces(level, pos);
        if (pieces == null) return Result.NONE;
        power = Math.max(0, Math.min(1, power));
        boolean wasLog = !(level.getBlockEntity(pos) instanceof WoodPileBlockEntity);
        List<WoodPiece> work = new ArrayList<>(pieces);
        WoodPiece target = index >= 0 && index < work.size() ? work.get(index).copy() : null;
        if (target != null) target.snow = false;                      // від удару сніг осипається
        if (target == null) return Result.NONE;
        if (wasLog) target.moist = com.gigongibus.hungrycows.weight.WetLogs.get(level, pos);
        else target.moist = com.gigongibus.hungrycows.weight.Moist.now(target.moist, com.gigongibus.hungrycows.weight.Moist.at(level, pos));
        work.set(index, target);
        if (axis != target.grain && com.gigongibus.hungrycows.phys.BlockSeam.held(level, pos, target)) return Result.NONE;     // посеред стовбура — лише впоперек
        Result big = com.gigongibus.hungrycows.phys.Giant.chop(level, player, pos, target, axis, at, power);       // товстий стовбур — одна лінія на всю товщину (Fij, 2.01)
        if (big != null) return big;
        at = com.gigongibus.hungrycows.phys.BlockSeam.stay(level, pos, target, axis, at);
        if (at == 0 || at == target.size(axis)) {                                 // рівно по стику колод (Fij, 25.12)
            Result s = com.gigongibus.hungrycows.phys.BlockSeam.chop(level, pos, target, axis, at, power);
            if (s != Result.NONE) effects(level, Vec3.atCenterOf(pos), target.wood, s, player);
            return s;
        }
        Result r = chopPieces(work, index, axis, at, power, level.random);
        if (r == Result.NONE) return r;
        // перерубав упоперек колоду, що лежить у ряд з іншими, — це один стовбур: відходить уся легша частина (Fij, 26.12)
        if (r != Result.STUCK && axis == target.grain && axis != Direction.Axis.Y && work.size() == 2 && target.cutArea(axis) == WoodPiece.FULL * WoodPiece.FULL) {
            WoodPiece a = work.get(0), b = work.get(1);
            boolean ja = com.gigongibus.hungrycows.phys.BlockSeam.seam(level, pos, a, axis, -1), jb = com.gigongibus.hungrycows.phys.BlockSeam.seam(level, pos, b, axis, 1);
            if (ja || jb) {
                com.gigongibus.hungrycows.phys.BlockSeam.across(level, pos, a, b, axis, ja, jb);
                effects(level, Vec3.atCenterOf(pos), target.wood, r, player);
                return r;
            }
        }
        // Fij (20.11): розрубані половинки розлітаються — фізичними тілами (`phys/WoodBodyEntity`), лягли — знову купа
        List<WoodPiece> halves = new ArrayList<>();
        WoodPiece stays = null;
        if (r != Result.STUCK) {
            halves.add(work.remove(index));
            halves.add(work.remove(index));
            // обрубав тонке — важча частина лишається в купі рівно там, де стояла (Fij, 24.12: «переходить сама в боки»)
            int heavy = halves.get(0).volume() >= halves.get(1).volume() ? 0 : 1;
            if (halves.get(heavy).volume() >= STAY_RATIO * halves.get(1 - heavy).volume()) stays = halves.get(heavy);
            if (stays != null) work.add(index, stays);
        }
        if (wasLog) {
            com.gigongibus.hungrycows.weight.WetLogs.take(level, pos);
            // купа спершу порожня: сусідів сповістити, коли шматки вже в ній, — інакше купа зверху думала, що під нею нічого немає
            level.setBlock(pos, work.isEmpty() ? Blocks.AIR.defaultBlockState() : WOOD_PILE.get().defaultBlockState(), work.isEmpty() ? 3 : 2 | 16);
        }
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            if (work.isEmpty()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            else pile.setPieces(work);
            if (wasLog) {
                level.getBlockState(pos).updateNeighbourShapes(level, pos, 3);
                level.blockUpdated(pos, WOOD_PILE.get());
            }
        }
        if (!halves.isEmpty()) flyApart(level, pos, halves, stays, axis, power, r == Result.HARD);
        // видно й чути
        effects(level, new Vec3(pos.getX() + (target.x + target.sx / 2.0) / 16, pos.getY() + (target.y + target.sy / 2.0) / 16,
                pos.getZ() + (target.z + target.sz / 2.0) / 16), target.wood, r, player);
        return r;
    }

    /** Звук, тріски, помах і знос сокири після удару (і по колоді, і по фізичному тілу) */
    public static void effects(ServerLevel level, Vec3 at, String wood, Result r, Player player) {
        BlockPos pos = BlockPos.containing(at);
        var chips = new BlockParticleOption(ParticleTypes.BLOCK, WoodPiece.block(wood, true).defaultBlockState());
        switch (r) {
            case STUCK -> {
                level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CHOP.get(), SoundSource.BLOCKS, 1F, 0.8F);
                level.sendParticles(chips, at.x, at.y, at.z, 3, 0.05, 0.05, 0.05, 0.02);
            }
            case CLEAN -> {
                level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.SPLIT.get(), SoundSource.BLOCKS, 1F, 1F);
                level.sendParticles(chips, at.x, at.y, at.z, 8, 0.1, 0.1, 0.1, 0.05);
            }
            case HARD -> {
                level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.SPLIT.get(), SoundSource.BLOCKS, 1.2F, 0.85F);
                level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 0.6F, 1.3F);
                level.sendParticles(chips, at.x, at.y, at.z, 24, 0.2, 0.2, 0.2, 0.12);
            }
            default -> {
                return;
            }
        }
        player.swing(axeHand(player), true);
        com.gigongibus.hungrycows.axe.HandAxe.splinter(player);          // шорсткий держак — часом скалка
        if (!player.getAbilities().instabuild)
            wear(player, AXE_WEAR + (r == Result.HARD ? HARD_EXTRA_WEAR : 0));
    }

    /** Ціла колода (блок) як шматок для розрубки; null — не рубається */
    public static WoodPiece pieceOfLog(BlockState s) {
        String wood = woodOf(s);
        if (wood == null) return null;
        Direction.Axis axis = s.hasProperty(RotatedPillarBlock.AXIS) ? s.getValue(RotatedPillarBlock.AXIS) : Direction.Axis.Y;
        String id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).getPath();
        return WoodPiece.whole(axis, !id.startsWith("stripped_"), id.endsWith("_wood"), wood);
    }

    // Fij (20.11: «відскакує занадто сильно») — було 1 + 1,5 × сила, угору 0,8, обертання 3
    public static final double SPLIT_SPEED = 0.35;           // половинки розпадаються: 0,35 бл./с …
    public static final double SPLIT_PER_POWER = 0.5;        // … + 0,5 за повну шкалу
    public static final double SPLIT_HARD = 1.5;             // засильно — у 1,5 раза швидше
    public static final double SPLIT_UP = 0.25;              // і ледь угору
    // Fij (24.12): «чому розрублене дерево розвертається саме» — обертання половинкам більше не додаємо (було до 1 рад/с)
    public static final double SPLIT_KEEP_UP = 0.6;          // високий тонкий шматок розходиться не швидше цієї частки від тієї швидкості, з якої впав би

    // Fij (24.12): обрубана кора лишалась стояти впритул до колоди — здавалось, що кора знову з'явилась
    public static final int SLAB_FALLS = 2;                  // пластинка до 2 пікс. завтовшки не стоїть, а відпадає назовні
    public static final double SLAB_TIP = 2.0;               // …з таким обертанням (рад/с)

    public static final double STAY_RATIO = 2.0;             // частина, важча за іншу хоч у стільки разів, не рухається зовсім — відлітає лише менша

    /** Дві половинки — у різні боки від площини розрубу (вниз, у землю, не летять), трохи вгору; не обертаються */
    private static void flyApart(ServerLevel level, BlockPos pos, List<WoodPiece> halves, WoodPiece stays, Direction.Axis axis, float power, boolean hard) {
        double speed = (SPLIT_SPEED + SPLIT_PER_POWER * power) * (hard ? SPLIT_HARD : 1);
        double all = 0;
        for (WoodPiece q : halves) all += q.volume();
        for (int i = 0; i < halves.size(); i++) {
            double sg = i == 0 ? -1 : 1;
            WoodPiece hp = halves.get(i);
            if (hp == stays) continue;
            double share = 2 * (1 - hp.volume() / all);              // важча частина майже не рухається, легша відлітає (рівні — порівну)
            boolean slab = axis != Direction.Axis.Y && hp.size(axis) <= SLAB_FALLS && hp.sy > 2 * SLAB_FALLS;
            double hh = hp.sy / 32.0, ht = hp.size(axis) / 32.0;
            double limit = SPLIT_KEEP_UP * Math.sqrt(2 * com.gigongibus.hungrycows.phys.PhysicsWorld.GRAVITY * (Math.sqrt(hh * hh + ht * ht) - hh));
            org.joml.Vector3d v = new org.joml.Vector3d(axis == Direction.Axis.X ? sg : 0, axis == Direction.Axis.Y ? sg : 0, axis == Direction.Axis.Z ? sg : 0)
                    .mul(slab ? speed * share : Math.min(speed * share, limit));
            org.joml.Vector3d tip = slab ? new org.joml.Vector3d(0, 1, 0).cross(new org.joml.Vector3d(v).normalize()).mul(SLAB_TIP) : new org.joml.Vector3d();
            if (v.y < 0) v.y = 0;
            v.y += SPLIT_UP * (0.5 + power) * Math.min(1, share);
            com.gigongibus.hungrycows.phys.WoodBodyEntity.spawnPiece(level, hp,
                    new org.joml.Vector3d(pos.getX(), pos.getY(), pos.getZ()), v, tip);
        }
    }

    /** Для клієнта: чи можна рубати те, на що дивиться гравець */
    public static boolean canChop(Level level, Player p, BlockPos pos) {
        return holdsAxe(p) && !p.isShiftKeyDown() && targetPieces(level, pos) != null;
    }
}
