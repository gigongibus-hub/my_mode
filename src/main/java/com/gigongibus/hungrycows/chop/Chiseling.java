package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModSounds;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.Moist;
import com.gigongibus.hungrycows.weight.WetLogs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.RegistryObject;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * ЗУБИЛО (Fij, 1.01): один клац — один маленький шматочок там, куди дивишся, на піксель углиб; без сили й шкали. Розмір — від зубила (мале 1 × 1, середнє
 * 2 × 1, велике 3 × 1, широке 2 × 3), ↑/↓ — повернути. Колоди й шматки, що лежать (блоком, купою, фізичним тілом): кожен піксель — з одного удару, на
 * будь-яку глибину; вирізане живе на самому шматку (`WoodPiece.dug`). Дерево, що стоїть: 1 / 2 / 3 / 5 ударів і не глибше 4 пікс.
 * (`FellingCutBlockEntity.chisel`). Мале зубило вміє й НАВСКІС (Fij): присів + ПКМ — перемкнути, стрілки — котрий бік пікселя зрізати (`Cut.side`);
 * від пікселя лишається трикутник, ще удар по ньому — знімає решту.
 */
public final class Chiseling {
    private Chiseling() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int WEAR = 1;                     // знос зубила за удар
    public static final int SHAVINGS = 5;                 // скільки стружок за удар
    public static final double SHAVING_OUT = 0.05;        // летять від дерева так швидко (бл./тік)

    // дерево, що стоїть (і його пень): Fij — «піксель з кожним разом рубається все довше і не глибше, ніж 4»
    public static final int DEEPEST = 4;                  // глибше від кори чи зрізу зубило не дістає (пікс.)
    public static final int[] HITS = { 1, 2, 3, 5 };      // скільки ударів на перший, другий, третій, четвертий піксель углиб
    public static final int FALL = 176;                   // у якомусь місці вже немає стільки з 256 пікселів перерізу (обстругано майже все, що можна, з усіх боків) — падає

    /** Стружка з-під зубила (`client/SawdustParticle.Shaving`) */
    public static final RegistryObject<ParticleType<BlockParticleOption>> SHAVING =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("shaving", () -> new ParticleType<>(false, BlockParticleOption.DESERIALIZER) {
                @Override
                public com.mojang.serialization.Codec<BlockParticleOption> codec() {
                    return BlockParticleOption.codec(this);
                }
            });

    public static void init() {
    }

    /** Зубило в головній руці; null — немає (чи руки зайняті колодою) */
    public static ChiselItem chisel(Player p) {
        return p.getMainHandItem().getItem() instanceof ChiselItem c && !Carrying.busy(p) ? c : null;
    }

    /** Що тут можна різати: колода чи купа, але не дерево, що стоїть, і не пень; null — нічого */
    public static List<WoodPiece> targets(BlockGetter level, BlockPos pos) {
        return Felling.isTrunk(level, pos) || Felling.isStump(level, pos) ? null : Chopping.targetPieces(level, pos);
    }

    /** Колода дерева, що стоїть, чи пень, — те, що там справді лишилось (не міняти!); null — тут не дерево */
    public static WoodPiece living(BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be) return be.seen();
        return Felling.isTrunk(level, pos) ? Chopping.pieceOfLog(level.getBlockState(pos)) : null;
    }

    /** З пікселів шматка w — ті, до яких зубило на дереві дістає: {x, y, z у колоді, що стоїть, скільки ударів} */
    public static List<int[]> reachable(BlockGetter level, BlockPos pos, WoodPiece w, List<int[]> cells) {
        FellingCutBlockEntity be = level.getBlockEntity(pos) instanceof FellingCutBlockEntity f ? f : null;
        var turn = FellingCutBlockEntity.turn(be != null ? be.axis() : w.grain);
        BlockPos[] quad = com.gigongibus.hungrycows.fell.TreeShape.quad(level, pos);
        boolean[] inside = new boolean[4];                // боки, якими колода велетня прилягає до інших трьох: −x, +x, −z, +z
        if (quad != null) for (int i = 0; i < 4; i++) if (pos.equals(quad[i])) {
            inside[i % 2 == 0 ? 1 : 0] = quad[i ^ 1] != null;
            inside[i / 2 == 0 ? 3 : 2] = quad[i ^ 2] != null;
        }
        List<int[]> l = new ArrayList<>();
        for (int[] c : cells) {
            Vector3d v = turn.transformTranspose(new Vector3d(w.x + c[0] - 7.5, w.y + c[1] - 7.5, w.z + c[2] - 7.5));
            int x = (int) Math.floor(v.x + 8), y = (int) Math.floor(v.y + 8), z = (int) Math.floor(v.z + 8);
            int deep = Math.min(Math.min(inside[0] ? 99 : x, inside[1] ? 99 : 15 - x), Math.min(inside[2] ? 99 : z, inside[3] ? 99 : 15 - z));
            if (be != null && be.felled()) deep = Math.min(deep, be.hiStays() ? y - be.from() : be.to() - 1 - y);
            if (deep < DEEPEST) l.add(new int[]{ x, y, z, HITS[Math.max(0, deep)], c[0], c[1], c[2] });
        }
        return l;
    }

    /** Удар по дереву, що стоїть (сервер) */
    private static boolean strikeLiving(ServerLevel level, Player player, BlockPos pos, WoodPiece w, Cut c) {
        List<int[]> cells = reachable(level, pos, w, cells(w, c));
        if (cells.isEmpty()) return false;
        FellingCutBlockEntity be = Felling.carvable(level, pos, player);
        if (be == null) return false;
        Vec3 at = middle(w, c);
        effects(level, player, w.wood, new Vec3(pos.getX() + at.x, pos.getY() + at.y, pos.getZ() + at.z), new Vec3(c.face.getStepX(), c.face.getStepY(), c.face.getStepZ()));
        int[] first = cells.get(0);
        int mask = slant(w, c, new int[]{ first[4], first[5], first[6] });
        if (mask != 0) {                                 // у колоді, що стоїть
            var t = FellingCutBlockEntity.turn(be.axis());
            int[] r = new int[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) r[i * 3 + j] = (int) Math.round(t.get(i, j));      // обернений поворот
            mask = Dig.turn(mask, r);
        }
        if (!be.chisel(cells, mask)) return true;
        for (int[] p : cells) if (p[1] == 0 || p[1] == 15) Felling.openSeam(level, pos, be, p[1] == 15);
        Felling.chiselled(level, pos, be);
        return true;
    }

    /** Куди ляже лезо: шматок index, бік face, шар layer углиб осі боку, кут (u, v) і розміри уздовж двох інших осей; side — навскіс, з цього боку (null — рівно) */
    public record Cut(int index, Direction face, int layer, int u, int v, int nu, int nv, Direction side) {
        public static int axisU(Direction f) { return f.getAxis() == Direction.Axis.X ? 1 : 0; }

        public static int axisV(Direction f) { return f.getAxis() == Direction.Axis.Z ? 1 : 2; }
    }

    /**
     * hit — піксель під прицілом (`WoodPiece.hit`), (px, py, pz) — точка прицілу від нижнього кута шматка. Довга сторона леза — уздовж волокон, turned —
     * упоперек; на торці — уздовж першої осі.
     */
    public static Cut cut(WoodPiece w, int index, int[] hit, double px, double py, double pz, ChiselItem c, boolean turned, Direction side) {
        Direction f = Direction.from3DDataValue(hit[3]);
        int n = f.getAxis().ordinal(), u = Cut.axisU(f), v = Cut.axisV(f);
        boolean longU = (w.grain.ordinal() != v) != turned;
        int[] s = { w.sx, w.sy, w.sz };
        double[] at = { px, py, pz };
        int nu = Math.min(s[u], longU ? c.width : c.thick), nv = Math.min(s[v], longU ? c.thick : c.width);
        return new Cut(index, f, hit[n], start(at[u], nu, s[u], hit[u]), start(at[v], nv, s[v], hit[v]), nu, nv, side);
    }

    public static Cut cut(WoodPiece w, int index, int[] hit, double px, double py, double pz, ChiselItem c, boolean turned) { return cut(w, index, hit, px, py, pz, c, turned, null); }

    /** Чи це зубило вміє навскіс: лише мале */
    public static boolean slants(ChiselItem c) { return c.width == 1 && c.thick == 1; }

    /** Котрі боки пікселя зріже удар навскіс (`Dig.slant`); 0 — зніме цілий (рівно або від нього й так лишився трикутник) */
    public static int slant(WoodPiece w, Cut c, int[] cell) {
        return c.side == null || w.slant(cell[0], cell[1], cell[2]) != 0 ? 0 : 1 << c.face.get3DDataValue() | 1 << c.side.get3DDataValue();
    }

    /** Лезо посередині прицілу, але не далі краю; піксель під прицілом завжди під ним */
    private static int start(double at, int n, int size, int hit) {
        int a = Math.max(hit - n + 1, Math.min(hit, (int) Math.round(at - n / 2.0)));
        return Math.max(0, Math.min(size - n, a));
    }

    /** Пікселі, які зніме удар: ті, до яких лезо дістає (над ними порожньо) */
    public static List<int[]> cells(WoodPiece w, Cut c) {
        List<int[]> l = new ArrayList<>();
        int n = c.face.getAxis().ordinal(), u = Cut.axisU(c.face), v = Cut.axisV(c.face);
        for (int j = 0; j < c.nv; j++) for (int i = 0; i < c.nu; i++) {
            int[] p = new int[3];
            p[n] = c.layer;
            p[u] = c.u + i;
            p[v] = c.v + j;
            if (w.wood(p[0], p[1], p[2]) && w.open(p[0], p[1], p[2], c.face)
                    && !(w.garden != null && w.garden.soil(p[0] + c.face.getStepX(), p[1] + c.face.getStepY(), p[2] + c.face.getStepZ()))) l.add(p);
        }
        return l;
    }

    private static boolean sane(Cut c, ChiselItem item) {
        return c.nu > 0 && c.nv > 0 && c.nu * c.nv <= item.width * item.thick && Math.max(c.nu, c.nv) <= Math.max(item.width, item.thick)
                && (c.side == null || slants(item) && c.side.getAxis() != c.face.getAxis());
    }

    /** Частина дерева m, з якої вибрано cells; боки до решти дерева — свіже дерево, а не кора */
    private static WoodPiece hollowed(List<Hollow.Member> all, Hollow.Member m, List<int[]> cells) {
        WoodPiece w = m.w().copy();
        w.sanded |= (byte) Hollow.inside(all, m);
        if (!cells.isEmpty()) {
            w.dug = Dig.with(w.dug, w.sx, w.sy, w.sz, cells, 0);
            w.snow = false;
        }
        return w;
    }

    /** Замість шматка index у блоці pos — ці (колода стає купою, порожня купа зникає) */
    private static void put(ServerLevel level, BlockPos pos, int index, List<WoodPiece> now) {
        boolean log = !(level.getBlockEntity(pos) instanceof WoodPileBlockEntity);
        List<WoodPiece> work = new ArrayList<>(Hollow.pieces(level, pos));
        WoodPiece was = work.remove(index);
        for (WoodPiece w : now) w.moist = log ? WetLogs.get(level, pos) : Moist.now(was.moist, Moist.at(level, pos));
        work.addAll(index, now);
        if (log) {
            WetLogs.take(level, pos);
            // купа спершу порожня: сусідів сповістити, коли шматки вже в ній (як у `Chopping.chop`)
            level.setBlock(pos, work.isEmpty() ? Blocks.AIR.defaultBlockState() : Chopping.WOOD_PILE.get().defaultBlockState(), work.isEmpty() ? 3 : 2 | 16);
        }
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            if (work.isEmpty()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            else pile.setPieces(work);
            if (log) {
                level.getBlockState(pos).updateNeighbourShapes(level, pos, 3);
                level.blockUpdated(pos, Chopping.WOOD_PILE.get());
            }
        }
    }

    /** Удар по колоді чи купі (сервер). true — щось зрізав */
    public static boolean strike(ServerLevel level, Player player, BlockPos pos, Cut c) {
        ChiselItem item = chisel(player);
        if (item == null || !sane(c, item) || player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > Chopping.REACH * Chopping.REACH) return false;
        WoodPiece tree = living(level, pos);
        if (tree != null) return strikeLiving(level, player, pos, tree, c);
        List<WoodPiece> pieces = targets(level, pos);
        if (pieces == null || c.index < 0 || c.index >= pieces.size()) return false;
        WoodPiece w = pieces.get(c.index).copy();
        int wall = Hollow.wall(player.getMainHandItem(), w);
        List<Hollow.Member> all = Hollow.of(level, pos, c.index, pieces.get(c.index));
        Direction open = Hollow.open(all, c);
        List<int[]> cells = wall > 0 ? Hollow.cells(all, all.get(0), wall, open) : cells(w, c);
        if (wall > 0) {                                  // середину вибирає з усього дерева
            List<WoodPiece> now = new ArrayList<>();
            boolean any = false;
            for (Hollow.Member m : all) {
                List<int[]> l = Hollow.cells(all, m, wall, open);
                any |= !l.isEmpty();
                now.add(hollowed(all, m, l));
            }
            if (!any) return false;
            for (int i = 0; i < all.size(); i++) put(level, all.get(i).pos(), all.get(i).id(), List.of(now.get(i)));
        } else {
            if (cells.isEmpty()) return false;
            if (all.size() > 1 && Hollow.exposes(all, cells)) {      // за цим краєм — те саме дерево: боки між ними — не кора
                w.sanded |= (byte) Hollow.inside(all, all.get(0));
                for (Hollow.Member m : all.subList(1, all.size())) if (Hollow.inside(List.of(all.get(0), m), m) != 0) put(level, m.pos(), m.id(), List.of(hollowed(all, m, List.of())));
            }
            put(level, pos, c.index, w.carved(cells, slant(w, c, cells.get(0)), all.size() > 1));
        }
        Vec3 at = middle(w, c);
        effects(level, player, w.wood, new Vec3(pos.getX() + at.x, pos.getY() + at.y, pos.getZ() + at.z), new Vec3(c.face.getStepX(), c.face.getStepY(), c.face.getStepZ()));
        return true;
    }

    /** Удар по фізичному тілу */
    public static boolean strike(ServerLevel level, Player player, WoodBodyEntity e, Cut c) {
        ChiselItem item = chisel(player);
        if (item == null || !sane(c, item) || e.isRemoved() || e.left() || c.index < 0 || c.index >= e.body.parts.size()) return false;
        e.air();
        WoodPiece w = BodyChop.pieceOf(e.body.parts.get(c.index));
        if (w == null) return false;
        Vector3d cell = BodyChop.cellOf(e.body.parts.get(c.index));
        Vec3 in = middle(w, c);
        Vector3d at = e.body.toWorld(cell.x + in.x, cell.y + in.y, cell.z + in.z, new Vector3d());
        if (player.getEyePosition().distanceToSqr(at.x, at.y, at.z) > Chopping.REACH * Chopping.REACH) return false;
        int wall = Hollow.wall(player.getMainHandItem(), w);
        List<Hollow.Member> all = Hollow.of(e.body, c.index);
        java.util.Map<Integer, WoodPiece> now = new java.util.HashMap<>();
        Direction open = Hollow.open(all, c);
        List<int[]> cells = List.of();
        if (wall > 0) {                                  // середину вибирає з усього дерева
            boolean any = false;
            for (Hollow.Member m : all) {
                List<int[]> l = Hollow.cells(all, m, wall, open);
                any |= !l.isEmpty();
                now.put(m.id(), hollowed(all, m, l));
            }
            if (!any) return false;
        } else {
            cells = cells(w, c);
            if (cells.isEmpty()) return false;
            if (all.size() > 1 && Hollow.exposes(all, cells)) {      // за цим краєм — те саме дерево: боки між ними — не кора
                w = w.copy();
                w.sanded |= (byte) Hollow.inside(all, all.get(0));
                for (Hollow.Member m : all.subList(1, all.size())) if (Hollow.inside(List.of(all.get(0), m), m) != 0) now.put(m.id(), hollowed(all, m, List.of()));
            }
        }
        Vector3d out = e.body.rot.transform(new Vector3d(c.face.getStepX(), c.face.getStepY(), c.face.getStepZ()));
        if (!now.isEmpty()) BodyChop.carved(e, now);
        if (wall <= 0) BodyChop.carved(level, e, c.index, w.carved(cells, slant(w, c, cells.get(0)), all.size() > 1), c.face.getAxis());
        effects(level, player, w.wood, new Vec3(at.x, at.y, at.z), new Vec3(out.x, out.y, out.z));
        return true;
    }

    /** Середина удару на поверхні, у блоках від кутка клітинки */
    private static Vec3 middle(WoodPiece w, Cut c) {
        double[] p = { w.x, w.y, w.z };
        int n = c.face.getAxis().ordinal();
        p[n] += c.layer + (c.face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
        p[Cut.axisU(c.face)] += c.u + c.nu / 2.0;
        p[Cut.axisV(c.face)] += c.v + c.nv / 2.0;
        return new Vec3(p[0] / 16, p[1] / 16, p[2] / 16);
    }

    /** Стук (той самий, що в сокири), стружка, помах і знос */
    private static void effects(ServerLevel level, Player player, String wood, Vec3 at, Vec3 out) {
        level.playSound(null, at.x, at.y, at.z, ModSounds.CHOP.get(), SoundSource.BLOCKS, 0.7F, 1.3F + level.random.nextFloat() * 0.15F);
        var kind = new BlockParticleOption(SHAVING.get(), WoodPiece.block(wood, true).defaultBlockState());
        for (int i = 0; i < SHAVINGS; i++)
            level.sendParticles(kind, at.x + out.x * 0.02, at.y + out.y * 0.02, at.z + out.z * 0.02, 0, out.x * SHAVING_OUT + level.random.nextGaussian() * 0.02,
                    out.y * SHAVING_OUT + 0.03 + level.random.nextGaussian() * 0.02, out.z * SHAVING_OUT + level.random.nextGaussian() * 0.02, 1);
        ItemStack s = player.getMainHandItem();
        if (!player.getAbilities().instabuild) s.hurtAndBreak(WEAR, player, pl -> pl.broadcastBreakEvent(InteractionHand.MAIN_HAND));
    }

    /** Гравець → сервер: удар; entity ≥ 0 — фізичне тіло, інакше блок pos */
    public record Hit(int entity, BlockPos pos, Cut cut) {
        public static void encode(Hit m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity + 1);
            b.writeBlockPos(m.pos);
            b.writeVarInt(m.cut.index);
            b.writeEnum(m.cut.face);
            for (int v : new int[]{ m.cut.layer, m.cut.u, m.cut.v, m.cut.nu, m.cut.nv, m.cut.side == null ? -1 : m.cut.side.get3DDataValue() }) b.writeByte(v);
        }

        public static Hit decode(FriendlyByteBuf b) {
            return new Hit(b.readVarInt() - 1, b.readBlockPos(), new Cut(b.readVarInt(), b.readEnum(Direction.class), b.readByte(), b.readByte(), b.readByte(), b.readByte(), b.readByte(), side(b.readByte())));
        }

        private static Direction side(int v) { return v < 0 || v > 5 ? null : Direction.from3DDataValue(v); }

        public static void handle(Hit m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (p == null || p.isSpectator()) return;
                if (m.entity < 0) strike(p.serverLevel(), p, m.pos, m.cut);
                else if (p.level().getEntity(m.entity) instanceof WoodBodyEntity e) strike(p.serverLevel(), p, e, m.cut);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** Сервер → гравці: частини фізичного тіла тепер такі (саме тіло не міняється) */
    public record BodyPiece(int entity, java.util.Map<Integer, CompoundTag> pieces) {
        public static void encode(BodyPiece m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeMap(m.pieces, FriendlyByteBuf::writeVarInt, FriendlyByteBuf::writeNbt);
        }

        public static BodyPiece decode(FriendlyByteBuf b) { return new BodyPiece(b.readVarInt(), b.readMap(FriendlyByteBuf::readVarInt, FriendlyByteBuf::readNbt)); }

        public static void handle(BodyPiece m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.gigongibus.hungrycows.client.ChiselClient.onPiece(m)));
            ctx.get().setPacketHandled(true);
        }
    }
}
