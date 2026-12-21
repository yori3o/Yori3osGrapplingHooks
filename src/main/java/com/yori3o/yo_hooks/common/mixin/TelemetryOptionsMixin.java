package com.yori3o.yo_hooks.common.mixin;

import com.yori3o.yo_hooks.telemetry.TelemetryClient;
import com.yori3o.yo_hooks.telemetry.TelemetryScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(OptionsScreen.class)
abstract class TelemetryOptionsMixin extends Screen {
    protected TelemetryOptionsMixin(Component title) { super(title); }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void yo_hooks$privacy(CallbackInfo ci) {
        if (TelemetryClient.owner()) {
            addRenderableWidget(Button.builder(Component.literal("Yori3o"),
                button -> TelemetryScreen.show(new TelemetryScreen(this)))
                .bounds(6, 5, 58, 20).build());
        }
    }
}
