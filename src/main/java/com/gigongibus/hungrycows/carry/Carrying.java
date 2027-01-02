package com.gigongibus.hungrycows.carry;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.ModSounds;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodBundleItem;
import com.gigongibus.hungrycows.chop.Ponds;
import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.PhysicsWorld;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.WetLogs;
import com.gigongibus.hungrycows.weight.WoodWeight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ДЕРЕВО В РУКАХ (Fij, 24.12, як у моді Carry On): в інвентар — лише шматки до половини блока; цілу колоду, більший шматок чи важку
 * в'язанку несеш у руках: присів, навівся, R. ПКМ — поставити, як простий блок; ще раз R — кинути; ударили — випадає. Важче —
 * повільніше. Дерево ламається лише сокирою (у творчому режимі — як завжди). Поки: дуб, темний дуб, ялина.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Carrying {
    private Carrying() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final float POCKET_MAX = 0.5F;          // частка блока, яка ще влазить в інвентар (Fij: 50% і менше)
    // за вагою (Fij, 28.12: «реальна тяжкість»)
    public static final double LIFT_MAX = 1310;           // кг — найважчий вантаж: колода до 20 пікселів завдовжки, і свіжа, й темний дуб (Fij, 28.12); більше — лише волочити
    public static final double WATER_DROP = 0.5;          // не дістає дна у воді, глибшій за стільки (бл.) …
    public static final double WATER_DEEP = 1.0;          // … або вода вже по пояс — колода випадає з рук
    public static final double SLOW_FROM = 250, SLOW_LIGHT = 0.10;   // від стількох кг повільніший на стільки …
    public static final double SLOW_HEAVY = 0.45;         // … а з LIFT_MAX — на стільки
    public static final double TIRE_PER_BLOCK = 0.1;      // голодніє: за блок ходи з вантажем LIFT_MAX (біг без вантажу — 0,1)
    public static final int BREATH_MAX = 90, BREATH_MIN = 35;        // важко дихає раз на стільки тіків ходи: легкий вантаж … найважчий
    public static final double THROW_EASY = 0.4;          // до стількох тонн кидає на повну, важче — ближче
    public static final double REACH = 6;                 // звідки можна взяти / куди поставити (бл. від очей)
    public static final double THROW_SPEED = 5;           // кинув — швидкість цілої колоди, бл./с (легший шматок — трохи швидше)
    public static final double THROW_UP = 1.5;            // і трохи вгору
    public static final double DROP_SPEED = 0.6;          // випала від удару — ледь уперед
    public static final double[][] HOLD_AT = { { 1.15, 1.0 }, { 0.9, 1.4 }, { 0, 2.4 }, { 0, 0.6 } };   // звідки вилітає: уперед, угору від ніг (перше вільне)
    private static final double MARGIN = 0.03, SAMPLE = 0.2;

    private static final String KEY = "HcCarry";
    private static final UUID SLOW_ID = UUID.fromString("6f0b7a52-2f0c-4d0e-9a52-0c1f5d1f7a11");

    // гра гравця: хто що несе (надсилає сервер)
    private static final Map<Integer, ItemStack> CLIENT = new ConcurrentHashMap<>();

    // ---------- що важке ----------

    /** Ціла колода дерева, яке ми рубаємо */
    public static boolean isLog(ItemStack s) {
        return s.getItem() instanceof BlockItem b && Chopping.woodOf(b.getBlock().defaultBlockState()) != null;
    }

    /** Скільки блока в предметі (0 — не деревина) */
    public static float fraction(ItemStack s) {
        if (s.isEmpty()) return 0;
        if (Armful.is(s)) return Armful.fraction(s);
        if (isLog(s)) return 1;
        if (s.getItem() instanceof WoodPieceItem) {
            WoodPiece w = WoodPieceItem.piece(s);
            return w.fraction() + (w.garden == null ? 0 : w.garden.litres() / 1000) + com.gigongibus.hungrycows.chop.Vessel.litres(s) / 1000;      // з водою — важча
        }
        if (s.getItem() instanceof WoodBundleItem) return total(WoodBundleItem.pieces(s));
        return 0;
    }

    private static float total(List<WoodPiece> l) {
        float f = 0;
        for (WoodPiece w : l) f += w.fraction();
        return f;
    }

    public static boolean heavy(float fraction) {
        return fraction > POCKET_MAX;
    }

    /** Предмет зі шматка; цілий і недоторканий — сама колода */
    public static ItemStack stackOf(WoodPiece w) {
        if (w.volume() == WoodPiece.FULL * WoodPiece.FULL * WoodPiece.FULL && w.notch <= 0 && w.plain() && w.heart == 0)
            for (String id : new String[] { "%s_log", "stripped_%s_log", "%s_wood", "stripped_%s_wood" }) {
                Block b = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation("minecraft", id.formatted(w.wood)));
                WoodPiece whole = b == null ? null : Chopping.pieceOfLog(b.defaultBlockState());
                if (whole != null && whole.canonical().look() == w.canonical().look()) return WoodWeight.wet(new ItemStack(b), w.moist);
            }
        return WoodPieceItem.of(w);
    }

    // ---------- що несе ----------

    public static ItemStack held(Player p) {
        if (p.level().isClientSide) return CLIENT.getOrDefault(p.getId(), ItemStack.EMPTY);
        CompoundTag t = p.getPersistentData();
        return t.contains(KEY) ? ItemStack.of(t.getCompound(KEY)) : ItemStack.EMPTY;
    }

    public static boolean busy(Player p) {
        return p.level().isClientSide ? CLIENT.containsKey(p.getId()) : p.getPersistentData().contains(KEY);
    }

    private static void set(ServerPlayer p, ItemStack s) {
        if (s.isEmpty()) p.getPersistentData().remove(KEY);
        else p.getPersistentData().put(KEY, s.copyWithCount(1).save(new CompoundTag()));
        refresh(p);
    }

    /** Швидкість і вигляд у всіх, хто бачить */
    private static void refresh(ServerPlayer p) {
        ItemStack s = held(p);
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SLOW_ID);
            if (!s.isEmpty()) speed.addTransientModifier(new AttributeModifier(SLOW_ID, "hungrycows carry", -slow(WoodWeight.kg(s)), AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        if (p instanceof FakePlayer || p.connection == null) return;
        ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), new CarryPacket.State(p.getId(), s));
    }

    public static double slow(double kg) {
        double k = Math.max(0, Math.min(1, (kg - SLOW_FROM) / (LIFT_MAX - SLOW_FROM)));
        return SLOW_LIGHT + (SLOW_HEAVY - SLOW_LIGHT) * k;
    }

    /** Стільки руками не підняти */
    public static boolean tooHeavy(ItemStack s) {
        return WoodWeight.kg(s) > LIFT_MAX;
    }

    /** Іде з вантажем (чи волочить): голодніє й важко дихає; load — 0…1 (1 — найбільше, що може) */
    public static void toil(ServerPlayer p, double load) {
        if (p.getAbilities().instabuild) return;
        CompoundTag t = p.getPersistentData();
        double dx = p.getX() - t.getDouble("HcToilX"), dz = p.getZ() - t.getDouble("HcToilZ"), d = Math.hypot(dx, dz);
        t.putDouble("HcToilX", p.getX());
        t.putDouble("HcToilZ", p.getZ());
        if (d < 0.01 || d > 1) return;                                // стоїть (або щойно взявся чи телепортувався)
        load = Math.max(0, Math.min(1, load));
        p.causeFoodExhaustion((float) (TIRE_PER_BLOCK * load * d));
        int left = t.getInt("HcBreath") - 1;
        if (left <= 0) {
            left = (int) (BREATH_MAX - (BREATH_MAX - BREATH_MIN) * load);
            p.level().playSound(null, p.getX(), p.getEyeY(), p.getZ(), SoundEvents.PLAYER_BREATH, SoundSource.PLAYERS, 0.25F + 0.35F * (float) load, 0.85F + p.getRandom().nextFloat() * 0.15F);
        }
        t.putInt("HcBreath", left);
    }

    @SubscribeEvent
    public static void onPlayerTick(net.minecraftforge.event.TickEvent.PlayerTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || !busy(p)) return;
        // упав у воду — випало з рук (Fij, 28.12); мілку калюжу перейти можна
        double water = p.getFluidHeight(net.minecraft.tags.FluidTags.WATER);
        if (water > WATER_DEEP || water > WATER_DROP && !p.onGround()) { drop(p); return; }
        toil(p, WoodWeight.kg(held(p)) / LIFT_MAX);
    }

    /** Гра гравця: сервер сказав, що несе гравець id */
    static void clientState(int id, ItemStack s) {
        if (s.isEmpty()) CLIENT.remove(id);
        else CLIENT.put(id, s);
    }

    public static void clientClear() {
        CLIENT.clear();
    }

    /** Дати гравцю деревину: легку — в інвентар, важку — в руки (руки зайняті — на землю тілом); у творчому — завжди в інвентар */
    public static void give(Player p, ItemStack s) {
        if (heavy(fraction(s)) && (!p.getAbilities().instabuild || Armful.is(s)) && p instanceof ServerPlayer sp) {
            if (busy(sp) || tooHeavy(s)) release(sp, s, DROP_SPEED, 0);
            else set(sp, s);
        } else if (!p.getInventory().add(isLog(s) ? WoodWeight.plain(s) : s)) p.drop(s, false);
    }

    // ---------- взяти ----------

    private static boolean ready(ServerPlayer p) {
        return p.isShiftKeyDown() && !p.isSpectator() && p.isAlive() && p.mayBuild() && !busy(p);
    }

    /** Фізичне тіло: одна колода або один шматок, більший за половину блока (ціле дерево не підняти — лише рипне) */
    public static boolean take(ServerPlayer p, WoodBodyEntity e) {
        if (!ready(p) || e.isRemoved() || e.left() || e.holderId() >= 0 || e.body.hinged || e.tied()) return false;
        if (BodyChop.pick(e.body, p.getEyePosition(), p.getLookAngle(), REACH + 1) == null) return false;
        if (com.gigongibus.hungrycows.phys.Burning.tooHot(p, e)) return false;
        Part only = null;
        int solid = 0;
        for (Part a : e.body.parts) {
            if (a.gone || a.leaf) continue;
            solid++;
            if (only == null || a.vol > only.vol) only = a;
        }
        if (solid == 0) return false;
        e.air();
        // відрубане трохи довше за блок — колода й короткий кінець: береться разом, до 20 пікселів (Fij, 28.12); довше — уже стовбур
        if (solid > 1 && !Armful.fits(e.body)) return haul(p, e);
        ItemStack s = only.kind == Part.PIECE ? stackOf(only.piece) : WoodWeight.wet(new ItemStack(only.state.getBlock()), only.moist());
        if (only.heart != 0) s = stackOf(BodyChop.pieceOf(only));
        if (fraction(s) <= 0) return false;
        if (solid > 1) s = Armful.write(s, e.body);
        var liquid = com.gigongibus.hungrycows.chop.Ponds.all(e.body);         // разом із водою
        if (liquid != null) {
            var ware = Armful.ware(s);
            float cap = Armful.is(s) ? ware == null ? 0 : ware.litres() : com.gigongibus.hungrycows.chop.Vessel.info(WoodPieceItem.piece(s)).litres();
            com.gigongibus.hungrycows.chop.Vessel.with(s, new com.gigongibus.hungrycows.chop.Vessel.Liquid(liquid.kind(), Math.min(cap, liquid.litres())));
        }
        if (tooHeavy(s) && !p.getAbilities().instabuild) return haul(p, e);
        for (Part a : e.body.parts) {                                  // листя, що ще трималось, осипається
            if (a.gone || !a.leaf) continue;
            Vector3d c = e.body.toWorld(a.c.x, a.c.y, a.c.z, new Vector3d());
            p.serverLevel().levelEvent(2001, BlockPos.containing(c.x, c.y, c.z), Block.getId(a.state));
        }
        com.gigongibus.hungrycows.chop.Ponds.take(e.body);
        e.discard();
        took(p, s, e.blockPosition());
        return true;
    }

    /** Не підняти — узятись і волочити за собою (`Trunk`); і цього не зрушить — лише рипнуло */
    private static boolean haul(ServerPlayer p, WoodBodyEntity e) {
        if (com.gigongibus.hungrycows.phys.Trunk.haul(p, e)) return true;
        creak(p.serverLevel(), e.blockPosition());
        return false;
    }

    /** Блок: поставлена чи повалена колода (не з дерева, що росте), шматок з купи, перев'язана купа цілою */
    public static boolean take(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        if (!ready(p) || !level.hasChunkAt(pos) || p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > REACH + 1 || !level.mayInteract(p, pos)) return false;
        ItemStack s;
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            if (com.gigongibus.hungrycows.phys.Burning.tooHot(p, pile)) return false;
            pile.air();
            if (pile.tied()) {
                s = WoodBundleItem.of(pile);
                if (!heavy(fraction(s))) return false;
                if (tooHeavy(s) && !p.getAbilities().instabuild) { creak(level, pos); return false; }      // розв'яжи й неси частинами
                level.removeBlock(pos, false);
            } else {
                if (pile.strings() > 0) return false;
                int[] hit = Chopping.pick(pile.pieces(), pos, p.getEyePosition(), p.getLookAngle());
                if (hit == null) return false;
                WoodPiece lifted = pile.pieces().get(hit[0]);
                if (com.gigongibus.hungrycows.phys.Giant.joined(level, pos, lifted)) {                  // товстий стовбур: чверть з нього не витягти, лише волочити весь
                    if (haul(p, pos)) return true;
                    creak(level, pos);
                    return false;
                }
                float water = com.gigongibus.hungrycows.chop.Vessel.resting(pile, lifted);
                if ((water > 0 || lifted.garden != null) && WoodWeight.kg(lifted) + water > LIFT_MAX && !p.getAbilities().instabuild) { creak(level, pos); return false; }      // повну не зрушити
                if (heavy(pile.pieces().get(hit[0]).fraction()) && WoodWeight.kg(pile.pieces().get(hit[0])) > LIFT_MAX && !p.getAbilities().instabuild) return haul(p, pos);
                s = com.gigongibus.hungrycows.chop.Vessel.lift(pile, lifted);
                pile.pieces().remove(hit[0]);
                if (pile.pieces().isEmpty()) level.removeBlock(pos, false);
                else pile.changed();
            }
        } else {
            BlockState st = level.getBlockState(pos);
            // пень чи обрубок, над яким уже нічого немає (Fij, 27.12: «обрублене дерево не можна взяти»)
            if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity cut && cut.worked()) {
                if (cut.lit()) { com.gigongibus.hungrycows.phys.Burning.ouch(p); return false; }
                // гілка з недорубаною зарубкою тримається за дерево збоку, а не згори
                if (isWood(level.getBlockState(pos.above())) || !cut.felled() && cut.axis() != Direction.Axis.Y) { creak(level, pos); return false; }
                s = stackOf(cut.rest());
                if (tooHeavy(s) && !p.getAbilities().instabuild) { creak(level, pos); return false; }
                level.removeBlock(pos, false);
                PhysicsWorld.of(level).wakeNear(pos);
                took(p, s, pos);
                return true;
            }
            if (Chopping.woodOf(st) == null) return false;
            if (growing(level, pos)) { creak(level, pos); return false; }
            s = WoodWeight.wet(new ItemStack(st.getBlock()), WetLogs.get(level, pos));
            if (tooHeavy(s) && !p.getAbilities().instabuild) return haul(p, pos);
            WetLogs.take(level, pos);
            FallenLogs.get(level).unmark(pos);
            level.removeBlock(pos, false);
        }
        PhysicsWorld.of(level).wakeNear(pos);
        took(p, s, pos);
        return true;
    }

    /** Колода чи шматок, що стоїть блоком: стає тілом — і волочити */
    private static boolean haul(ServerPlayer p, BlockPos pos) {
        WoodBodyEntity e = com.gigongibus.hungrycows.phys.Turning.lift(p, pos);
        return e != null && haul(p, e);
    }

    /** Виріб з дерева: посудина, хоч порожня, хоч з водою чи землею */
    public static boolean ware(ItemStack s) {
        if (Armful.is(s)) return Armful.ware(s) != null;
        if (!(s.getItem() instanceof WoodPieceItem)) return false;
        WoodPiece w = WoodPieceItem.piece(s);
        return w.garden != null || com.gigongibus.hungrycows.chop.Vessel.liquid(s) != null || com.gigongibus.hungrycows.chop.Vessel.product(w);
    }

    private static void took(ServerPlayer p, ItemStack s, BlockPos pos) {
        if (ware(s) && !busy(p) && (!tooHeavy(s) || p.getAbilities().instabuild)) set(p, s);      // посудину несе в руках, як колоду, хоч яка легка (Fij, 2.01); в інвентар — ПКМ порожньою рукою
        else give(p, s);                                               // легке — одразу в інвентар
        p.level().playSound(null, pos, SoundEvents.WOOD_HIT, SoundSource.PLAYERS, 0.8F, 0.7F);
        p.level().playSound(null, pos, SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.7F, 0.7F);
    }

    /** Важко — лише рипнуло */
    public static void creak(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.8F, 0.5F);
    }

    /** Колода — частина дерева, що росте: біля неї природне листя або стовбур під нею стоїть на землі як дерево */
    public static boolean growing(ServerLevel level, BlockPos pos) {
        if (FallenLogs.get(level).isFallen(level, pos)) return false;
        for (Direction d : Direction.values()) {
            BlockState n = level.getBlockState(pos.relative(d));
            if (n.is(BlockTags.LEAVES) && n.hasProperty(LeavesBlock.PERSISTENT) && !n.getValue(LeavesBlock.PERSISTENT)) return true;
        }
        String wood = Chopping.woodOf(level.getBlockState(pos));
        BlockPos b = pos;
        while (wood != null && wood.equals(Chopping.woodOf(level.getBlockState(b.below()))) && !FallenLogs.get(level).isFallen(level, b.below())) b = b.below();
        return Felling.isTrunk(level, pos) || level.getBlockState(b.below()).is(Felling.FELLING_CUT.get()) && level.getBlockEntity(b.below()) instanceof FellingCutBlockEntity f && !f.felled()
                || Felling.isTrunk(level, b);
    }

    // ---------- поставити, кинути ----------

    /** ПКМ: колода — як простий блок (вісь — від грані), шматок — як з руки (лежачи; присівши — стоячи) */
    public static boolean place(ServerPlayer p, BlockHitResult hit) {
        ItemStack s = held(p);
        ServerLevel level = p.serverLevel();
        BlockPos pos = hit.getBlockPos();
        if (s.isEmpty() || p.isSpectator() || !p.isAlive() || !p.mayBuild() || !level.hasChunkAt(pos)
                || p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > REACH + 1 || !level.mayInteract(p, pos)) return false;
        if (Armful.is(s)) {                                            // довша за блок — не блоком, а лягає як є
            return lay(p, s, hit.getLocation(), hit.getDirection());
        }
        UseOnContext ctx = new UseOnContext(level, p, InteractionHand.MAIN_HAND, s, hit);
        BlockPos at = isLog(s) ? new net.minecraft.world.item.context.BlockPlaceContext(ctx).getClickedPos() : null;
        var wet = WoodWeight.moist(s);
        boolean ok = s.getItem().useOn(ctx).consumesAction();
        if (ok && at != null && Chopping.woodOf(level.getBlockState(at)) != null) WetLogs.put(level, at, wet == null ? null : wet.now(com.gigongibus.hungrycows.weight.Moist.Place.ROOF));
        if (ok) {
            set(p, ItemStack.EMPTY);
            p.swing(InteractionHand.MAIN_HAND, true);
        }
        return ok;
    }

    /** ПКМ, дивлячись на фізичний шматок: шматок — на нього чи поруч; ціла колода — на блок за ним */
    public static boolean placeOnBody(ServerPlayer p) {
        ItemStack s = held(p);
        if (s.isEmpty() || p.isSpectator() || !p.isAlive() || !p.mayBuild()) return false;
        BlockHitResult hit = com.gigongibus.hungrycows.phys.WoodPlacing.blockUnderLook(p);
        if (Armful.is(s)) {                                            // на дерево, на яке дивиться
            double best = REACH;
            for (WoodBodyEntity b : com.gigongibus.hungrycows.phys.BodyCollision.near(p.level(), p.getBoundingBox().inflate(REACH))) {
                int[] h = BodyChop.pick(b.body, p.getEyePosition(), p.getLookAngle(), best);
                if (h != null) best = h[2] / 1000.0;
            }
            return best < REACH && lay(p, s, p.getEyePosition().add(p.getLookAngle().scale(best)), Direction.UP);
        }
        if (!(s.getItem() instanceof WoodPieceItem)) return hit != null && place(p, hit);
        if (hit != null && !p.serverLevel().mayInteract(p, hit.getBlockPos())) return false;
        if (!com.gigongibus.hungrycows.phys.WoodPlacing.place(p, s, hit)) return false;
        set(p, ItemStack.EMPTY);
        p.swing(InteractionHand.MAIN_HAND, true);
        return true;
    }

    public static final double LAY_GAP = 0.02;             // довгу колоду кладе ледь над поверхнею (бл.) …
    public static final double LAY_RISE = 0.25, LAY_RISE_MAX = 1.5;   // … зайнято — вище на стільки, щонайбільше на

    /** Покласти довгу колоду (понад блок) там, куди дивиться: лежачи вздовж погляду, присівши — сторчма */
    private static boolean lay(ServerPlayer p, ItemStack s, Vec3 at, Direction side) {
        ServerLevel level = p.serverLevel();
        WoodBodyEntity e = body(level, s);
        Quaterniond q = new Quaterniond().rotateY(-Math.PI / 2 * Math.round(p.getYRot() / 90));
        var ware = Armful.ware(s);
        if (!p.isShiftKeyDown() && ware == null) q.rotateX(Math.PI / 2);
        q.mul(ware == null ? Armful.upright(s) : ware.turn());              // посудина — завжди отвором догори
        RigidBody b = e.body;
        double half = 0;                                               // пів розміру поперек поверхні
        Vector3d n = q.transformInverse(new Vector3d(side.getStepX(), side.getStepY(), side.getStepZ()));
        for (Part x : b.parts) half = Math.max(half, Math.abs(x.c.dot(n)) + Math.abs(n.x) * x.hx + Math.abs(n.y) * x.hy + Math.abs(n.z) * x.hz);
        Vector3d com = q.transform(new Vector3d(b.com));
        for (double up = 0; up <= LAY_RISE_MAX; up += LAY_RISE) {
            Vector3d mid = new Vector3d(at.x + side.getStepX() * (half + LAY_GAP), at.y + side.getStepY() * (half + LAY_GAP) + up, at.z + side.getStepZ() * (half + LAY_GAP));
            if (!PhysicsWorld.of(level).fits(e, mid, q, 0, SAMPLE)) continue;
            spawn(level, e, q, List.of(mid.add(com)), new Vector3d());
            Ponds.add(e, Vessel.liquid(s));
            set(p, ItemStack.EMPTY);
            p.swing(InteractionHand.MAIN_HAND, true);
            level.playSound(null, at.x, at.y, at.z, ModSounds.KNOCK.get(), SoundSource.BLOCKS, 1F, 0.8F);
            return true;
        }
        creak(level, BlockPos.containing(at));
        return false;
    }

    /** Кинути вперед */
    public static void toss(ServerPlayer p) {
        ItemStack s = held(p);
        if (s.isEmpty() || p.isSpectator()) return;
        set(p, ItemStack.EMPTY);
        release(p, s, THROW_SPEED, THROW_UP);
        p.swing(InteractionHand.MAIN_HAND, true);
        p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.6F, 0.6F);
    }

    /** Випало з рук */
    public static void drop(ServerPlayer p) {
        ItemStack s = held(p);
        if (s.isEmpty()) return;
        set(p, ItemStack.EMPTY);
        release(p, s, DROP_SPEED, 0);
    }

    /** З рук — фізичним тілом: лежить упоперек, перед гравцем; в'язанка розсипається, нитки — поруч */
    private static void release(ServerPlayer p, ItemStack s, double speed, double up) {
        ServerLevel level = p.serverLevel();
        var spilled = com.gigongibus.hungrycows.chop.Vessel.liquid(s);                       // вода розхлюпалась
        if (spilled != null) com.gigongibus.hungrycows.chop.Vessel.splash(level, p.position().add(0, 0.5, 0), spilled.kind(), spilled.litres());
        if (s.getItem() instanceof WoodPieceItem && WoodPieceItem.piece(s).garden != null) {
            WoodPiece w = WoodPieceItem.piece(s);
            com.gigongibus.hungrycows.chop.Garden.drop(level, p.blockPosition(), w);
            s = WoodPieceItem.of(w);
        }
        List<ItemStack> parts = new ArrayList<>();
        if (s.getItem() instanceof WoodBundleItem) {
            for (WoodPiece w : WoodBundleItem.pieces(s)) parts.add(stackOf(w));
            Block.popResource(level, p.blockPosition(), new ItemStack(Items.STRING, WoodPileBlockEntity.STRINGS_TO_TIE));
        } else parts.add(s);
        int quarter = Math.round(p.getYRot() / 90);
        Quaterniond q = new Quaterniond().rotateY(-Math.PI / 2 * quarter).rotateZ(Math.PI / 2);
        Vec3 look = p.getLookAngle();
        Vec3 fwd = Vec3.directionFromRotation(0, p.getYRot());
        for (ItemStack one : parts) {
            WoodBodyEntity e = body(level, one);
            List<Vector3d> at = new ArrayList<>();
            for (double[] h : HOLD_AT) at.add(new Vector3d(p.getX() + fwd.x * h[0], p.getY() + h[1], p.getZ() + fwd.z * h[0]));
            double k = speed * Math.min(1, THROW_EASY / Math.max(1e-3, e.body.mass));
            spawn(level, e, Armful.is(one) ? new Quaterniond(q).mul(Armful.upright(one)) : q, at, new Vector3d(look.x * k, look.y * k + up, look.z * k));
        }
    }

    private static WoodBodyEntity body(ServerLevel level, ItemStack s) {
        RigidBody b = new RigidBody();
        if (Armful.is(s)) {
            b.parts.addAll(Armful.parts(s, level));
            b.recompute();
            return new WoodBodyEntity(level, b, b.parts.stream().anyMatch(x -> x.kind == Part.BLOCK) ? WoodBodyEntity.TREE : WoodBodyEntity.PIECE);
        }
        boolean log = isLog(s);
        b.parts.add(log ? Part.log(((BlockItem) s.getItem()).getBlock().defaultBlockState(), new Vector3d(), WoodWeight.moist(s))
                : Part.piece(WoodPieceItem.piece(s), new Vector3d()));
        b.recompute();
        WoodBodyEntity e = new WoodBodyEntity(level, b, log ? WoodBodyEntity.TREE : WoodBodyEntity.PIECE);
        e.plain = log;
        e.turned = true;
        return e;
    }

    /** Тіло — серединою в перше вільне місце (ніде — в останнє, фізика виштовхне) */
    private static void spawn(ServerLevel level, WoodBodyEntity e, Quaterniond q, List<Vector3d> at, Vector3d v) {
        RigidBody b = e.body;
        Vector3d com = q.transform(new Vector3d(b.com)), pos = null;
        for (Vector3d c : at) {
            pos = new Vector3d(c).sub(com);
            if (PhysicsWorld.of(level).fits(e, pos, q, MARGIN, SAMPLE)) break;
        }
        b.q.set(q);
        b.pos.set(pos);
        b.v.set(v);
        b.updateWorld();
        e.setPos(pos.x, pos.y, pos.z);
        level.addFreshEntity(e);
    }

    // ---------- ламати дерево — лише сокирою ----------

    /** Блок деревини, для якого діє правило: колода (3 види), зарубка чи пень, купа шматків */
    public static boolean isWood(BlockState s) {
        return Chopping.woodOf(s) != null || s.is(Felling.FELLING_CUT.get()) || s.is(Chopping.WOOD_PILE.get());
    }

    /** Ламає (не рубає) лише сокирою в головній руці: другою гра блоків не ламає */
    private static boolean breaks(Player p) {
        return p.getMainHandItem().getItem() instanceof net.minecraft.world.item.AxeItem && !busy(p);
    }

    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed e) {
        Player p = e.getEntity();
        // дерево, що стоїть, і сокирою не ламається — лише рубається, на будь-якій висоті (Fij, 26.12)
        if (isWood(e.getState()) && (!breaks(p) || !p.getAbilities().instabuild && e.getPosition().isPresent()
                && Felling.isTrunk(p.level(), e.getPosition().get()))) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBreakEarly(BlockEvent.BreakEvent e) {
        Player p = e.getPlayer();
        if (p == null || p.getAbilities().instabuild && !busy(p)) return;
        if (busy(p) || isWood(e.getState()) && !breaks(p)) e.setCanceled(true);
    }

    /** Зламав сокирою: легкі шматки — предметами, цілу колоду й великі — фізично поруч (в інвентар їм не можна). Останнім — після смоли, падіння дерева тощо */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent e) {
        Player p = e.getPlayer();
        if (!(e.getLevel() instanceof ServerLevel level) || p == null || p.getAbilities().instabuild) return;
        BlockPos pos = e.getPos();
        BlockState st = e.getState();
        if (!isWood(st)) return;
        List<ItemStack> out = new ArrayList<>();
        Quaterniond q = new Quaterniond();
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            pile.air();
            float all = total(pile.pieces());
            if (pile.tied() && !heavy(all)) out.add(WoodBundleItem.of(pile));
            else {
                for (WoodPiece w : pile.pieces()) out.add(stackOf(w.bare()));       // земля й рослини випадуть самі
                if (pile.strings() > 0) out.add(new ItemStack(Items.STRING, pile.strings()));
            }
        } else if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity cut) {
            out.add(stackOf(cut.rest()));                                          // зруб лишається на зламаному пні й на недорубаній колоді (Fij, 25.12)
            q = grain(cut.axis());
        } else {
            out.add(WoodWeight.wet(new ItemStack(st.getBlock()), WetLogs.take(level, pos)));
            if (st.hasProperty(RotatedPillarBlock.AXIS)) q = grain(st.getValue(RotatedPillarBlock.AXIS));
        }
        e.setCanceled(true);
        level.levelEvent(p, 2001, pos, Block.getId(st));
        level.removeBlock(pos, false);
        p.getMainHandItem().mineBlock(level, st, pos, p);
        p.causeFoodExhaustion(0.005F);
        for (ItemStack s : out) {
            if (heavy(fraction(s))) spill(level, p, pos, s, q);
            else Block.popResource(level, pos, s);
        }
    }

    /** Поворот колоди, що стоїть, до волокон уздовж осі */
    private static Quaterniond grain(Direction.Axis a) {
        return a == Direction.Axis.X ? new Quaterniond().rotateZ(-Math.PI / 2) : a == Direction.Axis.Z ? new Quaterniond().rotateX(Math.PI / 2) : new Quaterniond();
    }

    /** Важке зі зламаного блока — тілом у вільне сусіднє місце, найближче до гравця (не в самого гравця); немає — на місці */
    private static void spill(ServerLevel level, Player p, BlockPos pos, ItemStack s, Quaterniond q) {
        List<Vector3d> at = new ArrayList<>();
        AABB me = p.getBoundingBox();
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (level.getBlockState(n).getCollisionShape(level, n).isEmpty() && !new AABB(n).intersects(me)) at.add(new Vector3d(n.getX() + 0.5, n.getY() + 0.5, n.getZ() + 0.5));
        }
        at.sort(Comparator.comparingDouble(c -> p.getEyePosition().distanceToSqr(c.x, c.y, c.z)));
        at.add(new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        spawn(level, body(level, s), q, at, new Vector3d());
    }

    // ---------- поки несе — руки зайняті ----------

    /** Двері й хвіртки відчиняє й з дровами (плечем) */
    public static boolean opens(BlockState s) {
        return s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!busy(e.getEntity())) return;
        if (opens(e.getLevel().getBlockState(e.getPos())) && !e.getEntity().isShiftKeyDown()) {
            e.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
            return;
        }
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.FAIL);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseItem(PlayerInteractEvent.RightClickItem e) {
        if (busy(e.getEntity())) { e.setCanceled(true); e.setCancellationResult(InteractionResult.FAIL); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseEntity(PlayerInteractEvent.EntityInteract e) {
        if (busy(e.getEntity())) { e.setCanceled(true); e.setCancellationResult(InteractionResult.FAIL); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseEntityAt(PlayerInteractEvent.EntityInteractSpecific e) {
        if (busy(e.getEntity())) { e.setCanceled(true); e.setCancellationResult(InteractionResult.FAIL); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitBlock(PlayerInteractEvent.LeftClickBlock e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitEntity(AttackEntityEvent e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    // ---------- ударили, загинув, зайшов ----------

    /** Удар, стріла, вибух, падіння — випускає (не від голоду чи отрути) */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || e.getAmount() <= 0 || !busy(p)) return;
        var src = e.getSource();
        if (src.getEntity() != null || src.getDirectEntity() != null || src.is(DamageTypeTags.IS_FALL) || src.is(DamageTypeTags.IS_EXPLOSION)) drop(p);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) drop(p);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) refresh(p);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) refresh(p);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone e) {                  // повернувся з Краю — новий гравець, колода та сама
        if (!e.isWasDeath() && e.getOriginal().getPersistentData().contains(KEY))
            e.getEntity().getPersistentData().put(KEY, e.getOriginal().getPersistentData().getCompound(KEY).copy());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) refresh(p);
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking e) {
        if (e.getTarget() instanceof ServerPlayer t && e.getEntity() instanceof ServerPlayer to)       // і порожні руки: міг покласти, поки його не було видно
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> to), new CarryPacket.State(t.getId(), held(t)));
    }
}
