package com.gigongibus.hungrycows.chop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Шматок колоди в руці (Fij): ПКМ по землі — покласти лежачи вздовж погляду (присівши — стоячи), ПКМ по купі — докласти, якщо влазить.
 * Назва за розміром: колода, половинка, четвертинка, поліно, скіпка. Ціла колода темного дуба теж такий предмет, коли її забрати з купи.
 */
public class WoodPieceItem extends Item {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float[] SIZE_FROM = { 0.9F, 0.4F, 0.2F, 0.09F };   // частка колоди: ціла / половинка / четвертинка / поліно / скіпка
    public static final int NORMALIZE_EVERY = 40;        // раз на стільки тіків старі шматки в інвентарі — до єдиного вигляду
    public static final String[] SIZE_KEYS = { "log", "half", "quarter", "billet", "splinter" };

    public WoodPieceItem(Properties p) {
        super(p);
    }

    /** Об'ємний у руці, інвентарі й на землі (Fij, 23.12) */
    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> c) {
        c.accept(com.gigongibus.hungrycows.client.WoodItemRenderer.EXTENSION);
    }

    /** 0 ціла … 4 скіпка */
    public static int sizeClass(float fraction) {
        for (int i = 0; i < SIZE_FROM.length; i++) if (fraction >= SIZE_FROM[i]) return i;
        return SIZE_FROM.length;
    }

    public static ItemStack of(WoodPiece p) {
        ItemStack s = new ItemStack(Chopping.WOOD_PIECE.get());
        s.getOrCreateTag().put("Piece", p.canonical().save());
        return s;
    }

    /** Шматок, що зверху стосу (його й кладеш) */
    public static WoodPiece piece(ItemStack s) {
        WoodPiece p = base(s);
        if (s.getTag() == null || !s.getTag().contains("Looks") || s.getCount() < 1) return p;
        int[] l = looks(s);
        return p.withLook(l[l.length - 1]);
    }

    private static WoodPiece base(ItemStack s) {
        CompoundTag t = s.getTag();
        if (t != null && t.contains("Piece")) return WoodPiece.load(t.getCompound("Piece"));
        return WoodPiece.whole(Direction.Axis.Y, true, false);
    }

    // ---------- стос (Fij, 23.12): складається за розміром, але кожен шматок пам'ятає СВОЮ кору ----------
    // «Looks» — вигляд кожного шматка стосу, верхній — останній. Немає — усі однакові, як «Piece».

    /** Складаються разом: той самий розмір і дерево (кора може бути різна) */
    public static boolean stacks(ItemStack a, ItemStack b) {
        return a.getItem() instanceof WoodPieceItem && b.getItem() instanceof WoodPieceItem && base(a).canonical().stacksWith(base(b).canonical());
    }

    private static int[] looks(ItemStack s) {
        return looks(s, s.getCount());
    }

    /** Вигляди n шматків за записом стосу: записано більше — перші n; менше — бракує тих, де кори найменше (нова кора не з'являється) */
    private static int[] looks(ItemStack s, int n) {
        int[] l = s.getTag() == null ? new int[0] : s.getTag().getIntArray("Looks");
        if (l.length == 0) l = new int[]{ base(s).look() };
        if (l.length == n) return l;
        if (l.length > n) return java.util.Arrays.copyOf(l, n);
        int least = l[0];
        for (int v : l) if (WoodPiece.barkSides(v) < WoodPiece.barkSides(least)) least = v;
        int[] out = new int[n];
        java.util.Arrays.fill(out, 0, n - l.length, least);
        System.arraycopy(l, 0, out, n - l.length, l.length);
        return out;
    }

    private static void setLooks(ItemStack s, int[] l) {
        if (s.isEmpty() || l.length == 0) return;
        s.getOrCreateTag().put("Piece", base(s).withLook(l[l.length - 1]).save());
        if (java.util.Arrays.stream(l).distinct().count() < 2) s.getTag().remove("Looks");
        else s.getTag().putIntArray("Looks", l);
    }

    /** До стосу into вже додали moved штук зі стосу from (from ще цілий) — додати їхні вигляди */
    public static void absorbed(ItemStack into, ItemStack from, int fromCount, int moved) {
        if (moved <= 0) return;
        int had = into.getCount() - moved;
        int[] a = had > 0 ? looks(into, had) : new int[0], b = looks(from, fromCount), l = java.util.Arrays.copyOf(a, had + moved);
        System.arraycopy(b, b.length - moved, l, had, moved);
        setLooks(into, l);
    }

    /** Перекласти до max штук з from в into; скільки переклало */
    public static int merge(ItemStack into, ItemStack from, int max, int limit) {
        int n = Math.min(Math.min(max, from.getCount()), Math.min(limit, into.getMaxStackSize()) - into.getCount());
        if (n <= 0 || !stacks(into, from)) return 0;
        int was = from.getCount();
        into.grow(n);
        absorbed(into, from, was, n);
        int[] rest = java.util.Arrays.copyOf(looks(from, was), was - n);
        from.shrink(n);
        setLooks(from, rest);
        return n;
    }

    /** Стос поділили (забрали половину, викинули один): забрані — верхні */
    public static void splitOff(ItemStack left, ItemStack taken) {
        int[] all = looks(taken, left.getCount() + taken.getCount());
        setLooks(taken, java.util.Arrays.copyOfRange(all, left.getCount(), all.length));
        setLooks(left, java.util.Arrays.copyOf(all, left.getCount()));
    }

    /** Клацнув стосом по стосу в інвентарі: ЛКМ — усе, ПКМ — один */
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack me, ItemStack carried, net.minecraft.world.inventory.Slot slot,
                                            net.minecraft.world.inventory.ClickAction action, net.minecraft.world.entity.player.Player player,
                                            net.minecraft.world.entity.SlotAccess access) {
        if (!slot.allowModification(player) || !slot.mayPlace(carried)) return false;
        if (merge(me, carried, action == net.minecraft.world.inventory.ClickAction.PRIMARY ? carried.getCount() : 1, slot.getMaxStackSize(me)) == 0) return false;
        slot.setChanged();
        return true;
    }

    /** Старі шматки в інвентарі — до єдиного повороту; кількість змінилась повз нас — запис виглядів під неї */
    @Override
    public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity holder, int slot, boolean selected) {
        if (level.isClientSide || holder.tickCount % NORMALIZE_EVERY != 0 || !stack.hasTag() || !stack.getTag().contains("Piece")) return;
        int[] l = stack.getTag().getIntArray("Looks");
        if (l.length > 0) {
            if (l.length != stack.getCount()) setLooks(stack, looks(stack));
            return;
        }
        CompoundTag now = base(stack).canonical().save();
        if (!now.equals(stack.getTag().getCompound("Piece"))) stack.getTag().put("Piece", now);
    }

    @Override
    public Component getName(ItemStack stack) {
        WoodPiece p = piece(stack);
        String key = "item.hungrycows.wood_piece." + SIZE_KEYS[sizeClass(p.fraction())];
        // ціла колода — з назвою дерева (дубова / темного дуба); менші шматки — однаково
        return Component.translatable(sizeClass(p.fraction()) == 0 && !WoodPiece.DARK_OAK.equals(p.wood) ? key + "." + p.wood : key);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos clicked = ctx.getClickedPos();
        // Fij (23.12): кладеться лежачи — уздовж погляду; присівши — стоячи, волокна вгору
        boolean lying = ctx.getPlayer() == null || !ctx.getPlayer().isShiftKeyDown();
        WoodPiece p = piece(ctx.getItemInHand());
        Direction.Axis along = ctx.getPlayer() == null ? Direction.Axis.X : ctx.getPlayer().getDirection().getAxis();
        if (level.getBlockEntity(clicked) instanceof WoodPileBlockEntity pile) {
            if (level.isClientSide) return InteractionResult.SUCCESS;
            double tx = (ctx.getClickLocation().x - clicked.getX()) * 16, tz = (ctx.getClickLocation().z - clicked.getZ()) * 16;
            if (!pile.add(p, lying, tx, tz, along)) return InteractionResult.FAIL;
            done(ctx, clicked);
            return InteractionResult.CONSUME;
        }
        BlockPos at = clicked.relative(ctx.getClickedFace());
        if (!level.getBlockState(at).canBeReplaced() || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP))
            return InteractionResult.FAIL;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        level.setBlock(at, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        double tx = (ctx.getClickLocation().x - at.getX()) * 16, tz = (ctx.getClickLocation().z - at.getZ()) * 16;
        if (!(level.getBlockEntity(at) instanceof WoodPileBlockEntity pile) || !pile.add(p, lying, tx, tz, along)) {
            level.removeBlock(at, false);
            return InteractionResult.FAIL;
        }
        done(ctx, at);
        return InteractionResult.CONSUME;
    }

    private static void done(UseOnContext ctx, BlockPos pos) {
        ctx.getLevel().playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1F, 0.9F);
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().split(1);
    }
}
