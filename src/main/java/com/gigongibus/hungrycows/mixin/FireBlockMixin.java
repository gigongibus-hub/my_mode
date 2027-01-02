package com.gigongibus.hungrycows.mixin;

import com.gigongibus.hungrycows.phys.Burning;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Вогонь гри спалив колоду в дереві, що стоїть, — верх падає, а не висить (Fij, 1.01). Метод дописує Forge, тож назва без перекладу */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    @Inject(method = "tryCatchFire", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/level/block/state/BlockState;onCaughtFire(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/entity/LivingEntity;)V"))
    private void hungrycows$logBurnt(Level level, BlockPos pos, int chance, RandomSource r, int age, Direction face, CallbackInfo ci) {
        Burning.logBurnt(level, pos, level.getBlockState(pos));
    }
}
