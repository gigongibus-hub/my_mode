package com.gigongibus.hungrycows.chop;

import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carve.ChiselItem;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.RigidBody;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * ДЕРЕВО — ОДНЕ ЦІЛЕ І ДЛЯ ЗУБИЛА (Fij, 1.01: «розрубав велике дерево в довжину 20 пікселів — середину вирізати не зміг, бо це два різні шматки; повинно
 * бути одне дерево; ще й усередині воно виглядає не як одне»). Товстий стовбур — 4 колоди в ряд і кілька в довжину; тут — котрі з них одне дерево, що з
 * них вибрати, щоб стінки лишились тільки зовні, і котрі боки всередині дерева (там не кора, а свіже дерево — `WoodPiece.inside`).
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.gigongibus.hungrycows.HungryCowsMod.MODID)
public final class Hollow {
    private Hollow() {
    }

    public static final int EVERY = 4;                    // раз на стільки тіків сервер каже гравцю із зубилом, котрі блоки — одне дерево (для рамки)

    /** Частина дерева: id — номер частини тіла чи шматка в купі, pos — блок (у тілі — null); (x, y, z) — її нижній кут від кута тієї, по якій б'ють (пікс.) */
    public record Member(int id, BlockPos pos, WoodPiece w, int x, int y, int z) {
        private int at(int a) { return a == 0 ? x : a == 1 ? y : z; }
        private int size(int a) { return w.size(Direction.Axis.values()[a]); }
        private boolean has(int px, int py, int pz) { return px >= x && py >= y && pz >= z && px < x + w.sx && py < y + w.sy && pz < z + w.sz; }
    }

    /** Фізичне тіло: усе, що тримається за частину index і одного з нею дерева; перша в списку — вона сама */
    public static List<Member> of(RigidBody b, int index) {
        List<Member> l = new ArrayList<>();
        var w = BodyChop.pieceOf(b.parts.get(index));
        var p = b.parts.get(index);
        l.add(new Member(index, null, w, 0, 0, 0));
        boolean[] in = new boolean[b.parts.size()];
        in[index] = true;
        for (int k = 0; k < l.size(); k++) for (int i : BodyChop.attached(b, l.get(k).id, in)) {
            var o = b.parts.get(i);
            WoodPiece n = BodyChop.pieceOf(o);
            if (n == null || n.grain != w.grain || !n.wood.equals(w.wood)) continue;
            int[] at = new int[3];
            boolean even = true;
            for (int a = 0; a < 3; a++) {
                double d = (o.c(a) - o.h(a) - p.c(a) + p.h(a)) * 16;
                at[a] = (int) Math.round(d);
                even &= Math.abs(d - at[a]) < 0.1;
            }
            if (!even) continue;
            in[i] = true;
            l.add(new Member(i, null, n, at[0], at[1], at[2]));
        }
        return l;
    }

    /** Блоки: повалений стовбур, між колодами якого не рубали (сервер); інакше — лише цей шматок */
    public static List<Member> of(ServerLevel level, BlockPos pos, int index, WoodPiece w) {
        List<Member> l = new ArrayList<>();
        l.add(new Member(index, pos.immutable(), w, 0, 0, 0));
        for (int k = 0; k < l.size() && l.size() < Vessel.MAX_BLOCKS; k++) {
            Member m = l.get(k);
            for (Direction d : Direction.values()) {
                BlockPos b = m.pos.relative(d);
                if (l.stream().anyMatch(o -> o.pos.equals(b))) continue;
                Member n = member(level, b, Vessel.joined(level, m.pos, m.w, b, d), pos, w);
                if (n != null) l.add(n);
            }
        }
        return l;
    }

    /** Деревина в блоці, хоч би що було над нею: шматки купи чи ціла колода */
    public static List<WoodPiece> pieces(BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) return pile.pieces();
        WoodPiece w = Chopping.pieceOfLog(level.getBlockState(pos));
        return w == null ? List.of() : List.of(w);
    }

    private static Member member(BlockGetter level, BlockPos b, WoodPiece o, BlockPos pos, WoodPiece w) {
        if (o == null) return null;
        int id = level.getBlockEntity(b) instanceof WoodPileBlockEntity pile ? pile.pieces().indexOf(o) : 0;
        return new Member(id, b.immutable(), o, (b.getX() - pos.getX()) * 16 + o.x - w.x, (b.getY() - pos.getY()) * 16 + o.y - w.y, (b.getZ() - pos.getZ()) * 16 + o.z - w.z);
    }

    /** Бік, з якого відкриється середина: на який дивишся; зсередини (навпроти — ще одна стінка) — null: різати нічого, протилежна стінка лишається цілою */
    public static Direction open(List<Member> all, Chiseling.Cut c) {
        Member m = all.get(0);
        int n = c.face().getAxis().ordinal(), s = c.face().getAxisDirection().getStep();
        int[] at = { m.x, m.y, m.z };
        at[n] += c.layer();
        at[Chiseling.Cut.axisU(c.face())] += c.u();
        at[Chiseling.Cut.axisV(c.face())] += c.v();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Member o : all) { lo = Math.min(lo, o.at(n)); hi = Math.max(hi, o.at(n) + o.size(n)); }
        for (at[n] += s; at[n] >= lo && at[n] < hi; at[n] += s)
            for (Member o : all) if (o.has(at[0], at[1], at[2]) && o.w.wood(at[0] - o.x, at[1] - o.y, at[2] - o.z)) return null;
        return c.face();
    }

    /** Що вибрати з частини m, щоб в усього дерева лишились стінки wall завтовшки — скрізь, крім боку open */
    public static List<int[]> cells(List<Member> all, Member m, int wall, Direction open) {
        List<int[]> l = new ArrayList<>();
        if (open == null || m.w.garden != null) return l;
        List<Member> near = new ArrayList<>();
        for (Member o : all) {
            boolean close = true;
            for (int a = 0; a < 3; a++) close &= o.at(a) <= m.at(a) + m.size(a) + wall && m.at(a) <= o.at(a) + o.size(a) + wall;
            if (close) near.add(o);
        }
        int n = open.getAxis().ordinal(), out = open.getAxisDirection().getStep();
        for (int y = 0; y < m.w.sy; y++) for (int z = 0; z < m.w.sz; z++) next:
            for (int x = 0; x < m.w.sx; x++) {
                if (!m.w.wood(x, y, z)) continue;
                int[] d = new int[3];
                for (d[0] = -1; d[0] <= 1; d[0]++) for (d[1] = -1; d[1] <= 1; d[1]++) for (d[2] = -1; d[2] <= 1; d[2]++)
                    if (d[n] != out && !within(near, m, m.x + x + d[0] * wall, m.y + y + d[1] * wall, m.z + z + d[2] * wall)) continue next;
                l.add(new int[]{ x, y, z });
            }
        return l;
    }

    private static boolean within(List<Member> near, Member first, int x, int y, int z) {
        if (first.has(x, y, z)) return true;
        for (Member o : near) if (o.has(x, y, z)) return true;
        return false;
    }

    /** Котрими боками частина m прилягає до інших частин того самого дерева (біт за `get3DDataValue`) */
    public static int inside(List<Member> all, Member m) {
        int mask = 0;
        for (Member o : all) if (o != m) for (Direction d : Direction.values()) {
            int n = d.getAxis().ordinal();
            boolean touch = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? o.at(n) == m.at(n) + m.size(n) : o.at(n) + o.size(n) == m.at(n);
            for (int a = 0; a < 3; a++) if (a != n && (o.at(a) >= m.at(a) + m.size(a) || m.at(a) >= o.at(a) + o.size(a))) touch = false;
            if (touch) mask |= 1 << d.get3DDataValue();
        }
        return mask;
    }

    /** Чи удар зачепив край, за яким — інша частина дерева: тоді і її бік стане видно */
    public static boolean exposes(List<Member> all, List<int[]> cells) {
        int mask = inside(all, all.get(0));
        WoodPiece w = all.get(0).w;
        for (int[] c : cells) for (Direction d : Direction.values()) {
            int n = d.getAxis().ordinal();
            if ((mask >> d.get3DDataValue() & 1) != 0 && c[n] == (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? w.size(d.getAxis()) - 1 : 0)) return true;
        }
        return false;
    }

    // ---------- рамка: гра гравця не знає, котрі блоки повалені, — каже сервер ----------

    private static List<BlockPos> shown = List.of();

    /** Те саме дерево блоками — у грі гравця */
    public static List<Member> seen(BlockGetter level, BlockPos pos, int index, WoodPiece w) {
        List<Member> l = new ArrayList<>();
        l.add(new Member(index, pos, w, 0, 0, 0));
        if (shown.contains(pos)) for (BlockPos b : shown) {
            if (b.equals(pos)) continue;
            for (WoodPiece o : pieces(level, b)) if (o.grain == w.grain && o.wood.equals(w.wood)) { l.add(member(level, b, o, pos, w)); break; }
        }
        return l;
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p instanceof net.minecraftforge.common.util.FakePlayer || p.connection == null
                || p.tickCount % EVERY != 0 || ChiselItem.hollow(p.getMainHandItem()) <= 0) return;
        List<BlockPos> l = new ArrayList<>();
        if (p.pick(Chopping.REACH, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && Chiseling.living(p.level(), hit.getBlockPos()) == null) {
            List<WoodPiece> there = Chiseling.targets(p.level(), hit.getBlockPos());
            if (there != null && !there.isEmpty()) for (Member m : of(p.serverLevel(), hit.getBlockPos(), 0, there.get(0))) l.add(m.pos);
        }
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Shown(l));
    }

    public record Shown(List<BlockPos> blocks) {
        public static void encode(Shown m, FriendlyByteBuf b) { b.writeCollection(m.blocks, FriendlyByteBuf::writeBlockPos); }
        public static Shown decode(FriendlyByteBuf b) { return new Shown(b.readList(FriendlyByteBuf::readBlockPos)); }
        public static void handle(Shown m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> shown = m.blocks);
            ctx.get().setPacketHandled(true);
        }
    }

    /** Скільки лишає зубило; 0 — звичайне (або в шматку земля) */
    public static int wall(ItemStack tool, WoodPiece w) { return w.garden != null ? 0 : ChiselItem.hollow(tool); }
}
