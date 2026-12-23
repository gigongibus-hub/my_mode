package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;

import java.util.*;

/**
 * НИТКА МІЖ КОЛОДАМИ (Fij, 21.11: «ниткою можна об'єднати фізичні дерева, як повідцем, і тоді вони не стануть блоками»;
 * «щільно, але не дуже — щоб були разом»; «прив'язувати до парканів»; «кінь тягає купу пов'язаних колод, і що більше прив'язано,
 * то йому важче»; «відчіпляти — як повідець»; «поки не рвуться»).
 * Прив'язати: ПКМ ниткою по фізичній колоді (там, куди клацнув, — вузол), потім ПКМ ниткою по іншій колоді або по паркану
 * (можна й навпаки: спершу паркан). Відв'язати: ПКМ ниткою по вузлу або присів + ПКМ порожньою рукою по колоді — нитка назад.
 * Нитка — як коротка мотузка: поки не натягнута, нічого не робить; натягнута — тягне обидва кінці один до одного.
 * Пов'язані колоди не стають блоками (і на землі лишаються фізичними). Нитка не рветься.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Tether {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double LENGTH = 0.6;          // нитка коротка: вузли не далі 0,6 бл. — колоди разом, але не впритул
    public static final double PULL_BIAS = 3.0;       // розтяг на 1 бл. — тягне 3 бл./с …
    public static final double MAX_PULL_SPEED = 2.0;  // … не швидше 2 бл./с (м'яко, без ривків)
    public static final double REACH = 5;             // клацнути можна з 5 бл.
    public static final double KNOT_PICK = 0.5;       // клацнув ниткою ближче 0,5 бл. до вузла — відв'язати його
    public static final int PENDING_TICKS = 20 * 30;  // «тримаєш кінець нитки» 30 с
    public static final int MISSING_TICKS = 100;      // другої колоди 5 с немає (розрубали, зникла) — нитка падає
    public static final double FENCE_KNOT_Y = 0.75;   // вузол на паркані — на висоті 0,75 стовпчика

    private Tether() {}

    /** Нитка: кінець a — на колоді-власниці (система тіла), кінець b — на іншій колоді (система тіла) або на паркані */
    public static final class Tie {
        public final Vector3d la = new Vector3d(), lb = new Vector3d();
        public UUID other;          // інша колода (або null — паркан)
        public BlockPos fence;      // паркан (або null)
        int otherId = -1, missing;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putDouble("AX", la.x); t.putDouble("AY", la.y); t.putDouble("AZ", la.z);
            t.putDouble("BX", lb.x); t.putDouble("BY", lb.y); t.putDouble("BZ", lb.z);
            if (other != null) t.putUUID("Other", other);
            if (fence != null) t.putLong("Fence", fence.asLong());
            return t;
        }

        static Tie load(CompoundTag t) {
            Tie k = new Tie();
            k.la.set(t.getDouble("AX"), t.getDouble("AY"), t.getDouble("AZ"));
            k.lb.set(t.getDouble("BX"), t.getDouble("BY"), t.getDouble("BZ"));
            if (t.hasUUID("Other")) k.other = t.getUUID("Other");
            if (t.contains("Fence")) k.fence = BlockPos.of(t.getLong("Fence"));
            return k.other == null && k.fence == null ? null : k;
        }

        Vector3d fencePoint() {
            return new Vector3d(fence.getX() + 0.5, fence.getY() + FENCE_KNOT_Y, fence.getZ() + 0.5);
        }
    }

    public static ListTag save(List<Tie> ties) {
        ListTag l = new ListTag();
        for (Tie t : ties) l.add(t.save());
        return l;
    }

    public static void load(ListTag l, List<Tie> out) {
        out.clear();
        for (Tag t : l) { Tie k = Tie.load((CompoundTag) t); if (k != null) out.add(k); }
    }

    // ---------- ПКМ ниткою ----------

    /** Гравець тримає кінець нитки: від колоди (id, вузол) або від паркану */
    private record Pending(int body, Vector3d local, BlockPos fence, long time) {}
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    @SubscribeEvent
    public static void onUseItem(PlayerInteractEvent.RightClickItem e) {
        if (handle(e.getEntity(), e.getHand(), e.getItemStack(), null)) { e.setCanceled(true); e.setCancellationResult(InteractionResult.SUCCESS); }
    }

    @SubscribeEvent
    public static void onUseOnBlock(PlayerInteractEvent.RightClickBlock e) {
        if (handle(e.getEntity(), e.getHand(), e.getItemStack(), e.getHitVec())) { e.setCanceled(true); e.setCancellationResult(InteractionResult.SUCCESS); }
    }

    private static boolean handle(Player pl, InteractionHand hand, ItemStack stack, BlockHitResult blockHit) {
        if (!stack.is(Items.STRING) || !(pl.level() instanceof ServerLevel level)) return false;
        Vec3 eye = pl.getEyePosition(), look = pl.getLookAngle();
        double limit = REACH;
        BlockPos fence = null;
        HitResult bh = blockHit != null ? blockHit : pl.pick(REACH, 1, false);
        if (bh.getType() == HitResult.Type.BLOCK) {
            limit = Math.min(limit, bh.getLocation().distanceTo(eye));
            BlockPos bp = ((BlockHitResult) bh).getBlockPos();
            if (level.getBlockState(bp).is(BlockTags.FENCES)) fence = bp;
        }
        WoodBodyEntity best = null;
        for (WoodBodyEntity e : BodyCollision.near(level, pl.getBoundingBox().inflate(REACH))) {
            int[] h = BodyChop.pick(e.body, eye, look, limit);
            if (h == null) continue;
            limit = h[2] / 1000.0;
            best = e;
        }
        Pending p = PENDING.get(pl.getUUID());
        if (p != null && level.getGameTime() - p.time > PENDING_TICKS) { PENDING.remove(pl.getUUID()); p = null; }
        if (best != null) {
            Vector3d at = new Vector3d(eye.x + look.x * limit, eye.y + look.y * limit, eye.z + look.z * limit);
            Vector3d local = best.body.toLocal(at, new Vector3d());
            // клацнув біля вузла — відв'язати
            if (p == null && untieNear(level, best, at, KNOT_PICK, pl)) { pl.swing(hand, true); return true; }
            if (p == null) {
                PENDING.put(pl.getUUID(), new Pending(best.getId(), local, null, level.getGameTime()));
                knotSound(level, at);
            } else if (p.fence != null) {
                tie(best, local, null, null, p.fence, pl, stack);
                PENDING.remove(pl.getUUID());
            } else if (p.body == best.getId()) {
                PENDING.remove(pl.getUUID());                                          // та сама колода — передумав
                knotSound(level, at);
            } else if (level.getEntity(p.body) instanceof WoodBodyEntity from && !from.isRemoved() && !from.left()) {
                tie(from, p.local, best, local, null, pl, stack);
                PENDING.remove(pl.getUUID());
            } else PENDING.put(pl.getUUID(), new Pending(best.getId(), local, null, level.getGameTime()));
            pl.swing(hand, true);
            return true;
        }
        if (fence == null) return false;
        Vector3d fp = new Vector3d(fence.getX() + 0.5, fence.getY() + FENCE_KNOT_Y, fence.getZ() + 0.5);
        if (p != null && p.fence == null && level.getEntity(p.body) instanceof WoodBodyEntity from && !from.isRemoved() && !from.left()) {
            tie(from, p.local, null, null, fence, pl, stack);
            PENDING.remove(pl.getUUID());
        } else if (p != null && fence.equals(p.fence)) {
            PENDING.remove(pl.getUUID());
            knotSound(level, fp);
        } else {
            PENDING.put(pl.getUUID(), new Pending(-1, null, fence, level.getGameTime()));
            knotSound(level, fp);
        }
        pl.swing(hand, true);
        return true;
    }

    private static void knotSound(ServerLevel level, Vector3d at) {
        level.playSound(null, BlockPos.containing(at.x, at.y, at.z), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 0.7F, 1.4F);
    }

    /** Прив'язати колоду `from` (вузол la) до колоди `to` (вузол lb) або до паркану; витрачає 1 нитку */
    public static void tie(WoodBodyEntity from, Vector3d la, WoodBodyEntity to, Vector3d lb, BlockPos fence, Player pl, ItemStack stack) {
        Tie t = new Tie();
        t.la.set(la);
        if (to != null) { t.other = to.getUUID(); t.otherId = to.getId(); t.lb.set(lb); to.body.asleep = false; }
        else t.fence = fence.immutable();
        from.ties.add(t);
        from.body.asleep = false;
        from.tethered = true;
        if (to != null) to.tethered = true;
        from.syncTies();
        if (pl != null && stack != null && !pl.getAbilities().instabuild) stack.shrink(1);
        Vector3d at = from.body.toWorld(la.x, la.y, la.z, new Vector3d());
        from.level().playSound(null, BlockPos.containing(at.x, at.y, at.z), SoundEvents.LEASH_KNOT_PLACE, SoundSource.PLAYERS, 0.8F, 1.5F);
    }

    /** Відв'язати нитку, вузол якої (на цій колоді чи на іншій, що до неї прив'язана) ближче `within` до точки; нитка — гравцю */
    public static boolean untieNear(ServerLevel level, WoodBodyEntity body, Vector3d at, double within, Player pl) {
        WoodBodyEntity owner = null;
        Tie found = null;
        double best = within;
        for (WoodBodyEntity e : PhysicsWorld.of(level).bodies())
            for (Tie t : e.ties) {
                Vector3d k = null;
                if (e == body) k = e.body.toWorld(t.la.x, t.la.y, t.la.z, new Vector3d());
                else if (body.getUUID().equals(t.other)) k = body.body.toWorld(t.lb.x, t.lb.y, t.lb.z, new Vector3d());
                if (k == null) continue;
                double d = k.distance(at);
                if (d < best) { best = d; owner = e; found = t; }
            }
        if (found == null) return false;
        untie(owner, found, pl);
        return true;
    }

    /** Будь-яку нитку цієї колоди (найближчу до точки) — для «присів + ПКМ порожньою рукою» */
    public static boolean untieAny(ServerLevel level, WoodBodyEntity body, Vector3d at, Player pl) {
        return untieNear(level, body, at, Double.MAX_VALUE, pl);
    }

    static void untie(WoodBodyEntity owner, Tie t, Player pl) {
        owner.ties.remove(t);
        owner.syncTies();
        Vector3d at = owner.body.toWorld(t.la.x, t.la.y, t.la.z, new Vector3d());
        ItemStack s = new ItemStack(Items.STRING);
        if (pl == null || !pl.getInventory().add(s)) owner.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(owner.level(), at.x, at.y, at.z, s));
        owner.level().playSound(null, BlockPos.containing(at.x, at.y, at.z), SoundEvents.LEASH_KNOT_BREAK, SoundSource.PLAYERS, 0.8F, 1.5F);
    }

    /** Колода зникла назавжди (стала блоками, впала у порожнечу): її нитки падають ниткою на землю */
    public static void dropAll(WoodBodyEntity owner) {
        for (Tie t : new ArrayList<>(owner.ties)) untie(owner, t, null);
    }

    /** Розрубали тіло (`BodyChop.rebuild`): кожен вузол переходить на ту нову частину, що найближче до нього */
    static void reattach(ServerLevel level, WoodBodyEntity old, List<WoodBodyEntity> fresh) {
        if (fresh.isEmpty()) { dropAll(old); return; }
        for (Tie t : old.ties) {
            Vector3d w = old.body.toWorld(t.la.x, t.la.y, t.la.z, new Vector3d());
            WoodBodyEntity n = nearest(fresh, w);
            n.body.toLocal(w, t.la);
            n.ties.add(t);
            n.tethered = true;
            n.syncTies();
        }
        old.ties.clear();
        for (WoodBodyEntity e : PhysicsWorld.of(level).bodies())
            for (Tie t : e.ties)
                if (old.getUUID().equals(t.other)) {
                    Vector3d w = old.body.toWorld(t.lb.x, t.lb.y, t.lb.z, new Vector3d());
                    WoodBodyEntity n = nearest(fresh, w);
                    n.body.toLocal(w, t.lb);
                    t.other = n.getUUID();
                    t.otherId = n.getId();
                    t.missing = 0;
                    n.tethered = true;
                    e.syncTies();
                }
    }

    private static WoodBodyEntity nearest(List<WoodBodyEntity> list, Vector3d w) {
        WoodBodyEntity best = list.get(0);
        double bd = Double.MAX_VALUE;
        Vector3d c = new Vector3d();
        for (WoodBodyEntity e : list)
            for (Part p : e.body.parts) {
                if (p.gone || p.leaf) continue;
                double d = e.body.toWorld(p.c.x, p.c.y, p.c.z, c).distance(w);
                if (d < bd) { bd = d; best = e; }
            }
        return best;
    }

    // ---------- фізика ----------

    /** Натягнута нитка цього тіку: тіло a (вузол la), тіло b (вузол lb) або нерухома точка */
    record Link(RigidBody a, Vector3d la, RigidBody b, Vector3d lb, Vector3d fixed) {}

    /**
     * Раз на тік (з `PhysicsWorld.tick`): знайти другі кінці, зібрати нитки, позначити пов'язані колоди (вони не стають блоками),
     * розбудити тих, чия нитка натягнута. Повертає зв'язки між колодами (для коня: яка купа разом) через `adj` і `fenced`.
     */
    static List<Link> prepare(ServerLevel level, Collection<WoodBodyEntity> all, Set<WoodBodyEntity> active,
                              Map<WoodBodyEntity, List<WoodBodyEntity>> adj, Set<WoodBodyEntity> fenced) {
        List<Link> links = new ArrayList<>();
        for (WoodBodyEntity e : all) e.tethered = false;
        for (WoodBodyEntity e : all) {
            boolean changed = false;
            for (Iterator<Tie> it = e.ties.iterator(); it.hasNext(); ) {
                Tie t = it.next();
                Vector3d pa = e.body.toWorld(t.la.x, t.la.y, t.la.z, new Vector3d());
                if (t.fence != null) {
                    if (level.isLoaded(t.fence) && !level.getBlockState(t.fence).is(BlockTags.FENCES)) {   // паркан зламали — нитка падає
                        it.remove();
                        changed = true;
                        level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, pa.x, pa.y, pa.z, new ItemStack(Items.STRING)));
                        continue;
                    }
                    e.tethered = true;
                    fenced.add(e);
                    Vector3d fp = t.fencePoint();
                    if (active.contains(e)) {
                        links.add(new Link(e.body, t.la, null, null, fp));
                        if (pa.distance(fp) > LENGTH) wake(e.body);
                    }
                    continue;
                }
                Entity o = level.getEntity(t.other);
                if (!(o instanceof WoodBodyEntity ob) || ob.isRemoved()) {
                    if (++t.missing > MISSING_TICKS) {
                        it.remove();
                        changed = true;
                        level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, pa.x, pa.y, pa.z, new ItemStack(Items.STRING)));
                    }
                    e.tethered = true;
                    continue;
                }
                t.missing = 0;
                if (t.otherId != ob.getId()) { t.otherId = ob.getId(); changed = true; }
                e.tethered = true;
                ob.tethered = true;
                adj.computeIfAbsent(e, k -> new ArrayList<>()).add(ob);
                adj.computeIfAbsent(ob, k -> new ArrayList<>()).add(e);
                if (active.contains(e) && active.contains(ob)) {
                    links.add(new Link(e.body, t.la, ob.body, t.lb, null));
                    Vector3d pb = ob.body.toWorld(t.lb.x, t.lb.y, t.lb.z, new Vector3d());
                    if (pa.distance(pb) > LENGTH) { wake(e.body); wake(ob.body); }
                }
            }
            if (changed) e.syncTies();
        }
        return links;
    }

    private static void wake(RigidBody b) {
        b.asleep = false;
        b.still = 0;
    }

    /** Купа пов'язаних колод, у якій ця (для коня: скільки тягне); `fenced[0]` — чи прив'язана купа до паркану */
    static Set<WoodBodyEntity> group(WoodBodyEntity start, Map<WoodBodyEntity, List<WoodBodyEntity>> adj, Set<WoodBodyEntity> fencedSet, boolean[] fenced) {
        Set<WoodBodyEntity> seen = new HashSet<>();
        Deque<WoodBodyEntity> q = new ArrayDeque<>();
        q.add(start);
        seen.add(start);
        while (!q.isEmpty()) {
            WoodBodyEntity e = q.poll();
            if (fencedSet.contains(e)) fenced[0] = true;
            for (WoodBodyEntity n : adj.getOrDefault(e, List.of())) if (seen.add(n)) q.add(n);
        }
        return seen;
    }

    /** Натягнута нитка (за підкрок, разом із дотиками): тягне вузли один до одного, без ривка; сплячий кінець — як нерухомий */
    static void solve(Link l) {
        RigidBody a = l.a, b = l.b != null && !l.b.asleep ? l.b : null;
        boolean aMoves = !a.asleep;
        if (!aMoves && b == null) return;
        Vector3d pa = a.toWorld(l.la.x, l.la.y, l.la.z, new Vector3d());
        Vector3d pb = l.b != null ? l.b.toWorld(l.lb.x, l.lb.y, l.lb.z, new Vector3d()) : l.fixed;
        Vector3d n = new Vector3d(pb).sub(pa);
        double dist = n.length();
        if (dist <= LENGTH || dist < 1e-6) return;
        n.div(dist);
        Vector3d ca = a.comWorld(new Vector3d()), cb = b != null ? b.comWorld(new Vector3d()) : null;
        double rel = (aMoves ? a.velAt(pa, ca, new Vector3d()).dot(n) : 0) - (b != null ? b.velAt(pb, cb, new Vector3d()).dot(n) : 0);
        double want = Math.min(MAX_PULL_SPEED, (dist - LENGTH) * PULL_BIAS);
        if (rel >= want) return;                                         // нитка лише тягне, не штовхає
        double k = (aMoves ? a.invMassAlong(new Vector3d(pa).sub(ca), n) : 0) + (b != null ? b.invMassAlong(new Vector3d(pb).sub(cb), n) : 0);
        if (k <= 0) return;
        double j = (want - rel) / k;
        if (aMoves) a.impulse(new Vector3d(n).mul(j), pa, ca);
        if (b != null) b.impulse(new Vector3d(n).mul(-j), pb, cb);
    }

    // ---------- гравцю ----------

    /** Гравцю: нитки колоди одним тегом (вузол, id другої колоди або −1 і точка паркану) */
    public static CompoundTag clientTag(List<Tie> ties) {
        ListTag l = new ListTag();
        for (Tie t : ties) {
            CompoundTag c = new CompoundTag();
            c.putDouble("AX", t.la.x); c.putDouble("AY", t.la.y); c.putDouble("AZ", t.la.z);
            c.putInt("O", t.fence != null ? -1 : t.otherId);
            Vector3d b = t.fence != null ? t.fencePoint() : t.lb;
            c.putDouble("BX", b.x); c.putDouble("BY", b.y); c.putDouble("BZ", b.z);
            l.add(c);
        }
        CompoundTag out = new CompoundTag();
        out.put("T", l);
        return out;
    }

    /** Гравцю: чи є в колоди хоч одна нитка (своя чи від іншої колоди) */
    public static boolean clientTied(Level level, WoodBodyEntity body) {
        if (!body.clientTies().getList("T", Tag.TAG_COMPOUND).isEmpty()) return true;
        double[] bb = body.body.aabb();
        for (WoodBodyEntity e : BodyCollision.near(level, new net.minecraft.world.phys.AABB(bb[0], bb[1], bb[2], bb[3], bb[4], bb[5]).inflate(1)))
            for (Tag t : e.clientTies().getList("T", Tag.TAG_COMPOUND))
                if (((CompoundTag) t).getInt("O") == body.getId()) return true;
        return false;
    }
}
