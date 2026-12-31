package com.gigongibus.hungrycows.axe;

import com.gigongibus.hungrycows.BloodPaperRecipe;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import com.gigongibus.hungrycows.anim.SandPose;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.pumice.Pumice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.RegistryObject;
import org.joml.Matrix3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * СОКИРА СВОЇМИ РУКАМИ (план Fij, 26.12): вирубати з дерева тонкий держак (1 × 1 × 13 пікс. уздовж волокон) → за бажання
 * прошліфувати пемзою з чотирьох боків (держак покласти на блок, ПКМ по ньому пемзою → `client/SandingScreen`) →
 * з'єднати з рубилом (`AxeRecipe`). Непрошліфований держак часом заганяє скалки: −½ серця, і скалку треба витягти (`Splinter`).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class HandAxe {
    private HandAxe() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int HANDLE_THICK = 1, HANDLE_LONG = 13;   // держак: товщина й довжина (пікс.)
    public static final double REACH = 6;                 // блоків до держака
    public static final double AIM_NEAR = 0.25;           // держак тонкий: досить навестись ближче 4 пікс. до нього
    public static final double AIM_NEAR_PIECE = 0.5;      // …а зі ШМАТКОМ пемзи — ближче пів блока (його однаково нікуди не поставиш)
    public static final int STROKES = 6;                  // скільки разів провести пемзою вгору-вниз по одному боку
    public static final int PASS_EVERY = 2;               // один рух (угору чи вниз) — не швидше, ніж за стільки тіків
    public static final float SPLINTER_CHANCE = 0.5F;     // ТЕСТОВЕ (Fij, 27.12: подивитись анімацію) — повернути 0.05F! Зовсім шорсткий держак: скалка з таким шансом за удар чи зламаний блок (прошліфовано ½ боків — удвічі рідше)
    public static final float SPLINTER_DAMAGE = 1F;       // −½ серця
    public static final Direction[] SIDES = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST };   // боки держака, що стоїть
    private static final String ROUGH = "HcRough";        // у сокири: скільки боків держака лишились шорсткими

    /** Рубило (Fij; текстура Fij) */
    public static final RegistryObject<Item> HEAD = HungryCowsMod.ITEMS.register("axe_head", () -> new Item(new Item.Properties()));
    public static final RegistryObject<RecipeSerializer<AxeRecipe>> RECIPE =
            BloodPaperRecipe.SERIALIZERS.register("hand_axe", () -> new SimpleCraftingRecipeSerializer<>(AxeRecipe::new));
    public static final ResourceKey<DamageType> SPLINTER = ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(HungryCowsMod.MODID, "splinter"));

    public static void init() {
    }

    // ---------- держак ----------

    public static boolean isHandle(WoodPiece p) {
        return p.carve == null && p.size(p.grain) == HANDLE_LONG && p.volume() == HANDLE_LONG * HANDLE_THICK * HANDLE_THICK
                && p.sx <= HANDLE_LONG && p.sy <= HANDLE_LONG && p.sz <= HANDLE_LONG;
    }

    public static boolean isHandle(ItemStack s) {
        return s.getItem() instanceof WoodPieceItem && isHandle(WoodPieceItem.piece(s));
    }

    /** Котрий бік держака, що стоїть, шліфувати далі; null — усі гладкі */
    public static Direction nextSide(WoodPiece upright) {
        for (Direction d : SIDES) if (!upright.isSanded(d)) return d;
        return null;
    }

    /** Держак, який ще є що шліфувати */
    public static boolean isRough(WoodPiece p) {
        return isHandle(p) && p.sandedSides() < SIDES.length;
    }

    /** Пемза в руці (шматок чи блок, будь-яка): спершу права рука, тоді ліва; null — немає */
    public static ItemStack pumice(Player p) {
        return Pumice.is(p.getMainHandItem()) ? p.getMainHandItem() : Pumice.is(p.getOffhandItem()) ? p.getOffhandItem() : null;
    }

    /** Шорсткий держак, що лежить у купі pos під номером index; null — його там немає */
    public static WoodPiece placed(Level level, BlockPos pos, int index) {
        WoodPiece w = handleAt(level, pos, index);
        return w != null && isRough(w) ? w : null;
    }

    public static WoodPiece handleAt(Level level, BlockPos pos, int index) {
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be) || be.strings() > 0 || index < 0 || index >= be.pieces().size()) return null;
        WoodPiece w = be.pieces().get(index);
        return isHandle(w) ? w : null;
    }

    /**
     * Шматок біля точки, куди навівся гравець (держак завтовшки в піксель — влучити важко): {клітинка x, y, z, номер у купі} або null.
     * near — не далі стількох блоків; ok — які шматки годяться.
     */
    public static int[] find(Level level, Vec3 at, double near, Predicate<WoodPiece> ok) {
        int[] best = null;
        double d = near * near;
        for (BlockPos b : BlockPos.betweenClosed(BlockPos.containing(at.x - near, at.y - near, at.z - near), BlockPos.containing(at.x + near, at.y + near, at.z + near))) {
            if (!(level.getBlockEntity(b) instanceof WoodPileBlockEntity be) || be.strings() > 0) continue;
            for (int i = 0; i < be.pieces().size(); i++) {
                WoodPiece w = be.pieces().get(i);
                if (!ok.test(w)) continue;
                double r = new AABB(w.x / 16.0, w.y / 16.0, w.z / 16.0, (w.x + w.sx) / 16.0, (w.y + w.sy) / 16.0, (w.z + w.sz) / 16.0).move(b).distanceToSqr(at);
                if (r <= d) { d = r; best = new int[]{ b.getX(), b.getY(), b.getZ(), i }; }
            }
        }
        return best;
    }

    // ---------- шліфування ----------

    private static final class Work {
        BlockPos pos;
        int index, passes;
        boolean smooth;                                   // дошліфував усі боки
        long last;
    }

    private static final Map<UUID, Work> WORK = new HashMap<>();

    /** Як високо над ступнями гравця лежить держак (бл.) */
    public static double height(Player p, BlockPos pos, int index) {
        WoodPiece w = handleAt(p.level(), pos, index);
        return pos.getY() + (w == null ? 0 : w.y / 16.0) - p.getY();
    }

    /** Держак на землі — гравець сідає й втикає його; на блоці — шліфує стоячи (Fij, 26.12) */
    public static PlayerAnim kind(Player p, BlockPos pos, int index) {
        return height(p, pos, index) < SandPose.LOW ? PlayerAnim.SAND_SIT : PlayerAnim.SAND;
    }

    /** Почав шліфувати держак, що лежить (сервер) */
    public static boolean start(Player p, BlockPos pos, int index) {
        if (p.isSpectator() || pumice(p) == null || !p.mayBuild() || p.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > REACH * REACH || placed(p.level(), pos, index) == null) return false;
        Work w = new Work();
        w.pos = pos.immutable();
        w.index = index;
        WORK.put(p.getUUID(), w);
        return true;
    }

    /** Провів пемзою вгору чи вниз; true — цей бік уже гладкий */
    public static boolean pass(Player p) {
        Work w = WORK.get(p.getUUID());
        if (w == null || !(p.level() instanceof ServerLevel level) || pumice(p) == null || p.getEyePosition().distanceToSqr(Vec3.atCenterOf(w.pos)) > REACH * REACH) return false;
        WoodPiece piece = placed(level, w.pos, w.index);
        if (piece == null) return false;
        long now = level.getGameTime();
        if (now - w.last < PASS_EVERY) return false;
        w.last = now;
        WoodPileBlockEntity be = (WoodPileBlockEntity) level.getBlockEntity(w.pos);
        // цей бік уже гладкий — перекотити держак на наступний
        if (piece.isSanded(front(piece))) {
            piece = rolled(piece);
            be.pieces().set(w.index, piece);
            be.changed();
        }
        level.playSound(p, w.pos, SoundEvents.BRUSH_GENERIC, SoundSource.PLAYERS, 0.5F, 1.2F + level.random.nextFloat() * 0.3F);
        if (++w.passes < 2 * STROKES) return false;
        w.passes = 0;
        piece.sand(front(piece));
        w.smooth = !isRough(piece);
        be.changed();
        return true;
    }

    /** Бік, який треться: у держака, що лежить, — верхній */
    private static Direction front(WoodPiece p) {
        return p.grain == Direction.Axis.Y ? Direction.NORTH : Direction.UP;
    }

    /** Перекотити на місці, поки шорсткий бік не опиниться спереду (зверху) */
    private static WoodPiece rolled(WoodPiece p) {
        Matrix3d turn = new Matrix3d();
        switch (p.grain) { case X -> turn.rotationX(Math.PI / 2); case Y -> turn.rotationY(Math.PI / 2); default -> turn.rotationZ(Math.PI / 2); }
        for (int i = 0; i < SIDES.length && p.isSanded(front(p)); i++) {
            WoodPiece r = p.rotated(turn);
            r.x = p.x;
            r.y = p.y;
            r.z = p.z;
            p = r;
        }
        return p;
    }

    public static void stop(Player p) {
        WORK.remove(p.getUUID());
    }

    /** Закінчив: прошліфований з усіх боків держак — одразу в інвентар (Fij, 26.12), недошліфований лишається, де лежав */
    public static void finish(Player p) {
        Work w = WORK.remove(p.getUUID());
        if (w == null || !w.smooth || p.getEyePosition().distanceToSqr(Vec3.atCenterOf(w.pos)) > REACH * REACH) return;
        WoodPiece piece = handleAt(p.level(), w.pos, w.index);
        if (piece != null && !isRough(piece)) ((WoodPileBlockEntity) p.level().getBlockEntity(w.pos)).give(p, w.index);
    }

    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent e) {
        stop(e.getEntity());
    }

    /**
     * Гравець → сервер: почав (pos, index — держак у купі) / провів пемзою / перестав / вирівняй держак, що лежить косо фізичним
     * тілом (index — його номер), — ляже купою, тоді можна шліфувати
     */
    public record Packet(byte what, BlockPos pos, int index) {
        public static void encode(Packet m, FriendlyByteBuf b) { b.writeByte(m.what); b.writeBlockPos(m.pos); b.writeVarInt(m.index); }
        public static Packet decode(FriendlyByteBuf b) { return new Packet(b.readByte(), b.readBlockPos(), b.readVarInt()); }
        public static void handle(Packet m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p == null) return;
                switch (m.what) {
                    case PASS -> HandAxe.pass(p);
                    case START -> {
                        if (start(p, m.pos, m.index)) PlayerAnimPacket.sendOthers(p, new PlayerAnimPacket.Play(p.getId(),
                                kind(p, m.pos, m.index), m.index, m.pos.getX(), m.pos.getY(), m.pos.getZ(), 0));
                    }
                    case LAY -> lay(p, p.level().getEntity(m.index));
                    default -> {
                        finish(p);
                        PlayerAnimPacket.sendOthers(p, PlayerAnimPacket.Play.of(p.getId(), PlayerAnim.NONE));
                    }
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** Держак, що лежить фізичним тілом: сам шматок; null — це не він */
    public static WoodPiece loose(Entity e) {
        if (!(e instanceof WoodBodyEntity b) || !b.isPiece() || b.isRemoved() || b.left() || b.holderId() >= 0) return null;
        for (Part q : b.body.parts) if (!q.gone && q.kind == Part.PIECE) return isHandle(q.piece) ? q.piece : null;
        return null;
    }

    public static void lay(Player p, Entity e) {
        if (pumice(p) != null && loose(e) != null && p.distanceToSqr(e) < REACH * REACH) ((WoodBodyEntity) e).toBlocks();
    }

    public static final byte START = 0, PASS = 1, STOP = 2, LAY = 3;

    public static void send(byte what, BlockPos pos, int index) {
        ModNetwork.CHANNEL.sendToServer(new Packet(what, pos, index));
    }

    // ---------- сокира ----------

    /** Готова сокира: залізна; держак з шорсткими боками вона пам'ятає */
    public static ItemStack make(ItemStack handle) {
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        int rough = SIDES.length - WoodPieceItem.piece(handle).sandedSides();
        if (rough > 0) axe.getOrCreateTag().putInt(ROUGH, rough);
        return axe;
    }

    public static int rough(ItemStack axe) {
        return axe.getTag() == null ? 0 : axe.getTag().getInt(ROUGH);
    }

    /** Ударив чи щось зламав сокирою: шорсткий держак часом заганяє скалку */
    public static void splinter(Player p) { splinter(p, com.gigongibus.hungrycows.chop.Chopping.axe(p)); }

    private static void splinter(Player p, net.minecraft.world.item.ItemStack tool) {
        if (p.level().isClientSide || p.getAbilities().instabuild || !(tool.getItem() instanceof net.minecraft.world.item.AxeItem)) return;
        if (Splinter.has(p)) Splinter.show(p);              // стару ще не витягнув — нагадати про неї
        else if (unlucky(p, tool)) sting(p);
    }

    /** Загнав скалку: −½ серця, і палець перед очима — витягти її (`client/SplinterScreen`) */
    public static void sting(Player p) {
        p.hurt(splinterSource(p.level()), SPLINTER_DAMAGE);
        if (p.isAlive()) Splinter.show(p);
    }

    public static DamageSource splinterSource(net.minecraft.world.level.Level level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SPLINTER));
    }

    /** Кубик на скалку: що більше шорстких боків, то частіше */
    public static boolean unlucky(Player p) { return unlucky(p, p.getMainHandItem()); }

    private static boolean unlucky(Player p, net.minecraft.world.item.ItemStack tool) {
        return p.getRandom().nextFloat() < SPLINTER_CHANCE * rough(tool) / SIDES.length;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (!e.isCanceled() && e.getState().getDestroySpeed(e.getLevel(), e.getPos()) > 0) splinter(e.getPlayer(), e.getPlayer().getMainHandItem());
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent e) {
        int strong = com.gigongibus.hungrycows.fell.Felling.strength(e.getItemStack());
        if (strong > 1) e.getToolTip().add(net.minecraft.network.chat.Component.literal("Сила: " + strong + " / 100").withStyle(net.minecraft.ChatFormatting.GRAY));
        if (rough(e.getItemStack()) > 0)
            e.getToolTip().add(Component.translatable("item.hungrycows.rough_handle").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
