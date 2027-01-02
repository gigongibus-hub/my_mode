package com.gigongibus.hungrycows.mixin;

import com.gigongibus.hungrycows.chop.WoodPieceItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Шматки дерева складаються за розміром, а не за корою (Fij, 23.12); кожен у стосі пам'ятає свою (`WoodPieceItem`) */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    @Inject(method = "isSameItemSameTags", at = @At("HEAD"), cancellable = true)
    private static void hungrycows$sameSize(ItemStack a, ItemStack b, CallbackInfoReturnable<Boolean> cir) {
        if (a.getItem() instanceof WoodPieceItem && b.getItem() instanceof WoodPieceItem) cir.setReturnValue(WoodPieceItem.stacks(a, b));
    }

    @Inject(method = "split", at = @At("RETURN"))
    private void hungrycows$split(int n, CallbackInfoReturnable<ItemStack> cir) {
        ItemStack taken = cir.getReturnValue();
        if (taken.getItem() instanceof WoodPieceItem) WoodPieceItem.splitOff((ItemStack) (Object) this, taken);
    }
}
