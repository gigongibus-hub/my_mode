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
    // Гра щокадру сама ставить позу, але НЕ всі зсуви (тулуб x/z, голова x/z, нахил тулуба вбік) — наша анімація їх міняла, і
    // модель (одна на всю гру) так і лишалась зігнутою після рубання (Fij, 23.12: навіть після смерті й виходу). Тож перед
    // кожним кадром — усі частини в початкове положення.
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void hungrycows$reset(LivingEntity entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch, CallbackInfo ci) {
        PlayerAnims.resetPose((PlayerModel<?>) (Object) this);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void hungrycows$anim(LivingEntity entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch, CallbackInfo ci) {
        PlayerModel<?> self = (PlayerModel<?>) (Object) this;
        if (PlayerAnims.stretchHand(self)) return;
        if (!PlayerAnims.debugApply(self, entity)) PlayerAnims.apply(self, entity, limbSwingAmount);
        com.gigongibus.hungrycows.client.CarryClient.pose(self, entity);
        com.gigongibus.hungrycows.client.TurnClient.pose(self, entity);
    }
}
