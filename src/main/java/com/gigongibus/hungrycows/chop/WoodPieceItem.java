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
        s.getOrCreateTag().put("Piece", p.canonical().save());   // однаковий розмір — однаковий запис, щоб складались у стос
        return s;
    }

    public static WoodPiece piece(ItemStack s) {
        CompoundTag t = s.getTag();
        if (t != null && t.contains("Piece")) return WoodPiece.load(t.getCompound("Piece"));
        return WoodPiece.whole(Direction.Axis.Y, true, false);
    }

    /** Шматки, що вже лежать в інвентарі зі старим записом, — теж до єдиного вигляду */
    @Override
    public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity holder, int slot, boolean selected) {
        if (level.isClientSide || holder.tickCount % NORMALIZE_EVERY != 0 || !stack.hasTag() || !stack.getTag().contains("Piece")) return;
        CompoundTag now = piece(stack).canonical().save();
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
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().shrink(1);
    }
}
