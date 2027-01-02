package com.gigongibus.hungrycows.mixin;

import com.gigongibus.hungrycows.chop.WoodPieceItem;
import net.minecraft.core.NonNullList;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shift + клац: шматки дерева докладаються до стосів того самого розміру разом зі своєю корою */
@Mixin(AbstractContainerMenu.class)
public abstract class ContainerMenuMixin {
    @Inject(method = "moveItemStackTo", at = @At("HEAD"), cancellable = true)
    private void hungrycows$move(ItemStack from, int start, int end, boolean reverse, CallbackInfoReturnable<Boolean> cir) {
        if (!(from.getItem() instanceof WoodPieceItem)) return;
        NonNullList<Slot> slots = ((AbstractContainerMenu) (Object) this).slots;
        for (int k = start; k < end && !from.isEmpty(); k++) {
            Slot s = slots.get(reverse ? end - 1 - (k - start) : k);
            if (s.hasItem() && s.getItem() != from && WoodPieceItem.merge(s.getItem(), from, from.getCount(), s.getMaxStackSize()) > 0) s.setChanged();
        }
        if (from.isEmpty()) cir.setReturnValue(true);
    }
}
