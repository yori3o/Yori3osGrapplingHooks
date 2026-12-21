package com.yori3o.yo_hooks.common.mixin;

import com.yori3o.yo_hooks.common.util.interfaces.PlayerWithHookData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Squake cancels Player.travel when its movement handler returns true. */
@Pseudo
@Mixin(targets = "derp.squake.client.QuakeClientPlayer", remap = false)
abstract class SquakeMovementMixin {
    @Inject(method = "moveEntityWithHeading", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void yo_hooks$allowRopeTravel(@Coerce Object player, float x, float y, float z,
                                                 CallbackInfoReturnable<Boolean> result) {
        if (player instanceof PlayerWithHookData data) {
            var hook = data.yo_hooks$getHook();
            if (hook != null && hook.isInBlock() && !hook.isRemoved()) result.setReturnValue(false);
        }
    }
}
