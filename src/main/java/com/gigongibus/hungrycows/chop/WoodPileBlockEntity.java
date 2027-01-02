package com.gigongibus.hungrycows.chop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Купа шматків колоди (Fij): що лежить і де. Новий шматок кладеться в найнижче вільне місце (стоячи, а не влазить — лежачи). */
public class WoodPileBlockEntity extends BlockEntity {
    private final List<WoodPiece> pieces = new ArrayList<>();
    private VoxelShape shape;
    /** Скільки ниток на купі (Fij, 18.11): 2 — перев'язана, ламається однією в'язанкою */
    private int strings;
    /** Рідина в цій купі (`Vessel`); клітинки — від кутка блока */
    public final List<Basin.Pool> pools = new ArrayList<>();
    public double rainSeen = -1;                          // скільки міліметрів дощу вже враховано (`WoodClock.rainMm`)
    public static final int STRINGS_TO_TIE = 2;          // потрібно ниток, щоб перев'язати

    public WoodPileBlockEntity(BlockPos pos, BlockState state) {
        super(Chopping.WOOD_PILE_BE.get(), pos, state);
    }

    public List<WoodPiece> pieces() {
        return pieces;
    }

    public int strings() {
        return strings;
    }

    public boolean tied() {
        return strings >= STRINGS_TO_TIE;
    }

    public void setStrings(int n) {
        strings = Math.max(0, Math.min(STRINGS_TO_TIE, n));
        changed();
    }

    public void setPieces(List<WoodPiece> list) {
        if (level instanceof net.minecraft.server.level.ServerLevel l) for (WoodPiece p : pieces)       // посудину розрубали — земля висипалась
            if (p.garden != null && list.stream().noneMatch(o -> o.garden == p.garden)) Garden.drop(l, worldPosition, p);
        pieces.clear();
        pieces.addAll(list);
        changed();
    }

    /** Шматки, під якими порожньо, осідають (забрали нижній, кривий удар лишив щілину) */
    public void settle() {
        boolean moved = true;
        while (moved) {
            moved = false;
            for (WoodPiece p : pieces) {
                if (p.y <= 0) continue;
                boolean free = true;
                for (WoodPiece o : pieces) {
                    if (o == p) continue;
                    boolean overlapX = p.x < o.x + o.sx && o.x < p.x + p.sx, overlapZ = p.z < o.z + o.sz && o.z < p.z + p.sz;
                    if (overlapX && overlapZ && (p.dug == null && o.dug == null ? o.y + o.sy == p.y : rests(p, o))) { free = false; break; }
                }
                if (free) { p.y--; moved = true; }
            }
        }
    }

    /** Вирізаний зубилом шматок p лежить на o (чи o вирізаний): хоч один піксель дерева стоїть на дереві */
    private static boolean rests(WoodPiece p, WoodPiece o) {
        for (int y = 0; y < p.sy; y++) for (int z = 0; z < p.sz; z++) for (int x = 0; x < p.sx; x++)
            if (p.wood(x, y, z) && !p.wood(x, y - 1, z) && o.wood(p.x + x - o.x, p.y + y - 1 - o.y, p.z + z - o.z)) return true;
        return false;
    }

    /** Шматок i — з купи гравцеві в інвентар (не влазить — під ноги) */
    public void give(net.minecraft.world.entity.player.Player player, int i) {
        net.minecraft.world.item.ItemStack got = Vessel.with(WoodPieceItem.of(pieces().get(i)), Vessel.take(this, pieces().get(i)));
        pieces().remove(i);
        if (!player.getInventory().add(got)) player.drop(got, false);
        level.playSound(null, worldPosition, com.gigongibus.hungrycows.ModSounds.KNOCK.get(), net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 1.1F);
        if (pieces().isEmpty()) level.removeBlock(worldPosition, false);
        else changed();
    }

    /** Скільки підсохли чи намокли, відколи дивились востаннє (Fij, 28.12) */
    public void air() {
        if (level == null || level.isClientSide) return;
        var where = com.gigongibus.hungrycows.weight.Moist.at(level, worldPosition);
        for (WoodPiece p : pieces) p.moist = com.gigongibus.hungrycows.weight.Moist.now(p.moist, where);
        setChanged();
    }

    public void changed() {
        settle();
        shape = null;
        plants = null;
        for (WoodPiece p : pieces) if (p.snow && !open(p)) p.snow = false;
        sync();
        Vessel.settle(level, worldPosition);
        shrunk(level, worldPosition, getBlockState());
    }

    /** Купа чи пень змінили форму (забрали шматок, відрубали верх): те, що стояло зверху, перевіряє опору — інакше висіло б у повітрі */
    public static void shrunk(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel l) || !l.getBlockState(pos).is(state.getBlock())) return;
        l.neighborShapeChanged(net.minecraft.core.Direction.DOWN, state, pos.above(), pos, 3, 512);
        if (com.gigongibus.hungrycows.phys.PhysicsWorld.exists(l)) com.gigongibus.hungrycows.phys.PhysicsWorld.of(l).changedNear(pos);
    }

    /** Верх шматка хоч трохи не закритий іншими */
    public boolean open(WoodPiece p) {
        int under = 0;
        for (WoodPiece o : pieces) if (o.y == p.y + p.sy)
            under += Math.max(0, Math.min(p.x + p.sx, o.x + o.sx) - Math.max(p.x, o.x)) * Math.max(0, Math.min(p.z + p.sz, o.z + o.sz) - Math.max(p.z, o.z));
        return under < p.sx * p.sz;
    }

    /** Хоч один шматок горить (`phys/Burning`) */
    public boolean lit() {
        for (WoodPiece p : pieces) if (p.lit) return true;
        return false;
    }

    /** Нитки перегоріли — купа розв'язалась */
    public void burnStrings() { strings = 0; }

    public boolean snow() {
        for (WoodPiece p : pieces) if (p.snow) return true;
        return false;
    }

    private java.util.List<com.gigongibus.hungrycows.client.SnowShape.Face> snowMesh;                // грані снігу
    private VoxelShape snowShape;

    public java.util.List<com.gigongibus.hungrycows.client.SnowShape.Face> snowMesh() {
        return snowMesh == null ? snowMesh = com.gigongibus.hungrycows.client.SnowShape.pile(pieces) : snowMesh;
    }

    /** Де лежить сніг — для прицілу; порожньо — немає */
    public VoxelShape snowShape() {
        if (snowShape == null) snowShape = snow() ? com.gigongibus.hungrycows.client.SnowShape.outline(snowMesh()) : net.minecraft.world.phys.shapes.Shapes.empty();
        return snowShape;
    }

    /** Зберегти й показати гравцям */
    public void sync() {
        snowMesh = null;
        snowShape = null;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Без місця клацання (тести): ближче до кута, стоячи / лежачи вздовж x */
    public boolean add(WoodPiece fromItem, boolean lying) {
        return add(fromItem, lying, 0, 0, Direction.Axis.X);
    }

    /**
     * Покласти шматок (Fij, 18.11: «дивно складається»): туди, куди клацнув (tx, tz — пікселі в блоці), рівно по сітці (кратно 4,
     * не влазить — по пікселю), найнижче, де є опора. Лежачи — ЗАВЖДИ найтоншим боком угору, найдовшим уздовж погляду (along)
     * (Fij, 23.12: «малі ставляться вертикально» — короткі, відрубані впоперек, лежали «волокнами» й тому стояли, як монета на
     * ребрі). Стоячи — найдовшим боком угору (можна повернути на 90°, щоб влізло). Не влазить так — false (інакше не кладе).
     */
    public boolean add(WoodPiece fromItem, boolean lying, double tx, double tz, Direction.Axis along) {
        return place(orientations(fromItem, lying, along), tx, tz);
    }

    /** Так само, як уже лежить like (Fij, 24.12: присівши, на інший шматок — рівно складається); інший розмір — стоячи чи лежачи, як він */
    public boolean addLike(WoodPiece p, WoodPiece like, double tx, double tz, Direction.Axis along) {
        if (p.upright) return add(p, true, tx, tz, along);
        WoodPiece same = sameWay(p, like);
        if (same != null) return place(List.of(same), tx, tz);
        boolean stands = like.sy >= like.sx && like.sy >= like.sz && (like.grain == Direction.Axis.Y || like.size(like.grain) < like.sy);
        if (like.sx != like.sz) along = like.sx > like.sz ? Direction.Axis.X : Direction.Axis.Z;
        else if (like.grain != Direction.Axis.Y) along = like.grain;
        return add(p, !stands, tx, tz, along);
    }

    private static final int[][] PERMS = { { 0, 1, 2 }, { 2, 1, 0 }, { 1, 0, 2 }, { 0, 2, 1 }, { 1, 2, 0 }, { 2, 0, 1 } };

    /** Шматок p, повернутий так, щоб розміри й волокна збіглися з like; null — розмір інший */
    public static WoodPiece sameWay(WoodPiece p, WoodPiece like) {
        for (int[] perm : PERMS) {
            WoodPiece o = p.reoriented(perm);
            if (o.sx == like.sx && o.sy == like.sy && o.sz == like.sz && o.grain == like.grain) return o;
        }
        return null;
    }

    public static List<WoodPiece> orientations(WoodPiece p, boolean lying, Direction.Axis along) {
        return orientations(p, lying, Direction.Axis.Y, along);
    }

    /** Повороти: лежачи — найтонший бік угору (up), найдовший уздовж along; стоячи — найдовший угору */
    public static List<WoodPiece> orientations(WoodPiece p, boolean lying, Direction.Axis up, Direction.Axis along) {
        if (p.upright) return Vessel.ways(p, along);
        List<WoodPiece> orients = new ArrayList<>();
        int best = Integer.MIN_VALUE;
        for (int[] perm : PERMS) {
            WoodPiece o = p.reoriented(perm);
            // головне — висота; потім (лежачи) довжина вздовж погляду; однаково — вирішують волокна
            int rank = lying ? -o.size(up) * 1000 + o.size(along) * 10 + (o.grain == along ? 1 : 0)
                    : o.size(up) * 1000 + (o.grain == up ? 1 : 0);
            if (rank > best) { best = rank; orients.clear(); }
            if (rank == best) orients.add(o);
        }
        return orients;
    }

    /** Покласти так, щоб волокна йшли вздовж осі світу (обрубок поваленого дерева продовжує стовбур) */
    public boolean addGrain(WoodPiece fromItem, Direction.Axis grain, double tx, double tz) {
        WoodPiece up = fromItem.grain == Direction.Axis.Y ? fromItem
                : fromItem.reoriented(fromItem.grain == Direction.Axis.X ? new int[]{ 1, 0, 2 } : new int[]{ 0, 2, 1 });
        List<WoodPiece> orients = new ArrayList<>();
        for (int[] perm : grain == Direction.Axis.Y ? new int[][]{ { 0, 1, 2 }, { 2, 1, 0 } }
                : grain == Direction.Axis.Z ? new int[][]{ { 0, 2, 1 }, { 2, 0, 1 } } : new int[][]{ { 1, 0, 2 }, { 1, 2, 0 } })
            orients.add(up.reoriented(perm));
        return place(orients, tx, tz);
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int HOLD_TICKS = 4;              // спершу стільки тіків лежить, як лежав (поки зникає саме тіло — `LEAVE_TICKS`)
    public static final int GLIDE_TICKS = 9;             // стільки тіків шматок плавно довертається на своє місце (Fij: «різко розвертається»)

    /**
     * Покласти шматок, що лежав фізичним тілом: найменшим поворотом від того, як лежить (q — поворот тіла, c — середина у світі).
     * flat — найтоншим боком угору, найдовшим уздовж along; інакше — волокна вздовж along (обрубок поваленого дерева).
     * У гравця він не стрибає, а плавно довертається (`fromMove`/`fromTurn`).
     */
    public boolean addBody(WoodPiece w, org.joml.Quaterniondc q, org.joml.Vector3dc c, boolean flat, Direction.Axis along) {
        List<WoodPiece> orients = new ArrayList<>();
        int best = Integer.MIN_VALUE;
        for (org.joml.Quaterniond t : WoodPiece.turnsNear(q)) {
            WoodPiece o = w.rotated(new org.joml.Matrix3d().rotation(t));
            if (!flat && o.grain != along) continue;
            int rank = flat ? -o.sy * 1000 + o.size(along) * 10 : 0;
            if (rank > best) { best = rank; orients.clear(); }
            if (rank < best) continue;
            o.fromTurn = new org.joml.Quaternionf(new org.joml.Quaterniond(q).mul(t.conjugate(new org.joml.Quaterniond())));
            orients.add(o);
        }
        return arrive(orients, c);
    }

    /** Шматок, що лежав тілом, — рівно так, як лежить: найближчий поворот по сітці, і жодного іншого (Fij, 24.12: сам не розвертається) */
    public boolean addAsLies(WoodPiece w, org.joml.Quaterniondc q, org.joml.Vector3dc c) {
        org.joml.Quaterniond t = WoodPiece.turnsNear(q).get(0);
        WoodPiece o = w.rotated(new org.joml.Matrix3d().rotation(t));
        o.fromTurn = new org.joml.Quaternionf(new org.joml.Quaterniond(q).mul(t.conjugate(new org.joml.Quaterniond())));
        return arrive(List.of(o), c);
    }

    private boolean arrive(List<WoodPiece> orients, org.joml.Vector3dc c) {
        if (!place(orients, true, (c.x() - worldPosition.getX()) * 16, (c.z() - worldPosition.getZ()) * 16)) return false;
        WoodPiece p = pieces.get(pieces.size() - 1);
        p.fromMove = new org.joml.Vector3f((float) (c.x() - worldPosition.getX() - (p.x + p.sx / 2.0) / 16),
                (float) (c.y() - worldPosition.getY() - (p.y + p.sy / 2.0) / 16), (float) (c.z() - worldPosition.getZ() - (p.z + p.sz / 2.0) / 16));
        p.fromTick = level == null ? 0 : level.getGameTime();
        return true;
    }

    /** Шматок поваленого дерева — рівно туди, де він у стовбурі (`Lattice`); false — там уже зайнято */
    public boolean addExactly(WoodPiece w) {
        if (strings > 0 || w.x < 0 || w.y < 0 || w.z < 0 || w.x + w.sx > WoodPiece.FULL || w.y + w.sy > WoodPiece.FULL || w.z + w.sz > WoodPiece.FULL
                || !free(occupancy(), w.x, w.y, w.z, w.sx, w.sy, w.sz)) return false;
        pieces.add(w);
        changed();
        return true;
    }

    public static final double AIM_TOUCH = 1;            // «туди, куди дивиться»: точка прицілу не далі стількох пікселів від шматка

    /**
     * Туди, куди дивиться гравець (Fij, 24.12: «ставились туди, куди дивиться»): впритул до точки прицілу hx, hy, hz (пікселі в цьому
     * блоці, може бути й на його краю) з боку грані face. Навівся на верх шматка — на нього, на бік — поруч. Спершу по сітці, не виходить — по
     * пікселю. Раніше завжди бралось найнижче місце блока — шматок падав на землю поруч. false — там не влазить.
     */
    public boolean addAimed(WoodPiece fromItem, boolean lying, Direction.Axis along, double hx, double hy, double hz, Direction face) {
        if (strings > 0) return false;
        boolean[] occ = occupancy(), floor = floor();
        int n = WoodPiece.FULL;
        WoodPiece best = null;
        double bestScore = Double.MAX_VALUE;
        for (int pass = 0; pass < 2 && best == null; pass++)
            for (WoodPiece p : orientations(fromItem, lying, along)) {
                int stepX = pass == 1 ? 1 : n % p.sx == 0 ? p.sx : 4, stepZ = pass == 1 ? 1 : n % p.sz == 0 ? p.sz : 4;
                double cx = hx + face.getStepX() * p.sx / 2.0, cz = hz + face.getStepZ() * p.sz / 2.0;
                for (int y = 0; y + p.sy <= n; y++) {
                    if (face == Direction.UP && Math.abs(y - hy) > AIM_TOUCH) continue;
                    for (int z = 0; z + p.sz <= n; z += stepZ)
                        for (int x = 0; x + p.sx <= n; x += stepX) {
                            if (hx < x - AIM_TOUCH || hx > x + p.sx + AIM_TOUCH || hz < z - AIM_TOUCH || hz > z + p.sz + AIM_TOUCH) continue;
                            if (!free(occ, x, y, z, p.sx, p.sy, p.sz) 
                                    || !(y > 0 ? supported(occ, x, y, z, p.sx, p.sz) : floor == null || supported(floor, x, 1, z, p.sx, p.sz))) continue;
                            double dx = x + p.sx / 2.0 - cx, dz = z + p.sz / 2.0 - cz, dy = face == Direction.UP ? y - hy : y + p.sy / 2.0 - hy;
                            double score = dx * dx + dy * dy + dz * dz;
                            if (score < bestScore) {
                                bestScore = score;
                                best = p.copy();
                                best.x = x; best.y = y; best.z = z;
                            }
                        }
                }
            }
        if (best == null) return false;
        best.notch = 0; best.notchAxis = best.notchAt = -1;
        pieces.add(best);
        changed();
        return true;
    }

    private boolean place(List<WoodPiece> orients, double tx, double tz) {
        return place(orients, false, tx, tz);
    }

    /** exact — лягає сам: точно на той піксель, де лежав, а не по сітці й не до краю блока (Fij, 24.12) */
    private boolean place(List<WoodPiece> orients, boolean exact, double tx, double tz) {
        if (strings > 0) return false;                    // перев'язану (чи з ниткою) не докладеш
        boolean[] occ = occupancy(), floor = floor();
        WoodPiece best = null;
        double bestScore = Double.MAX_VALUE;
        for (int pass = 0; pass < 2; pass++) {
            for (WoodPiece p : orients) {
                int n = WoodPiece.FULL;
                // сітка — розмір самого шматка (половинки — 0 або 8, четвертинки — 0/4/8/12), не ділить 16 — по 4; удруге — по пікселю
                int stepX = exact || pass == 1 ? 1 : n % p.sx == 0 ? p.sx : 4, stepZ = exact || pass == 1 ? 1 : n % p.sz == 0 ? p.sz : 4;
                for (int y = 0; y + p.sy <= n; y++)
                    for (int z = 0; z + p.sz <= n; z += stepZ)
                        for (int x = 0; x + p.sx <= n; x += stepX) {
                            if (!free(occ, x, y, z, p.sx, p.sy, p.sz)) continue;
                            if (!(y > 0 ? supported(occ, x, y, z, p.sx, p.sz) : floor == null || supported(floor, x, 1, z, p.sx, p.sz))) continue;
                            double dx = x + p.sx / 2.0 - tx, dz = z + p.sz / 2.0 - tz;
                            double score = y * 1000 + dx * dx + dz * dz;      // спершу нижче, потім ближче до клацання
                            if (score < bestScore) {
                                bestScore = score;
                                best = p.copy();
                                best.x = x; best.y = y; best.z = z;
                            }
                        }
            }
            if (best != null) break;
        }
        if (best == null) return false;
        best.notch = 0; best.notchAxis = best.notchAt = -1;
        pieces.add(best);
        changed();
        return true;
    }

    /** Під цією купою інша, не на весь блок: де її верх (16 × 16); null — під нею звичайна підлога */
    private boolean[] floor() {
        if (level == null || level.getBlockState(worldPosition.below()).isFaceSturdy(level, worldPosition.below(), net.minecraft.core.Direction.UP)
                || !(level.getBlockEntity(worldPosition.below()) instanceof WoodPileBlockEntity below)) return null;
        int n = WoodPiece.FULL;
        boolean[] f = new boolean[n * n];
        for (WoodPiece p : below.pieces) if (p.y + p.sy == n)
            for (int z = p.z; z < p.z + p.sz; z++) for (int x = p.x; x < p.x + p.sx; x++) f[z * n + x] = true;
        return f;
    }

    /** Чи тримається купа на тому, що під нею (інша купа — кожен нижній шматок хоч половиною на її верху) */
    public boolean stands() {
        boolean[] f = floor();
        if (f == null) return level == null || level.getBlockState(worldPosition.below()).isFaceSturdy(level, worldPosition.below(), net.minecraft.core.Direction.UP);
        for (WoodPiece p : pieces) if (p.y == 0 && !supported(f, p.x, 1, p.z, p.sx, p.sz)) return false;
        return true;
    }

    private boolean[] occupancy() {
        int n = WoodPiece.FULL;
        boolean[] occ = new boolean[n * n * n];
        for (WoodPiece p : pieces)
            for (int y = p.y; y < p.y + p.sy; y++)
                for (int z = p.z; z < p.z + p.sz; z++)
                    for (int x = p.x; x < p.x + p.sx; x++)
                        if (x >= 0 && y >= 0 && z >= 0 && x < n && y < n && z < n && (p.dug == null || p.wood(x - p.x, y - p.y, z - p.z) || p.garden != null && p.garden.soil(x - p.x, y - p.y, z - p.z))) occ[(y * n + z) * n + x] = true;
        return occ;
    }

    private static boolean free(boolean[] occ, int x0, int y0, int z0, int sx, int sy, int sz) {
        int n = WoodPiece.FULL;
        for (int y = y0; y < y0 + sy; y++)
            for (int z = z0; z < z0 + sz; z++)
                for (int x = x0; x < x0 + sx; x++) if (occ[(y * n + z) * n + x]) return false;
        return true;
    }

    /** Хоч половина низу на чомусь лежить */
    private static boolean supported(boolean[] occ, int x0, int y, int z0, int sx, int sz) {
        int n = WoodPiece.FULL, under = 0;
        for (int z = z0; z < z0 + sz; z++) for (int x = x0; x < x0 + sx; x++) if (occ[((y - 1) * n + z) * n + x]) under++;
        return under * 2 >= sx * sz;
    }

    /** Fij (18.11): «відвертаєшся — дрова пропадають» — межі для малювання завжди весь блок (з запасом), а не форма з шматків */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return new net.minecraft.world.phys.AABB(worldPosition).inflate(pools.isEmpty() && plants().isEmpty() ? 0.25 : 3).expandTowards(0, lit() ? 1.2 : 0, 0);
    }

    /** Форма для ЛКМ/ПКМ і ходіння: усі шматки разом */
    public VoxelShape shape() {
        if (shape != null) return shape;
        List<float[]> all = new ArrayList<>();
        for (WoodPiece p : pieces) {
            all.addAll(p.solids());
            if (p.garden != null) all.addAll(p.soils());
        }
        return shape = all.isEmpty() ? Block.box(6, 0, 6, 10, 1, 10) : WoodPiece.shape(all);
    }

    private VoxelShape plants;

    /** Рослини в землі: у них можна прицілитись, але вони не тверді */
    public VoxelShape plants() {
        if (plants != null) return plants;
        List<float[]> all = new ArrayList<>();
        for (WoodPiece p : pieces) if (p.garden != null) all.addAll(Garden.outline(p));
        return plants = all.isEmpty() ? net.minecraft.world.phys.shapes.Shapes.empty() : WoodPiece.shape(all);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ListTag l = new ListTag();
        for (WoodPiece p : pieces) l.add(p.save());
        tag.put("Pieces", l);
        if (strings > 0) tag.putInt("Strings", strings);
        tag.putDouble("RainSeen", rainSeen);
        if (!pools.isEmpty()) tag.put("Pools", Vessel.save(pools));
        if (snow()) tag.putIntArray("Snowy", java.util.stream.IntStream.range(0, pieces.size()).filter(i -> pieces.get(i).snow).toArray());
    }

    /** Шматки списком для в'язанки */
    public ListTag piecesTag() {
        ListTag l = new ListTag();
        for (WoodPiece p : pieces) l.add(p.save());
        return l;
    }

    public static List<WoodPiece> piecesFrom(ListTag l) {
        List<WoodPiece> out = new ArrayList<>();
        for (Tag t : l) out.add(WoodPiece.load((CompoundTag) t));
        return out;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        List<WoodPiece> was = List.copyOf(pieces);
        pieces.clear();
        for (Tag t : tag.getList("Pieces", Tag.TAG_COMPOUND)) {
            WoodPiece p = WoodPiece.load((CompoundTag) t);
            p.loadArrival((CompoundTag) t);
            // купа змінилась, поки шматок довертається, — продовжує, а не спочатку
            if (p.fromMove != null) for (WoodPiece o : was)
                if (o.fromMove != null && o.fromTick == p.fromTick && o.fromMove.equals(p.fromMove)) p.fromNanos = o.fromNanos;
            pieces.add(p);
        }
        strings = tag.getInt("Strings");
        rainSeen = tag.contains("RainSeen") ? tag.getDouble("RainSeen") : -1;
        pools.clear();
        pools.addAll(Vessel.load(tag.getList("Pools", Tag.TAG_COMPOUND)));
        for (int i : tag.getIntArray("Snowy")) if (i >= 0 && i < pieces.size()) pieces.get(i).snow = true;
        snowMesh = null;
        snowShape = null;
        shape = null;
        plants = null;
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = saveWithoutMetadata();
        ListTag l = tag.getList("Pieces", Tag.TAG_COMPOUND);
        for (int i = 0; i < pieces.size(); i++)
            if (level != null && level.getGameTime() - pieces.get(i).fromTick <= HOLD_TICKS + GLIDE_TICKS) pieces.get(i).saveArrival(l.getCompound(i));
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
