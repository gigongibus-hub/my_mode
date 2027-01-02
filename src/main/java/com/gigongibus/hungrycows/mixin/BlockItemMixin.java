package com.gigongibus.hungrycows.mixin;

import com.gigongibus.hungrycows.phys.BodyBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** У фізичне дерево й крізь нього блоки не ставляться (Fij, 25.12) */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
    @Inject(method = "canPlace", at = @At("RETURN"), cancellable = true)
    private void hungrycows$notInWood(BlockPlaceContext ctx, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && BodyBlocks.blocked(ctx, state)) cir.setReturnValue(false);
    }
}
