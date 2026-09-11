package com.godeyearmy.mixin;

import com.godeyearmy.ai.ArmyAI;
import carpet.patches.EntityPlayerMPFake;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class CarpetBotMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void injectArmyAI(CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer) (Object) this;

        // Type-safe check instead of string comparison
        if (player instanceof EntityPlayerMPFake) {
            ArmyAI.tick(player);
        }
    }
}