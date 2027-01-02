package com.gigongibus.hungrycows.mixin;

import com.gigongibus.hungrycows.chop.WoodPieceItem;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Підібрав шматок дерева — у стос додається і його кора */
@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Inject(method = "addResource(ILnet/minecraft/world/item/ItemStack;)I", at = @At("RETURN"))
    private void hungrycows$add(int slot, ItemStack from, CallbackInfoReturnable<Integer> cir) {
        if (from.getItem() instanceof WoodPieceItem)
            WoodPieceItem.absorbed(((Inventory) (Object) this).getItem(slot), from, from.getCount(), from.getCount() - cir.getReturnValue());
    }
}
