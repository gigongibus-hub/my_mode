package com.gigongibus.hungrycows.chop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;

/**
 * ЗЕМЛЯ Й РОСЛИНИ У ВИДОВБАНОМУ ДЕРЕВІ (Fij, 1.01): ПКМ блоком землі — засипає ямку до країв за її формою; ПКМ рослиною — садить рівно туди, куди клацнув; порожньою
 * рукою по рослині — забрати; лопатою — вибрати землю; мотикою — зорати (і поливати, бо висохне). Що на чому росте — правила самої гри. Рослини не ростуть далі (як у горщику). Лежить на шматку
 * (`WoodPiece.garden`), незмінне: кожна зміна дає нове. Велика діжка на кілька блоків засипається по блоку — у кожному своя земля.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.gigongibus.hungrycows.HungryCowsMod.MODID)
public final class Garden {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int SPACING = 5;                  // між рослинами стільки пікселів (Fij: «одна на 5×5»)
    public static final int NUDGE = 4;                    // клацнув заблизько до іншої — садить поруч, не далі стількох пікселів
    public static final int BIG_SIZE = 8, BIG_DEEP = 8;   // великі рослини (саджанці, високі квіти, кактус…): земля щонайменше 8 × 8 і 8 углиб (Fij)
    public static final int PICK = 3;                     // рослину беруть, клацнувши не далі стількох пікселів від стебла
    public static final float WATER = 10F / 256;          // полити грядку — стільки літрів на піксель її поверхні: блок 16 × 16 — ціле відро, менший горщик — менше
    public static final int WET = 7;                      // полита; висихає, як у майні: −1 за випадковий тік блока (у середньому раз на ~68 с), суха — наступного разу стає просто землею
    public static final int CLICK_GAP = 6;                // вибрав землю лопатою — ще стільки тіків затиснута кнопка сам горщик не ламає
    public static final double SOIL_KG = 1.3, SAND_KG = 1.6;      // кілограмів у літрі: земля, пісок

    /** Рослина: стебло над клітинкою землі (x, y, z) від нижнього кута шматка */
    public record Plant(Block block, int x, int y, int z) {}

    /** Ямка із землею одного виду */
    public static final class Bed {
        public final Block soil;
        final Dig cells;
        public final List<Plant> plants;
        /** Зорана (FARMLAND): скільки в ній води, 0…WET */
        public final int moist;
        /** Пораховане для малювання (лише гра гравця) */
        public Object mesh, meshFor;

        Bed(Block soil, Dig cells, List<Plant> plants) { this(soil, cells, plants, 0); }

        Bed(Block soil, Dig cells, List<Plant> plants, int moist) { this.soil = soil; this.cells = cells; this.plants = List.copyOf(plants); this.moist = moist; }

        Bed with(List<Plant> plants) { return new Bed(soil, cells, plants, moist); }

        public boolean tilled() { return soil == Blocks.FARMLAND; }

        /** Як виглядає: зорана — суха чи мокра */
        public BlockState state() { return tilled() ? soil.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, moist) : soil.defaultBlockState(); }

        /** Що лишається в руках: зорана — звичайна земля */
        Block item() { return tilled() ? Blocks.DIRT : soil; }

        /** Скільки літрів треба, щоб полити */
        float thirst() {
            int n = 0;
            for (int z = 0; z < cells.sz; z++) for (int x = 0; x < cells.sx; x++) if (top(x, z) >= 0) n++;
            return n * WATER * (WET - moist) / WET;
        }

        public boolean at(int x, int y, int z) { return x >= 0 && y >= 0 && z >= 0 && x < cells.sx && y < cells.sy && z < cells.sz && cells.gone(x, y, z); }

        /** Верхня клітинка землі в стовпчику; −1 — немає */
        public int top(int x, int z) {
            for (int y = cells.sy - 1; y >= 0; y--) if (at(x, y, z)) return y;
            return -1;
        }

        /** Скільки землі підряд уздовж осі через цю клітинку */
        public int extent(int x, int y, int z, Direction.Axis a) {
            int n = 1;
            for (int s = -1; s <= 1; s += 2) for (int i = s; at(x + (a == Direction.Axis.X ? i : 0), y + (a == Direction.Axis.Y ? i : 0), z + (a == Direction.Axis.Z ? i : 0)); i += s) n++;
            return n;
        }

        int count() { return Math.round((1 - cells.left()) * cells.sx * cells.sy * cells.sz); }

        boolean sand() { return soil.defaultBlockState().is(BlockTags.SAND); }
    }

    public final List<Bed> beds;

    private Garden(List<Bed> beds) { this.beds = List.copyOf(beds); }

    private static Garden of(List<Bed> beds) { return beds.isEmpty() ? null : new Garden(beds); }

    private Garden with(Bed old, Bed now) {
        List<Bed> l = new ArrayList<>(beds);
        if (old != null) l.remove(old);
        if (now != null) l.add(now);
        return of(l);
    }

    public boolean soil(int x, int y, int z) {
        for (Bed b : beds) if (b.at(x, y, z)) return true;
        return false;
    }

    public float litres() {
        float n = 0;
        for (Bed b : beds) n += b.count();
        return n * Basin.LITRES;
    }

    public double kg() {
        double k = 0;
        for (Bed b : beds) k += b.count() * Basin.LITRES * (b.sand() ? SAND_KG : SOIL_KG);
        return k;
    }

    /** Разом із шматком, повернутим справжнім поворотом (r і m — той самий) */
    Garden turned(Matrix3d r, int[] m) {
        List<Bed> l = new ArrayList<>();
        for (Bed b : beds) {
            Dig c = b.cells.turned(m);
            List<Plant> ps = new ArrayList<>();
            for (Plant p : b.plants) {
                Vector3d v = r.transform(new Vector3d(p.x + 0.5 - b.cells.sx / 2.0, p.y + 0.5 - b.cells.sy / 2.0, p.z + 0.5 - b.cells.sz / 2.0));
                ps.add(new Plant(p.block, (int) Math.floor(v.x + c.sx / 2.0), (int) Math.floor(v.y + c.sy / 2.0), (int) Math.floor(v.z + c.sz / 2.0)));
            }
            l.add(new Bed(b.soil, c, ps, b.moist));
        }
        return of(l);
    }

    // ================= що на чому росте =================

    /** Земля, якою можна засипати: усі види з майну */
    public static boolean isSoil(Block b) {
        BlockState s = b.defaultBlockState();
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.SOUL_SPEED_BLOCKS) || s.is(BlockTags.NYLIUM);
    }

    private static final Set<Block> SMALL = Set.of(Blocks.GRASS, Blocks.FERN, Blocks.DEAD_BUSH, Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM, Blocks.CRIMSON_FUNGUS, Blocks.WARPED_FUNGUS,
            Blocks.CRIMSON_ROOTS, Blocks.WARPED_ROOTS, Blocks.NETHER_SPROUTS, Blocks.PINK_PETALS);

    /** Дрібна — у будь-який горщик; решта — лише де місця 8 × 8 і 8 углиб */
    public static boolean small(Block b) { return SMALL.contains(b) || b.defaultBlockState().is(BlockTags.SMALL_FLOWERS); }

    /** Рослина, яку в майні садять на землю (а не в воду) */
    private static boolean plant(Block b) { return b instanceof IPlantable && !(b instanceof LiquidBlockContainer && !(b instanceof SimpleWaterloggedBlock)); }

    /** Чи росте на такій землі — питає саму гру */
    public static boolean grows(Block plant, Block soil) {
        return plant(plant) && soil.defaultBlockState().canSustainPlant(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP, (IPlantable) plant);
    }

    // ================= засипати =================

    /** Ямка для землі: як для води, але крізь дірочку в піксель не сиплеться, а край блока, за яким те саме дерево чи інший шматок, — стінка */
    private static final class Pit implements Basin.Shape {
        final Level level;
        final BlockPos pos;
        final WoodPiece w;
        final List<Basin.Pool> pools = new ArrayList<>();

        Pit(Level level, BlockPos pos, WoodPiece w) { this.level = level; this.pos = pos; this.w = w; }

        private boolean solid(int x, int y, int z) { return w.wood(x, y, z) || w.garden != null && w.garden.soil(x, y, z); }

        @Override
        public int at(int from, int to) {
            int x = Basin.x(to), y = Basin.y(to), z = Basin.z(to);
            if (x >= 0 && y >= 0 && z >= 0 && x < w.sx && y < w.sy && z < w.sz) return solid(x, y, z) ? Basin.WOOD : Basin.AIR;
            if (y >= w.sy || from == to) return Basin.OUT;
            int a = Basin.x(from), b = Basin.y(from), c = Basin.z(from);
            int narrow = (w.wood(a - 1, b, c) && w.wood(a + 1, b, c) ? 1 : 0) + (w.wood(a, b - 1, c) && w.wood(a, b + 1, c) ? 1 : 0) + (w.wood(a, b, c - 1) && w.wood(a, b, c + 1) ? 1 : 0);
            if (narrow >= 2) return Basin.WOOD;
            Direction d = Direction.fromDelta(x - a, y - b, z - c);
            int edge = w.pos(d.getAxis()) + (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? w.size(d.getAxis()) : 0);
            if (edge != 0 && edge != WoodPiece.FULL || edge == 0 == (d.getAxisDirection() == Direction.AxisDirection.POSITIVE)) return Basin.OUT;
            BlockState s = level.getBlockState(pos.relative(d));
            return s.is(Chopping.WOOD_PILE.get()) || Chopping.woodOf(s) != null ? Basin.WOOD : Basin.OUT;
        }

        @Override public List<Basin.Pool> pools() { return pools; }
        @Override public void add(Basin.Pool p) { pools.add(p); }
        @Override public void remove(Basin.Pool p) { pools.remove(p); }
    }

    /** Клітинки, які засипле земля, якщо сипати в клітинку шматка (x, y, z); null — тут не ямка */
    private static Dig pit(Level level, BlockPos pos, WoodPiece w, int x, int y, int z) {
        Pit s = new Pit(level, pos, w);
        int at = -1;
        if (x >= 0 && y >= 0 && z >= 0 && x < w.sx && y < w.sy && z < w.sz && !s.solid(x, y, z)) at = Basin.descend(s, Basin.cell(x, y, z));
        if (at < 0) {
            var tops = new it.unimi.dsi.fastutil.ints.IntArrayList();
            for (int c = 0; c < w.sz; c++) for (int a = 0; a < w.sx; a++) tops.add(Basin.cell(a, w.sy - 1, c));
            Basin.Pool best = Basin.best(s, tops, null);
            if (best == null) return null;
            at = best.cell;
        }
        Basin.pour(s, at, "", 1e9F, false);
        BitSet b = new BitSet();
        for (Basin.Pool p : s.pools) for (int c : p.region) {
            int a = Basin.x(c), h = Basin.y(c), d = Basin.z(c);
            if (a >= 0 && h >= 0 && d >= 0 && a < w.sx && h < w.sy && d < w.sz) b.set(Dig.at(w.sx, w.sz, a, h, d));
        }
        return b.cardinality() < Vessel.PRODUCT_FROM * w.volume() ? null : Dig.of(w.sx, w.sy, w.sz, b, java.util.stream.IntStream.empty());
    }

    // ================= ПКМ по купі =================

    /** Грядка під прицілом: шматок, ямка, клітинка землі, над якою клацнув */
    private record Spot(WoodPiece w, Bed bed, int x, int y, int z) {}

    private static Spot spot(WoodPileBlockEntity be, BlockPos pos, BlockHitResult hit) {
        double hx = (hit.getLocation().x - pos.getX()) * 16 - hit.getDirection().getStepX() * 0.01, hy = (hit.getLocation().y - pos.getY()) * 16, hz = (hit.getLocation().z - pos.getZ()) * 16 - hit.getDirection().getStepZ() * 0.01;
        for (WoodPiece w : be.pieces()) if (w.garden != null) {
            int x = (int) Math.floor(hx) - w.x, z = (int) Math.floor(hz) - w.z;
            for (Bed b : w.garden.beds) {
                int y = b.top(x, z);
                if (y >= 0 && hy >= w.y + y + 0.9) return new Spot(w, b, x, y, z);
            }
        }
        return null;
    }

    /** null — не сюди: далі звичайна дія. Обидві гри вирішують однаково */
    public static InteractionResult use(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, InteractionHand hand, BlockHitResult hit) {
        ItemStack s = p.getItemInHand(hand);
        if (be.strings() > 0) return null;
        Spot at = spot(be, pos, hit);
        if (s.isEmpty()) return at == null || p.isShiftKeyDown() ? null : pick(level, pos, be, p, hand, at);
        if (at != null && s.getItem() instanceof ShovelItem) return dig(level, pos, be, p, hand, at);
        if (at != null && s.getItem() instanceof HoeItem) return till(level, pos, be, p, hand, at);
        if (at != null && at.bed.tilled() && Vessel.waterIn(s) > 0) return water(level, pos, be, p, hand, at, hit);
        if (!(s.getItem() instanceof BlockItem i)) return null;
        if (at != null && plant(i.getBlock())) return plant(level, pos, be, p, s, i.getBlock(), at);
        return isSoil(i.getBlock()) && at == null ? fill(level, pos, be, p, s, i.getBlock(), hit) : null;
    }

    private static InteractionResult fill(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, ItemStack s, Block soil, BlockHitResult hit) {
        int i = Chopping.pieceAt(be.pieces(), pos, hit.getLocation(), hit.getDirection());
        if (i < 0 || be.pieces().get(i).dug == null) return null;
        WoodPiece w = be.pieces().get(i);
        Direction f = hit.getDirection();
        Dig cells = pit(level, pos, w, (int) Math.floor((hit.getLocation().x - pos.getX()) * 16 + f.getStepX() * 0.5) - w.x,
                (int) Math.floor((hit.getLocation().y - pos.getY()) * 16 + f.getStepY() * 0.5) - w.y, (int) Math.floor((hit.getLocation().z - pos.getZ()) * 16 + f.getStepZ() * 0.5) - w.z);
        if (cells == null) return null;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        Bed bed = new Bed(soil, cells, List.of());
        w.garden = w.garden == null ? of(List.of(bed)) : w.garden.with(null, bed);
        be.changed();                                     // була вода — витісняє (бризками)
        sound(level, pos, soil.defaultBlockState(), true);
        if (!p.getAbilities().instabuild) s.shrink(1);
        return InteractionResult.CONSUME;
    }

    private static InteractionResult plant(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, ItemStack s, Block plant, Spot at) {
        if (!grows(plant, at.bed.soil)) return InteractionResult.PASS;
        Spot best = null;
        int near = Integer.MAX_VALUE;
        boolean room = false;
        for (int dz = -NUDGE; dz <= NUDGE; dz++) for (int dx = -NUDGE; dx <= NUDGE; dx++) {
            int x = at.x + dx, z = at.z + dz, y = at.bed.top(x, z), d = dx * dx + dz * dz;
            if (y < 0 || d >= near || !free(at.w, x, z)) continue;
            room = true;
            if (!small(plant) && (at.bed.extent(x, y, z, Direction.Axis.X) < BIG_SIZE || at.bed.extent(x, y, z, Direction.Axis.Z) < BIG_SIZE || at.bed.extent(x, y, z, Direction.Axis.Y) < BIG_DEEP)) continue;
            near = d;
            best = new Spot(at.w, at.bed, x, y, z);
        }
        if (best == null) {
            if (!level.isClientSide && room) p.displayClientMessage(Component.translatable("info.hungrycows.garden.small"), true);
            return InteractionResult.CONSUME;
        }
        if (level.isClientSide) return InteractionResult.SUCCESS;
        List<Plant> l = new ArrayList<>(at.bed.plants);
        l.add(new Plant(plant, best.x, best.y, best.z));
        at.w.garden = at.w.garden.with(at.bed, at.bed.with(l));
        be.changed();
        sound(level, pos, plant.defaultBlockState(), true);
        if (!p.getAbilities().instabuild) s.shrink(1);
        return InteractionResult.CONSUME;
    }

    private static boolean free(WoodPiece w, int x, int z) {
        for (Bed b : w.garden.beds) for (Plant o : b.plants) if (Math.max(Math.abs(o.x - x), Math.abs(o.z - z)) < SPACING) return false;
        return true;
    }

    private static InteractionResult pick(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, InteractionHand hand, Spot at) {
        Plant got = null;
        for (Plant o : at.bed.plants) if (Math.max(Math.abs(o.x - at.x), Math.abs(o.z - at.z)) <= PICK
                && (got == null || Math.hypot(o.x - at.x, o.z - at.z) < Math.hypot(got.x - at.x, got.z - at.z))) got = o;
        if (got == null) return null;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        List<Plant> l = new ArrayList<>(at.bed.plants);
        l.remove(got);
        at.w.garden = at.w.garden.with(at.bed, at.bed.with(l));
        be.changed();
        sound(level, pos, got.block.defaultBlockState(), false);
        hand(p, new ItemStack(got.block));
        return InteractionResult.CONSUME;
    }

    /** Мотикою: як у майні — земля й трава стають зораною, груба й коренева — звичайною землею; де вже щось росте, не зорати */
    private static InteractionResult till(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, InteractionHand hand, Spot at) {
        Block b = at.bed.soil, to = b == Blocks.DIRT || b == Blocks.GRASS_BLOCK || b == Blocks.DIRT_PATH ? Blocks.FARMLAND : b == Blocks.COARSE_DIRT || b == Blocks.ROOTED_DIRT ? Blocks.DIRT : null;
        if (to == null || !at.bed.plants.isEmpty()) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        at.w.garden = at.w.garden.with(at.bed, new Bed(to, at.bed.cells, List.of()));
        be.changed();
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.HOE_TILL, SoundSource.BLOCKS, 1F, 1F);
        if (b == Blocks.ROOTED_DIRT) Block.popResource(level, pos.above(), new ItemStack(net.minecraft.world.item.Items.HANGING_ROOTS));
        p.getItemInHand(hand).hurtAndBreak(1, p, x -> x.broadcastBreakEvent(hand));
        return InteractionResult.CONSUME;
    }

    /** Полити зорану: води не досить — стільки, на скільки вистачило */
    private static InteractionResult water(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, InteractionHand hand, Spot at, BlockHitResult hit) {
        float need = at.bed.thirst();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (need <= 0) return InteractionResult.CONSUME;                 // вже мокра
        float got = Vessel.pourOut(p, hand, need);
        int now = Math.min(WET, at.bed.moist + Math.max(1, Math.round((WET - at.bed.moist) * got / need)));
        at.w.garden = at.w.garden.with(at.bed, new Bed(at.bed.soil, at.bed.cells, at.bed.plants, now));
        be.sync();
        Vessel.splash((ServerLevel) level, hit.getLocation(), Vessel.WATER, got);
        return InteractionResult.CONSUME;
    }

    /** Щотіку з купи: зорана сохне, як у майні (випадкові тіки), дощ поливає; зовсім суха — просто земля, і те, що на ній не росте, випадає (Fij, 2.01) */
    static void tick(ServerLevel level, BlockPos pos, WoodPileBlockEntity be) {
        boolean any = false;
        for (WoodPiece w : be.pieces()) if (w.garden != null) for (Bed b : w.garden.beds) any |= b.tilled();
        if (!any) return;
        for (int i = level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING); i > 0; i--) if (level.random.nextInt(4096) == 0) dry(level, pos, be);
    }

    /** Один випадковий тік блока */
    public static void dry(ServerLevel level, BlockPos pos, WoodPileBlockEntity be) {
        boolean rain = level.isRainingAt(pos.above());
        for (WoodPiece w : be.pieces()) if (w.garden != null) for (Bed b : w.garden.beds) {
            if (!b.tilled() || rain && b.moist == WET) continue;
            if (rain || b.moist > 0) w.garden = w.garden.with(b, new Bed(b.soil, b.cells, b.plants, rain ? WET : b.moist - 1));
            else {
                List<Plant> stay = new ArrayList<>();
                for (Plant o : b.plants) if (grows(o.block, Blocks.DIRT)) stay.add(o); else Block.popResource(level, pos.above(), new ItemStack(o.block));
                w.garden = w.garden.with(b, new Bed(Blocks.DIRT, b.cells, stay));
            }
        }
        be.sync();
    }

    // ---------- ЛКМ лопатою — вибрати землю ----------

    /** Хто й коли щойно вибрав землю; окремо для гри гравця й сервера (в одиночній грі «гравці» для мапи однакові) */
    private static final java.util.Map<Player, Long> DUG = new java.util.WeakHashMap<>(), DUG_CLIENT = new java.util.WeakHashMap<>();

    /** Копнув лопатою землю в горщику: зникає земля, а горщик стоїть (Fij, 2.01) */
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        Player p = e.getEntity();
        Level level = e.getLevel();
        if (e.isCanceled() || p.isSpectator() || !(p.getMainHandItem().getItem() instanceof ShovelItem) || !(level.getBlockEntity(e.getPos()) instanceof WoodPileBlockEntity be)
                || com.gigongibus.hungrycows.carry.Carrying.busy(p)) return;
        var dug = level.isClientSide ? DUG_CLIENT : DUG;
        Long last = dug.get(p);
        if (last != null && level.getGameTime() >= last && level.getGameTime() - last < CLICK_GAP) { dug.put(p, level.getGameTime()); e.setCanceled(true); return; }
        if (e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || !level.isClientSide && !(p instanceof net.minecraftforge.common.util.FakePlayer)) return;   // справжній: вирішує його гра, погляд знає вона
        if (!(p.pick(p.getBlockReach(), 1, false) instanceof BlockHitResult hit) || !hit.getBlockPos().equals(e.getPos())) return;
        Spot at = spot(be, e.getPos(), hit);
        if (at == null || be.strings() > 0) return;
        e.setCanceled(true);
        dug.put(p, level.getGameTime());
        int piece = be.pieces().indexOf(at.w), bed = at.w.garden.beds.indexOf(at.bed);
        if (level.isClientSide) com.gigongibus.hungrycows.ModNetwork.CHANNEL.sendToServer(new com.gigongibus.hungrycows.phys.TurnPacket(com.gigongibus.hungrycows.phys.TurnPacket.DIG, piece, e.getPos().immutable(), (byte) bed));
        else dig((net.minecraft.server.level.ServerPlayer) p, e.getPos(), piece, bed);
    }

    /** Сервер: гравець вибирає лопатою ямку bed шматка piece */
    public static void dig(net.minecraft.server.level.ServerPlayer p, BlockPos pos, int piece, int bed) {
        Level level = p.level();
        if (p.isSpectator() || com.gigongibus.hungrycows.carry.Carrying.busy(p) || !(p.getMainHandItem().getItem() instanceof ShovelItem) || !level.isLoaded(pos) || !p.mayInteract(level, pos) || !p.canReach(pos, 1.5)
                || !(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be) || be.strings() > 0 || piece < 0 || piece >= be.pieces().size()) return;
        WoodPiece w = be.pieces().get(piece);
        if (w.garden == null || bed < 0 || bed >= w.garden.beds.size()) return;
        DUG.put(p, level.getGameTime());                               // саме клацання приходить слідом — горщика не чіпає
        dig(level, pos, be, p, InteractionHand.MAIN_HAND, new Spot(w, w.garden.beds.get(bed), 0, 0, 0));
    }

    private static InteractionResult dig(Level level, BlockPos pos, WoodPileBlockEntity be, Player p, InteractionHand hand, Spot at) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        at.w.garden = at.w.garden.with(at.bed, null);
        be.changed();
        sound(level, pos, at.bed.soil.defaultBlockState(), false);
        if (!p.getAbilities().instabuild) hand(p, new ItemStack(at.bed.item()));
        for (Plant o : at.bed.plants) hand(p, new ItemStack(o.block));
        p.getItemInHand(hand).hurtAndBreak(1, p, x -> x.broadcastBreakEvent(hand));
        return InteractionResult.CONSUME;
    }

    private static void hand(Player p, ItemStack s) { if (!p.getInventory().add(s)) p.drop(s, false); }

    private static void sound(Level level, BlockPos pos, BlockState s, boolean put) {
        var t = s.getSoundType();
        level.playSound(null, pos, put ? t.getPlaceSound() : t.getBreakSound(), SoundSource.BLOCKS, (t.getVolume() + 1) / 2, t.getPitch() * 0.8F);
    }

    /** Посудину зламали, перекинули, згоріла: земля й рослини випадають */
    public static void drop(ServerLevel level, BlockPos pos, WoodPiece w) {
        if (w.garden == null) return;
        spill(level, pos, w.garden);
        w.garden = null;
    }

    static void spill(ServerLevel level, BlockPos pos, Garden g) {
        for (Bed b : g.beds) {
            level.levelEvent(2001, pos, Block.getId(b.soil.defaultBlockState()));
            Block.popResource(level, pos, new ItemStack(b.item()));
            for (Plant p : b.plants) Block.popResource(level, pos, new ItemStack(p.block));
        }
    }

    /** Прицілитись можна в саму рослину: стовпчики над землею {x0, y0, z0, x1, y1, z1}, пікселі в блоці */
    static List<float[]> outline(WoodPiece w) {
        List<float[]> l = new ArrayList<>();
        for (Bed b : w.garden.beds) for (Plant p : b.plants) {
            float x = w.x + p.x + 0.5F, y = w.y + p.y + 1, z = w.z + p.z + 0.5F;
            l.add(new float[]{ x - 2.5F, y, z - 2.5F, x + 2.5F, y + (p.block instanceof DoublePlantBlock ? 24 : 9), z + 2.5F });
        }
        return l;
    }

    // ================= збереження =================

    ListTag save() {
        ListTag l = new ListTag();
        for (Bed b : beds) {
            CompoundTag t = new CompoundTag();
            t.putString("Soil", BuiltInRegistries.BLOCK.getKey(b.soil).toString());
            if (b.moist > 0) t.putInt("Moist", b.moist);
            b.cells.save(t);
            ListTag ps = new ListTag();
            for (Plant p : b.plants) {
                CompoundTag o = new CompoundTag();
                o.putString("Block", BuiltInRegistries.BLOCK.getKey(p.block).toString());
                o.putIntArray("At", new int[]{ p.x, p.y, p.z });
                ps.add(o);
            }
            t.put("Plants", ps);
            l.add(t);
        }
        return l;
    }

    static Garden load(int sx, int sy, int sz, ListTag l) {
        List<Bed> beds = new ArrayList<>();
        for (Tag e : l) {
            CompoundTag t = (CompoundTag) e;
            Dig c = Dig.load(sx, sy, sz, t);
            if (c == null) continue;
            List<Plant> ps = new ArrayList<>();
            for (Tag q : t.getList("Plants", Tag.TAG_COMPOUND)) {
                int[] a = ((CompoundTag) q).getIntArray("At");
                Block b = block(((CompoundTag) q).getString("Block"));
                if (a.length == 3 && b != Blocks.AIR) ps.add(new Plant(b, a[0], a[1], a[2]));
            }
            Block soil = block(t.getString("Soil"));
            beds.add(new Bed(soil == Blocks.AIR ? Blocks.DIRT : soil, c, ps, t.getInt("Moist")));
        }
        return of(beds);
    }

    private static Block block(String id) {
        ResourceLocation r = ResourceLocation.tryParse(id);
        return r == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(r);
    }
}
