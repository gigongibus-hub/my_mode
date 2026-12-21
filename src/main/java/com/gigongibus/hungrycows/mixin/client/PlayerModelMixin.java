package com.gigongibus.hungrycows.mixin.client;

import com.gigongibus.hungrycows.client.PlayerAnims;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Анімації гравця (Fij, 21.12): після звичайної пози гри — поза анімації доїння / рубання (`PlayerAnims`) */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void hungrycows$anim(LivingEntity entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch, CallbackInfo ci) {
        PlayerModel<?> self = (PlayerModel<?>) (Object) this;
        if (!PlayerAnims.debugApply(self, entity)) PlayerAnims.apply(self, entity, limbSwingAmount);
    }
}
