package com.godeyearmy.mixin;

import carpet.patches.EntityPlayerMPFake;
import com.godeyearmy.ai.ArmyAI;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class BotKnockbackMixin {

    @Inject(
        method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V",
        at = @At("TAIL")
    )
    private void onBotKnockback(double strength, double x, double z, DamageSource source, float kbMultiplier, boolean allowZeroKb, CallbackInfo ci) {
        if ((Object) this instanceof EntityPlayerMPFake bot) {
            ArmyAI.onBotKnockback(bot);
        }
    }
}
