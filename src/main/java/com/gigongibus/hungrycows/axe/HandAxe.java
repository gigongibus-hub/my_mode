package com.gigongibus.hungrycows.axe;

import com.gigongibus.hungrycows.BloodPaperRecipe;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.pumice.Pumice;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * СОКИРА СВОЇМИ РУКАМИ (план Fij, 26.12): вирубати з дерева тонкий держак (1 × 1 × 13 пікс. уздовж волокон) → за бажання
 * прошліфувати пемзою з чотирьох боків (пемза в одній руці, держак у другій, присісти → `client/SandingScreen`) →
 * з'єднати з рубилом (`AxeRecipe`). Непрошліфований держак часом заганяє скалки: −½ серця. Витягати скалки — «на потім» (Fij).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class HandAxe {
    private HandAxe() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int HANDLE_THICK = 1, HANDLE_LONG = 13;   // держак: товщина й довжина (пікс.)
    public static final int STROKES = 6;                  // скільки разів провести пемзою вгору-вниз по одному боку
    public static final int PASS_EVERY = 2;               // один рух (угору чи вниз) — не швидше, ніж за стільки тіків
    public static final float SPLINTER_CHANCE = 0.05F;    // зовсім шорсткий держак: скалка з шансом 5% за удар чи зламаний блок (прошліфовано ½ боків — удвічі рідше)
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

    /** Котрий бік держака шліфувати далі; null — усі гладкі */
    public static Direction nextSide(ItemStack s) {
        WoodPiece p = WoodPieceItem.piece(s).canonical();
        for (Direction d : SIDES) if (!p.isSanded(d)) return d;
        return null;
    }

    /** У котрій руці держак, коли в другій — пемза (шматок чи блок, будь-яка); null — чогось бракує */
    public static InteractionHand handleHand(Player p) {
        if (Pumice.is(p.getMainHandItem()) && isHandle(p.getOffhandItem())) return InteractionHand.OFF_HAND;
        if (Pumice.is(p.getOffhandItem()) && isHandle(p.getMainHandItem())) return InteractionHand.MAIN_HAND;
        return null;
    }

    /** Чи може зараз шліфувати: в одній руці пемза, у другій — шорсткий держак */
    public static boolean canSand(Player p) {
        InteractionHand h = handleHand(p);
        return h != null && nextSide(p.getItemInHand(h)) != null;
    }

    // ---------- шліфування ----------

    private static final class Work {
        int passes;
        long last;
    }

    private static final Map<UUID, Work> WORK = new HashMap<>();

    /** Почав шліфувати (сервер): у руці лишається один держак, решта стосу — в інвентар */
    public static void start(Player p) {
        if (!canSand(p)) return;
        single(p);
        WORK.put(p.getUUID(), new Work());
    }

    /** У руці лишити один держак (решту — у вільну клітинку, а не `add`: той доклав би її назад у руку) */
    private static void single(Player p) {
        InteractionHand hand = handleHand(p);
        ItemStack all = p.getItemInHand(hand);
        if (all.getCount() > 1) {
            ItemStack one = all.split(1);
            p.setItemInHand(hand, one);
            int free = p.getInventory().getFreeSlot();
            if (free >= 0) p.getInventory().setItem(free, all); else p.drop(all, false);
        }
    }

    /** Провів пемзою вгору чи вниз; true — цей бік уже гладкий */
    public static boolean pass(Player p) {
        Work w = WORK.get(p.getUUID());
        if (w == null || !canSand(p) || !(p.level() instanceof ServerLevel level)) return false;
        long now = level.getGameTime();
        if (now - w.last < PASS_EVERY) return false;
        w.last = now;
        single(p);
        InteractionHand hand = handleHand(p);
        ItemStack s = p.getItemInHand(hand);
        WoodPiece piece = WoodPieceItem.piece(s).canonical();
        Vec3 look = p.getLookAngle(), at = p.getEyePosition().add(look.scale(0.7)).add(0, -0.3, 0);
        level.playSound(p, p.blockPosition(), SoundEvents.BRUSH_GENERIC, SoundSource.PLAYERS, 0.5F, 1.2F + level.random.nextFloat() * 0.3F);
        Felling.sawdust(level, piece.wood, at, look.scale(0.15), 0);
        if (++w.passes < 2 * STROKES) return false;
        w.passes = 0;
        piece.sand(nextSide(s));
        ItemStack out = WoodPieceItem.of(piece);
        p.setItemInHand(hand, out);
        return true;
    }

    public static void stop(Player p) {
        WORK.remove(p.getUUID());
    }

    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent e) {
        stop(e.getEntity());
    }

    /** Гравець → сервер: почав / провів пемзою / перестав */
    public record Packet(byte what) {
        public static void encode(Packet m, FriendlyByteBuf b) { b.writeByte(m.what); }
        public static Packet decode(FriendlyByteBuf b) { return new Packet(b.readByte()); }
        public static void handle(Packet m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p == null) return;
                if (m.what == PASS) { HandAxe.pass(p); return; }
                if (m.what == START) {
                    if (!canSand(p) || p.isSpectator()) return;
                    start(p);
                    PlayerAnimPacket.sendOthers(p, PlayerAnimPacket.Play.of(p.getId(), PlayerAnim.SAND));
                    return;
                }
                stop(p);
                PlayerAnimPacket.sendOthers(p, PlayerAnimPacket.Play.of(p.getId(), PlayerAnim.NONE));
            });
            ctx.get().setPacketHandled(true);
        }
    }

    public static final byte START = 0, PASS = 1, STOP = 2;

    public static void send(byte what) {
        ModNetwork.CHANNEL.sendToServer(new Packet(what));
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
    public static void splinter(Player p) {
        if (!p.level().isClientSide && !p.getAbilities().instabuild && unlucky(p)) 
            p.hurt(splinterSource(p.level()), SPLINTER_DAMAGE);
    }

    public static DamageSource splinterSource(net.minecraft.world.level.Level level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SPLINTER));
    }

    /** Кубик на скалку: що більше шорстких боків, то частіше */
    public static boolean unlucky(Player p) {
        return p.getRandom().nextFloat() < SPLINTER_CHANCE * rough(p.getMainHandItem()) / SIDES.length;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (!e.isCanceled() && e.getState().getDestroySpeed(e.getLevel(), e.getPos()) > 0) splinter(e.getPlayer());
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent e) {
        if (rough(e.getItemStack()) > 0)
            e.getToolTip().add(Component.translatable("item.hungrycows.rough_handle").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
