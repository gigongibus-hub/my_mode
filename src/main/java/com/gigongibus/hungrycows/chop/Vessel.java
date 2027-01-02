package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.CowWheel;
import com.gigongibus.hungrycows.MilkQuality;
import com.gigongibus.hungrycows.ModItems;
import com.gigongibus.hungrycows.QualityMilkBucketItem;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.phys.FallenLogs;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ВИРІБ З ДЕРЕВА (Fij, 1.01): форма сама вирішує, що це. Вирізаний зубилом шматок, у якому тримається рідина, — посудина, без жодних нових предметів.
 * Скільки й до якого рівня — рахує `Basin`; тут — вода в купі (`WoodPileBlockEntity.pools`), у предметі (NBT `Liquid`), відро, водойма, вилити.
 */
public final class Vessel {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float BUCKET = 10;                // літрів у відрі (Fij: справжнє відро)
    public static final float PRODUCT_FROM = 0.05F;       // «Виріб з дерева»: порожнина — хоч така частка розмірів шматка (подряпина — ще ні)
    public static final int MAX_BLOCKS = 64;              // посудина щонайбільше на стільки блоків
    public static final String WATER = "water", MILK = "milk";       // молоко нашої корови — «milk:A» (з якістю)

    private Vessel() {}

    public static boolean water(String kind) { return WATER.equals(kind); }

    // ================= один шматок =================

    /** Що вміє форма: як повернути отвором догори, скільки літрів у всі ямки, дно найбільшої (у повернутому шматку) */
    public record Info(Matrix3d up, float litres, int seed) {}

    private static final Info NOTHING = new Info(new Matrix3d(), 0, -1);
    private record Key(Dig dug, Carve carve) {}
    private static final Map<Key, Info> INFO = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Info> e) { return size() > 256; }
    });

    /** Шматок сам по собі (у руці): за його межами — назовні */
    private static final class One implements Basin.Shape {
        final WoodPiece w;
        final List<Basin.Pool> pools = new ArrayList<>();
        One(WoodPiece w) { this.w = w; }

        @Override
        public int at(int from, int to) {
            int x = Basin.x(to), y = Basin.y(to), z = Basin.z(to);
            return x < 0 || y < 0 || z < 0 || x >= w.sx || y >= w.sy || z >= w.sz ? Basin.OUT : w.wood(x, y, z) ? Basin.WOOD : Basin.AIR;
        }

        @Override public List<Basin.Pool> pools() { return pools; }
        @Override public void add(Basin.Pool p) { pools.add(p); }
        @Override public void remove(Basin.Pool p) { pools.remove(p); }
    }

    private static IntArrayList tops(WoodPiece w, int dx, int dy, int dz) {
        IntArrayList l = new IntArrayList();
        for (int z = 0; z < w.sz; z++) for (int x = 0; x < w.sx; x++) l.add(Basin.cell(dx + x, dy + w.sy - 1, dz + z));
        return l;
    }

    public static Info info(WoodPiece w) {
        if (w.dug == null) return NOTHING;
        return INFO.computeIfAbsent(new Key(w.dug, w.carve), k -> {
            Info best = NOTHING;
            Set<Direction> done = new HashSet<>();
            for (Quaterniond q : WoodPiece.turnsNear(new Quaterniond())) {
                Matrix3d m = new Matrix3d().rotation(q);
                Vector3d u = m.transformTranspose(new Vector3d(0, 1, 0));
                if (!done.add(Direction.getNearest(u.x, u.y, u.z))) continue;      // той самий бік угорі
                WoodPiece r = w.rotated(m);
                float[] sum = { 0 };
                Basin.Pool p = Basin.best(new One(r), tops(r, 0, 0, 0), sum);
                if (p != null && sum[0] > best.litres + Basin.EPS) best = new Info(m, sum[0], p.cell);
            }
            return best;
        });
    }

    /** Форма щось уміє (поки — тримати рідину) */
    public static boolean product(WoodPiece w) {
        return w.dug != null && info(w).litres >= PRODUCT_FROM * w.volume() * Basin.LITRES;
    }

    /** Той самий шматок отвором догори */
    public static WoodPiece upright(WoodPiece w) {
        WoodPiece r = w.garden != null ? w.copy() : w.rotated(info(w).up);
        r.x = r.y = r.z = 0;
        return r;
    }

    /** Отвором догори, довшим боком уздовж along */
    static List<WoodPiece> ways(WoodPiece w, Direction.Axis along) {
        WoodPiece a = upright(w), b = a.rotated(new Matrix3d().rotateY(Math.PI / 2));
        return List.of(a.size(along) >= b.size(along) ? a : b);
    }

    /** Вода в шматку з руки (отвором догори): спершу в найбільшу ямку, решта — в інші. Для вигляду; однакове рахується раз */
    private record Drawn(Key key, String kind, float litres) {}
    private static final Map<Drawn, List<Basin.Pool>> DRAWN = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Drawn, List<Basin.Pool>> e) { return size() > 128; }
    });

    public static List<Basin.Pool> inside(WoodPiece upright, Liquid l) {
        return DRAWN.computeIfAbsent(new Drawn(new Key(upright.dug, upright.carve), l.kind, l.litres), k -> {
            One one = new One(upright);
            pourAll(one, tops(upright, 0, 0, 0), l.kind, l.litres);
            for (Basin.Pool p : one.pools) p.region = null;
            return List.copyOf(one.pools);
        });
    }

    /** У найбільшу ямку, що не влізло — в наступні; повертає зайве */
    private static float pourAll(Basin.Shape s, IntArrayList tops, String kind, float litres) {
        Basin.Pool best = Basin.best(s, tops, null);
        if (best == null) return litres;
        float rest = Basin.pour(s, best.cell, kind, litres, true);
        for (int i = 0; i < tops.size() && rest > Basin.EPS; i++) if (s.at(tops.getInt(i), tops.getInt(i)) == Basin.AIR) rest = Basin.pour(s, tops.getInt(i), kind, rest, true);
        return rest;
    }

    // ================= предмет =================

    public record Liquid(String kind, float litres) {}

    public static Liquid liquid(ItemStack s) {
        if (!(s.getItem() instanceof WoodPieceItem) && !com.gigongibus.hungrycows.carry.Armful.is(s) || s.getTag() == null || !s.getTag().contains("Liquid")) return null;
        CompoundTag t = s.getTag().getCompound("Liquid");
        return new Liquid(t.getString("Kind"), t.getFloat("L"));
    }

    public static ItemStack with(ItemStack s, Liquid l) {
        if (l == null || l.litres < Basin.EPS) {
            if (s.getTag() != null) s.getTag().remove("Liquid");
            return s;
        }
        CompoundTag t = new CompoundTag();
        t.putString("Kind", l.kind);
        t.putFloat("L", l.litres);
        s.getOrCreateTag().put("Liquid", t);
        return s;
    }

    /** Скільки літрів рідини в предметі (літр ≈ кілограм) */
    public static float litres(ItemStack s) {
        Liquid l = liquid(s);
        return l == null ? 0 : l.litres;
    }

    // ================= у світі =================

    /** Купи й колоди поваленого дерева, що ЗРОСЛИСЬ разом, — одна форма; окремо покладені шматки — щілина, крізь неї тече */
    /** Сусідній блок b — те саме повалене дерево, що й шматок w у блоці a, і між ними не рубали: його шматок; null — ні */
    static WoodPiece joined(ServerLevel l, BlockPos a, WoodPiece w, BlockPos b, Direction d) {
        if (d == null || !l.isLoaded(b) || !whole(w, d)) return null;
        FallenLogs logs = FallenLogs.get(l);
        if (!logs.isFallen(l, a) || !logs.isFallen(l, b)) return null;
        if (l.getBlockEntity(b) instanceof WoodPileBlockEntity pile) {
            for (WoodPiece o : pile.pieces()) if (o.grain == w.grain && o.wood.equals(w.wood) && whole(o, d.getOpposite())) return o;
            return null;
        }
        WoodPiece o = Chopping.pieceOfLog(l.getBlockState(b));
        return o != null && o.grain == w.grain && o.wood.equals(w.wood) ? o : null;
    }

    /** Шматок доходить до краю клітинки з боку d, і там його не рубали */
    private static boolean whole(WoodPiece w, Direction d) {
        int lo = w.pos(d.getAxis()), hi = lo + w.size(d.getAxis());
        return (w.cut >> d.get3DDataValue() & 1) == 0 && (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? hi == WoodPiece.FULL : lo == 0);
    }

    private static final class World implements Basin.Shape {
        private record Member(WoodPileBlockEntity pile, WoodPiece w) {}
        final Level level;
        final BlockPos base;
        final Map<BlockPos, Member> members = new HashMap<>();
        final Set<WoodPileBlockEntity> changed = new HashSet<>();

        World(Level level, BlockPos base, WoodPileBlockEntity pile, WoodPiece w) {
            this.level = level;
            this.base = base;
            members.put(base, new Member(pile, w));
        }

        BlockPos block(int c) { return base.offset(Basin.x(c) >> 4, Basin.y(c) >> 4, Basin.z(c) >> 4); }

        int cell(BlockPos b, int x, int y, int z) {
            return Basin.cell((b.getX() - base.getX()) * 16 + x, (b.getY() - base.getY()) * 16 + y, (b.getZ() - base.getZ()) * 16 + z);
        }

        @Override
        public int at(int from, int to) {
            int fx = Basin.x(from) >> 4, fy = Basin.y(from) >> 4, fz = Basin.z(from) >> 4, tx = Basin.x(to) >> 4, ty = Basin.y(to) >> 4, tz = Basin.z(to) >> 4;
            Member m;
            if (lastX == tx && lastY == ty && lastZ == tz && last != null) m = last;
            else {
                BlockPos b = base.offset(tx, ty, tz);
                m = members.get(b);
                if (m == null && (fx != tx || fy != ty || fz != tz)) {
                    BlockPos a = base.offset(fx, fy, fz);
                    Member was = members.get(a);
                    if (was != null && members.size() < MAX_BLOCKS) m = joined(a, was.w, b, Direction.fromDelta(tx - fx, ty - fy, tz - fz));
                    if (m != null) members.put(b, m);
                }
                if (m == null) return Basin.OUT;
                last = m;
                lastX = tx; lastY = ty; lastZ = tz;
            }
            int x = Basin.x(to) & 15, y = Basin.y(to) & 15, z = Basin.z(to) & 15;
            if (m.w.wood(x - m.w.x, y - m.w.y, z - m.w.z) || m.w.garden != null && m.w.garden.soil(x - m.w.x, y - m.w.y, z - m.w.z)) return Basin.WOOD;
            if (m.pile != null) for (WoodPiece o : m.pile.pieces()) if (o != m.w && o.wood(x - o.x, y - o.y, z - o.z)) return Basin.LOOSE;
            return Basin.AIR;
        }

        private Member last;
        private int lastX, lastY, lastZ;

        /** Сусідня клітинка b — те саме дерево: обидві з поваленого стовбура, волокна ті самі й між ними не рубали */
        private Member joined(BlockPos a, WoodPiece w, BlockPos b, Direction d) {
            WoodPiece o = level instanceof ServerLevel l ? Vessel.joined(l, a, w, b, d) : null;
            return o == null ? null : new Member(level.getBlockEntity(b) instanceof WoodPileBlockEntity pile ? pile : null, o);
        }

        @Override
        public List<Basin.Pool> pools() {
            List<Basin.Pool> l = new ArrayList<>();
            for (var e : members.entrySet()) if (e.getValue().pile != null)
                for (Basin.Pool p : e.getValue().pile.pools) {
                    Basin.Pool q = new Basin.Pool(cell(e.getKey(), Basin.x(p.cell), Basin.y(p.cell), Basin.z(p.cell)), p.kind, p.litres);
                    l.add(q);
                }
            return l;
        }

        @Override
        public void add(Basin.Pool p) {
            BlockPos b = block(p.cell);
            Member m = members.get(b);
            int dx = (b.getX() - base.getX()) * 16, dy = (b.getY() - base.getY()) * 16, dz = (b.getZ() - base.getZ()) * 16;
            Basin.Pool q = new Basin.Pool(Basin.cell(Basin.x(p.cell) - dx, Basin.y(p.cell) - dy, Basin.z(p.cell) - dz), p.kind, p.litres);
            q.top = p.top - dy;
            q.part = p.part;
            for (int c : p.surface) q.surface.add(Basin.cell(Basin.x(c) - dx, Basin.y(c) - dy, Basin.z(c) - dz));
            m.pile.pools.add(q);
            changed.add(m.pile);
        }

        @Override
        public void remove(Basin.Pool p) {
            BlockPos b = block(p.cell);
            WoodPileBlockEntity pile = members.get(b).pile;
            pile.pools.removeIf(o -> cell(b, Basin.x(o.cell), Basin.y(o.cell), Basin.z(o.cell)) == p.cell);
            changed.add(pile);
        }

        void show() { changed.forEach(WoodPileBlockEntity::sync); }
    }

    /** Шматок, на який стече вода з клітинки цієї купи: просто під нею (до блока нижче) */
    private static World under(Level level, WoodPileBlockEntity be, int cell) {
        int x = Basin.x(cell) & 15, z = Basin.z(cell) & 15;
        BlockPos b = be.getBlockPos();
        WoodPileBlockEntity pile = be;
        for (int y = Basin.y(cell); y >= -WoodPiece.FULL; y--) {
            if (y < 0 && pile == be && !(level.getBlockEntity(b = b.below()) instanceof WoodPileBlockEntity)) return null;
            if (y < 0 && pile == be) pile = (WoodPileBlockEntity) level.getBlockEntity(b);
            for (WoodPiece w : pile.pieces()) if (w.wood(x - w.x, (y & 15) - w.y, z - w.z)) {
                World s = new World(level, b, pile, w);
                if (pile != be) s.at(s.cell(b, x, 15, z), s.cell(be.getBlockPos(), x, 0, z));      // верхня клітинка — того самого стовбура?
                return s;
            }
        }
        return null;
    }

    /** Купа змінилась (різали, рубали, забрали шматок): уся вода поруч шукає рівень знову; зайве — бризками (Fij) */
    public static void settle(Level level, BlockPos at) {
        if (!(level instanceof ServerLevel l)) return;
        List<WoodPileBlockEntity> all = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>(List.of(at));
        seen.add(at);
        boolean wet = false;
        while (!q.isEmpty() && all.size() < MAX_BLOCKS) {
            BlockPos b = q.poll();
            if (!l.isLoaded(b)) { if (!b.equals(at)) return; continue; }      // край завантаженого світу — не чіпати
            if (!(l.getBlockEntity(b) instanceof WoodPileBlockEntity be)) { if (!b.equals(at)) continue; }
            else { all.add(be); wet |= !be.pools.isEmpty(); }
            for (Direction d : Direction.values()) if (seen.add(b.relative(d))) q.add(b.relative(d));
        }
        if (!wet) return;
        record Was(WoodPileBlockEntity be, Basin.Pool p) {}
        List<Was> was = new ArrayList<>();
        for (WoodPileBlockEntity be : all) {
            for (Basin.Pool p : be.pools) was.add(new Was(be, p));
            be.pools.clear();
        }
        for (Was w : was) {
            int c = w.p.cell;
            World s = under(l, w.be, c);
            float rest = w.p.litres;
            if (s != null) {
                int start = s.cell(w.be.getBlockPos(), Basin.x(c), Basin.y(c), Basin.z(c));
                for (int i = 0; i < WoodPiece.FULL && s.at(start, start) == Basin.WOOD; i++) start += 1 << 20;      // на дно щось поклали
                rest = Basin.pour(s, start, w.p.kind, rest, false);
            }
            if (rest > 0.1F) splash(l, Vec3.atLowerCornerOf(w.be.getBlockPos()).add((Basin.x(c) + 0.5) / 16, (Basin.y(c) + 0.5) / 16, (Basin.z(c) + 0.5) / 16), w.p.kind, rest);
        }
        for (WoodPileBlockEntity be : all) be.sync();
    }

    /** Купи вже немає (зламали, стала тілом, згоріла): її вода — бризками, сусідня — шукає рівень */
    public static void gone(Level level, BlockPos pos, List<Basin.Pool> had) {
        if (!(level instanceof ServerLevel l)) return;
        for (Basin.Pool p : had) splash(l, Vec3.atCenterOf(pos), p.kind, p.litres);
        for (Direction d : Direction.values()) if (l.isLoaded(pos.relative(d)) && l.getBlockEntity(pos.relative(d)) instanceof WoodPileBlockEntity) settle(l, pos.relative(d));
    }

    /** Розлилось (Fij: «за бризки») */
    public static void splash(ServerLevel level, Vec3 at, String kind, float litres) {
        int n = (int) Math.min(40, 4 + litres);
        if (water(kind)) level.sendParticles(ParticleTypes.SPLASH, at.x, at.y + 0.1, at.z, n, 0.3, 0.1, 0.3, 0.1);
        else level.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y + 0.1, at.z, n, 0.3, 0.1, 0.3, 0);      // краплі молока, як коли доять
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, Math.min(0.6F, 0.15F + litres / 100), 1.2F);
    }

    // ---------- налити, зачерпнути ----------

    /** Скільки літрів води стоїть на цьому шматку */
    public static float resting(WoodPileBlockEntity be, WoodPiece w) {
        float l = 0;
        for (Basin.Pool p : be.pools) if (on(be, p, w)) l += p.litres;
        return l;
    }

    private static boolean on(WoodPileBlockEntity be, Basin.Pool p, WoodPiece w) {
        for (int y = Basin.y(p.cell); y >= 0; y--) for (WoodPiece o : be.pieces()) if (o.wood(Basin.x(p.cell) - o.x, y - o.y, Basin.z(p.cell) - o.z)) return o == w;
        return false;
    }

    /** Забирають шматок разом із водою: вона йде з купи в предмет (два різних — у предмет та, якої більше) */
    public static Liquid take(WoodPileBlockEntity be, WoodPiece w) {
        Map<String, Float> l = new HashMap<>();
        be.pools.removeIf(p -> {
            if (!on(be, p, w)) return false;
            l.merge(p.kind, p.litres, Float::sum);
            return true;
        });
        String most = null;
        for (String k : l.keySet()) if (most == null || l.get(k) > l.get(most)) most = k;
        return most == null ? null : new Liquid(most, Math.min(l.get(most), info(w).litres));
    }

    /** Предмет зі шматка купи разом із водою (шматок із купи забирає той, хто кличе, — ПІСЛЯ цього) */
    public static ItemStack lift(WoodPileBlockEntity be, WoodPiece w) {
        Liquid l = take(be, w);
        ItemStack s = Carrying.stackOf(w);
        return l == null ? s : with(s, l);
    }

    /** Скільки блока «займає» шматок із водою — для «чи влізе в інвентар» */
    public static float bulk(WoodPileBlockEntity be, WoodPiece w) { return w.fraction() + (resting(be, w) + (w.garden == null ? 0 : w.garden.litres())) / 1000; }

    /** Поставили посудину з рідиною: вона знову в ній */
    public static void put(WoodPileBlockEntity be, WoodPiece w, Liquid l) {
        World s = new World(be.getLevel(), be.getBlockPos(), be, w);
        float rest = pourAll(s, tops(w, w.x, w.y, w.z), l.kind, l.litres);
        if (rest > 0.1F) splash((ServerLevel) be.getLevel(), Vec3.atCenterOf(be.getBlockPos()), l.kind, rest);
        s.show();
    }

    /** Шматок під прицілом і клітинка перед точкою, куди дивиться */
    private record Spot(World shape, WoodPiece w, int cell) {}

    private static Spot spot(Level level, BlockPos pos, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be) || be.strings() > 0) return null;
        int i = Chopping.pieceAt(be.pieces(), pos, hit.getLocation(), hit.getDirection());
        if (i < 0 || be.pieces().get(i).dug == null) return null;
        WoodPiece w = be.pieces().get(i);
        World s = new World(level, pos, be, w);
        Direction f = hit.getDirection();
        int[] c = new int[3];
        for (int a = 0; a < 3; a++) {
            Direction.Axis x = Direction.Axis.values()[a];
            c[a] = (int) Math.floor((hit.getLocation().get(x) - pos.get(x)) * 16 + (f.getAxis() == x ? f.getAxisDirection().getStep() * 0.5 : 0));
        }
        int cell = Basin.cell(c[0], c[1], c[2]);
        boolean in = c[0] >= 0 && c[1] >= 0 && c[2] >= 0 && c[0] < 16 && c[1] < 16 && c[2] < 16;
        if (in && s.at(cell, cell) == Basin.AIR && Basin.descend(s, cell) >= 0) return new Spot(s, w, cell);
        Basin.Pool best = Basin.best(s, tops(w, w.x, w.y, w.z), null);           // клацнув зовні чи по вінцях — у найбільшу ямку
        return new Spot(s, w, best == null ? -1 : best.cell);
    }

    /** Клацнув по видовбаному шматку посудом: обидві гри вирішують однаково */
    private static boolean hollow(WoodPiece w) {
        for (int z = 0; z < w.sz; z++) for (int x = 0; x < w.sx; x++) if (!w.wood(x, w.sy - 1, z)) return true;
        return false;
    }

    /** Відро → рідина й скільки; null — це не відро з рідиною, яку вміємо лити */
    private static Liquid inBucket(ItemStack s) {
        String k = s.is(Items.WATER_BUCKET) ? WATER : s.is(Items.MILK_BUCKET) ? MILK : s.getItem() instanceof QualityMilkBucketItem ? MILK + ":" + QualityMilkBucketItem.quality(s).name() : null;
        return k == null ? null : new Liquid(k, CowWheel.fill(s) * BUCKET / 100);
    }

    /** Скільки літрів ВОДИ в посуді в руці: відро чи виріб з дерева */
    static float waterIn(ItemStack s) {
        Liquid l = s.getItem() instanceof WoodPieceItem ? liquid(s) : inBucket(s);
        return l != null && water(l.kind) ? l.litres : 0;
    }

    /** Вилити з посуду в руці до want літрів; скільки вилилось (у творчому посуд лишається повним) */
    static float pourOut(Player p, InteractionHand hand, float want) {
        ItemStack s = p.getItemInHand(hand);
        float had = waterIn(s), got = Math.min(had, want);
        if (p.getAbilities().instabuild) return got;
        if (s.getItem() instanceof WoodPieceItem) hold(p, hand, s, new Liquid(WATER, had - got));
        else p.setItemInHand(hand, bucketOf(new Liquid(WATER, had - got)));
        return got;
    }

    private static ItemStack bucketOf(Liquid l) {
        int pct = Math.round(l.litres * 100 / BUCKET);
        if (pct <= 0) return new ItemStack(Items.BUCKET);
        ItemStack s = water(l.kind) ? new ItemStack(Items.WATER_BUCKET) : l.kind.equals(MILK) ? new ItemStack(Items.MILK_BUCKET)
                : QualityMilkBucketItem.create(MilkQuality.byName(l.kind.substring(MILK.length() + 1)));
        CowWheel.setFill(s, pct);
        return s;
    }

    /** ПКМ відром по купі: повним — налити, порожнім — зачерпнути; null — не посудина */
    public static InteractionResult bucket(Level level, BlockPos pos, Player p, InteractionHand hand, BlockHitResult hit) {
        ItemStack s = p.getItemInHand(hand);
        Liquid l = inBucket(s);
        if (l == null && !s.is(Items.BUCKET) || !(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be) || be.strings() > 0) return null;
        int i = Chopping.pieceAt(be.pieces(), pos, hit.getLocation(), hit.getDirection());
        if (i < 0 || be.pieces().get(i).dug == null || !hollow(be.pieces().get(i))) return null;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        Spot at = spot(level, pos, hit);
        if (at == null) return InteractionResult.CONSUME;
        if (l == null) {
            Basin.Pool pool = at.cell < 0 ? null : Basin.poolAt(at.shape, at.cell);
            if (pool == null) return InteractionResult.CONSUME;
            float got = Math.min(BUCKET, pool.litres);
            if (Math.round(got * 100 / BUCKET) < 1) return InteractionResult.CONSUME;
            at.shape.remove(pool);
            Basin.pour(at.shape, pool.cell, pool.kind, pool.litres - got, false);
            at.shape.show();
            p.setItemInHand(hand, ItemUtils.createFilledResult(s, p, bucketOf(new Liquid(pool.kind, got))));
            sound(level, pos, water(pool.kind) ? SoundEvents.BUCKET_FILL : SoundEvents.COW_MILK);
            return InteractionResult.CONSUME;
        }
        float rest;
        if (at.cell < 0 && at.w.garden != null) return InteractionResult.CONSUME;      // там земля
        if (at.cell < 0) {                                // не тримає зовсім: витекло
            rest = 0;
            splash((ServerLevel) level, hit.getLocation(), l.kind, l.litres);
        } else {
            rest = Basin.pour(at.shape, at.cell, l.kind, l.litres, true);
            if (rest > l.litres - Basin.EPS) return InteractionResult.CONSUME;      // повна або там інше
            at.shape.show();
        }
        if (!p.getAbilities().instabuild) p.setItemInHand(hand, bucketOf(new Liquid(l.kind, rest)));
        sound(level, pos, SoundEvents.BUCKET_EMPTY);
        return InteractionResult.CONSUME;
    }

    /** Вода фізичного дерева, що лягло купою: у ту саму ямку; не влізло — поруч, решта — бризками */
    public static void refill(ServerLevel level, Vec3 at, String kind, float litres) {
        BlockPos b = BlockPos.containing(at);
        List<BlockPos> tries = new ArrayList<>(List.of(b));
        for (Direction d : Direction.values()) tries.add(b.relative(d));
        for (BlockPos p : tries) {
            if (!(level.getBlockEntity(p) instanceof WoodPileBlockEntity be)) continue;
            for (WoodPiece w : List.copyOf(be.pieces())) {
                if (w.dug == null || litres < Basin.EPS) continue;
                World s = new World(level, p, be, w);
                int c = Basin.cell((int) Math.floor((at.x - p.getX()) * 16), (int) Math.floor((at.y - p.getY()) * 16), (int) Math.floor((at.z - p.getZ()) * 16));
                litres = p.equals(b) && s.at(c, c) == Basin.AIR && Basin.descend(s, c) >= 0 ? Basin.pour(s, c, kind, litres, false) : pourAll(s, tops(w, w.x, w.y, w.z), kind, litres);
                s.show();
            }
        }
        if (litres > 0.1F) splash(level, at, kind, litres);
    }

    // ---------- дощ (Fij, 2.01: «у всі можливі ємності набирається вода з дощу») ----------

    /** Раз на кілька секунд: скільки випало на кожен стовпчик 1 × 1 піксель, стікає туди, куди стікало б насправді */
    static void rain(ServerLevel level, BlockPos pos, WoodPileBlockEntity be) {
        if (Math.floorMod(level.getGameTime() + pos.asLong(), Ponds.RAIN_EVERY) != 0) return;
        double now = com.gigongibus.hungrycows.weight.WoodClock.rainMm(level), mm = now - be.rainSeen;
        if (be.rainSeen < 0 || mm < 0) { be.rainSeen = now; be.setChanged(); return; }
        if (mm < Ponds.RAIN_STEP) return;
        be.rainSeen = now;
        be.setChanged();
        if (be.pieces().stream().noneMatch(w -> w.dug != null)) return;
        Ponds.Shade sky = new Ponds.Shade(level, pos.getX(), pos.getY() + 1, pos.getZ(), null);
        if (!sky.open) return;
        Map<WoodPiece, IntArrayList> on = new java.util.LinkedHashMap<>();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            down:
            for (int y = 15; y >= 0; y--) for (WoodPiece w : be.pieces()) {
                boolean soil = w.garden != null && w.garden.soil(x - w.x, y - w.y, z - w.z);
                if (!soil && !w.wood(x - w.x, y - w.y, z - w.z)) { if (w.dug != null && y == 0 && w.y == 0 && hollow(w, x, z)) { drop(on, sky, pos, w, x, 0, z); break down; } continue; }
                if (!soil && w.dug != null && y < 15) drop(on, sky, pos, w, x, y + 1, z);
                break down;
            }
        }
        on.forEach((w, starts) -> {
            World s = new World(level, pos, be, w);
            for (var e : Basin.drops(s, starts).int2IntEntrySet()) {
                float l = Ponds.fallen(level, mm, e.getIntValue());
                if (l > 0) Basin.pour(s, e.getIntKey(), WATER, l, false);      // повна — стікає через край
            }
            s.show();
        });
    }

    private static boolean hollow(WoodPiece w, int x, int z) { return x >= w.x && x < w.x + w.sx && z >= w.z && z < w.z + w.sz; }

    private static void drop(Map<WoodPiece, IntArrayList> on, Ponds.Shade sky, BlockPos pos, WoodPiece w, int x, int y, int z) {
        if (!sky.over(pos.getX() + (x + 0.5) / 16, pos.getY() + 1, pos.getZ() + (z + 0.5) / 16)) on.computeIfAbsent(w, u -> new IntArrayList()).add(Basin.cell(x, y, z));
    }

    // ---------- криве, фізичне дерево ----------

    /** Гравець клацнув відром чи повною посудиною по видовбаному фізичному дереву: посудина тіла й клітинка — за його поглядом (`client/VesselClient`) */
    public static void body(net.minecraft.server.level.ServerPlayer p, com.gigongibus.hungrycows.phys.WoodBodyEntity e, int tank, int cell, InteractionHand hand) {
        if (p.isSpectator() || Carrying.busy(p) || e.isRemoved() || e.left() || e.getBoundingBox().inflate(p.getBlockReach() + 1).contains(p.getEyePosition()) == false
                || !p.serverLevel().mayInteract(p, e.blockPosition())) return;
        ItemStack s = p.getItemInHand(hand);
        boolean wood = s.getItem() instanceof WoodPieceItem;
        Liquid l = wood ? liquid(s) : inBucket(s);
        if (l == null && !s.is(Items.BUCKET)) return;
        Ponds.Tank t = Ponds.begin(e, tank);
        int at = t == null ? -1 : Ponds.sink(t, cell);
        if (at < 0) return;
        ServerLevel level = p.serverLevel();
        BlockPos pos = e.blockPosition();
        if (l == null) {
            Basin.Pool pool = Basin.poolAt(t, at);
            if (pool == null) return;
            float got = Math.min(BUCKET, pool.litres);
            if (Math.round(got * 100 / BUCKET) < 1) return;
            t.remove(pool);
            Basin.pour(t, pool.cell, pool.kind, pool.litres - got, false);
            p.setItemInHand(hand, ItemUtils.createFilledResult(s, p, bucketOf(new Liquid(pool.kind, got))));
            sound(level, pos, water(pool.kind) ? SoundEvents.BUCKET_FILL : SoundEvents.COW_MILK);
        } else {
            float some = Math.min(BUCKET, l.litres), rest = Basin.pour(t, at, l.kind, some, true);
            if (rest > some - Basin.EPS) return;                        // повна або там інше
            if (!p.getAbilities().instabuild) {
                if (wood) hold(p, hand, s, new Liquid(l.kind, l.litres - some + rest));
                else p.setItemInHand(hand, bucketOf(new Liquid(l.kind, rest)));
            }
            sound(level, pos, SoundEvents.BUCKET_EMPTY);
        }
        Ponds.done(e);
    }

    /** Чи може цей предмет налити в посудину чи зачерпнути з неї */
    public static boolean pours(ItemStack s, boolean sneaking) {
        return s.is(Items.BUCKET) || inBucket(s) != null || s.getItem() instanceof WoodPieceItem && !sneaking && liquid(s) != null;
    }

    private static void sound(Level level, BlockPos pos, SoundEvent s) { level.playSound(null, pos, s, SoundSource.BLOCKS, 1, 1); }

    // ---------- посудина в руці ----------

    /**
     * ПКМ посудиною: по воді — зачерпнути, як відром (джерело зникає, якщо посудина від 10 л; менша — як пляшка); повною — вилити 10 л: в іншу посудину чи на
     * землю (цілих 10 л — блок води, менше — розхлюпується). null — звичайна дія (покласти шматок): порожня або присів.
     */
    public static InteractionResult use(Level level, Player p, InteractionHand hand, BlockHitResult block) {
        ItemStack s = p.getItemInHand(hand);
        WoodPiece w = WoodPieceItem.piece(s);
        Liquid l = liquid(s);
        if (w.garden != null || l == null && !product(w)) return null;
        Vec3 eye = p.getEyePosition(), to = eye.add(p.getLookAngle().scale(p.getBlockReach()));
        BlockHitResult wet = level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, p));
        if (wet.getType() == HitResult.Type.BLOCK && level.getFluidState(wet.getBlockPos()).is(FluidTags.WATER) && level.getFluidState(wet.getBlockPos()).isSource()
                && (l == null || water(l.kind)) && !(l != null && p.isShiftKeyDown())) {
            float cap = info(w).litres;
            if (l != null && l.litres > cap - Basin.EPS) return InteractionResult.FAIL;
            BlockPos at = wet.getBlockPos();
            if (!level.mayInteract(p, at) || !p.mayUseItemAt(at, wet.getDirection(), s)) return InteractionResult.FAIL;
            if (level.isClientSide) return InteractionResult.SUCCESS;
            BlockState st = level.getBlockState(at);
            if (cap >= BUCKET && !(st.getBlock() instanceof BucketPickup b && !b.pickupBlock(level, at, st).isEmpty())) return InteractionResult.FAIL;
            sound(level, at, cap >= BUCKET ? SoundEvents.BUCKET_FILL : SoundEvents.BOTTLE_FILL);
            hold(p, hand, s, new Liquid(WATER, cap));
            return InteractionResult.CONSUME;
        }
        if (l == null || p.isShiftKeyDown()) return null;
        if (block == null) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        BlockPos at = block.getBlockPos();
        if (!level.mayInteract(p, at)) return InteractionResult.FAIL;
        float some = Math.min(BUCKET, l.litres), rest = 0;
        Spot into = spot(level, at, block);
        if (into != null && into.cell >= 0) {
            rest = Basin.pour(into.shape, into.cell, l.kind, some, true);
            if (rest > some - Basin.EPS) return InteractionResult.FAIL;
            into.shape.show();
            sound(level, at, SoundEvents.BUCKET_EMPTY);
        } else if (into != null && into.w.garden != null) return InteractionResult.FAIL;
        else if (into != null && hollow(into.w)) {       // видовбане, але не тримає — витекло крізь щілини
            splash((ServerLevel) level, block.getLocation(), l.kind, some);
        } else if (water(l.kind) && some > BUCKET - 0.05F) {
            BlockPos dry = level.getBlockState(at).canBeReplaced() ? at : at.relative(block.getDirection());
            if (!p.mayUseItemAt(dry, block.getDirection(), s) || !((BucketItem) Items.WATER_BUCKET).emptyContents(p, level, dry, null)) return InteractionResult.FAIL;
        } else splash((ServerLevel) level, block.getLocation(), l.kind, some);
        if (!p.getAbilities().instabuild) hold(p, hand, s, new Liquid(l.kind, l.litres - some + rest));
        return InteractionResult.CONSUME;
    }

    /** Одна посудина зі стосу тепер з такою рідиною; важча, ніж влазить в інвентар, — одразу в руки, як колода */
    private static void hold(Player p, InteractionHand hand, ItemStack s, Liquid l) {
        ItemStack one = with(s.split(1), l);
        if (s.isEmpty() && (!Carrying.heavy(Carrying.fraction(one)) || p.getAbilities().instabuild)) { p.setItemInHand(hand, one); return; }
        if (s.isEmpty()) p.setItemInHand(hand, ItemStack.EMPTY);
        Carrying.give(p, one);
    }

    // ================= збереження =================

    static ListTag save(List<Basin.Pool> pools) {
        ListTag l = new ListTag();
        for (Basin.Pool p : pools) {
            CompoundTag t = new CompoundTag();
            t.putInt("Cell", p.cell);
            t.putString("Kind", p.kind);
            t.putFloat("L", p.litres);
            t.putInt("Top", p.top);
            t.putFloat("Part", p.part);
            t.putIntArray("Rows", rows(p.surface));
            l.add(t);
        }
        return l;
    }

    static List<Basin.Pool> load(ListTag l) {
        List<Basin.Pool> out = new ArrayList<>();
        for (Tag e : l) {
            CompoundTag t = (CompoundTag) e;
            Basin.Pool p = new Basin.Pool(t.getInt("Cell"), t.getString("Kind"), t.getFloat("L"));
            p.top = t.getInt("Top");
            p.part = t.getFloat("Part");
            int[] r = t.getIntArray("Rows");
            for (int i = 0; i + 1 < r.length; i += 2) for (int k = 0; k < r[i + 1]; k++) p.surface.add(r[i] + k);
            out.add(p);
        }
        return out;
    }

    /** Клітинки рядами вздовж x: перша клітинка, скільки підряд (у межах одного блока) */
    public static int[] rows(IntArrayList cells) {
        int[] c = cells.toIntArray();
        java.util.Arrays.sort(c);
        IntArrayList out = new IntArrayList();
        for (int i = 0; i < c.length; ) {
            int n = 1;
            while (i + n < c.length && c[i + n] == c[i] + n && (Basin.x(c[i + n]) & 15) != 0) n++;
            out.add(c[i]);
            out.add(n);
            i += n;
        }
        return out.toIntArray();
    }
}
