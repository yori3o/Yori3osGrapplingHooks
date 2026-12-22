package com.yori3o.yo_hooks.telemetry;

import dev.isxander.yacl3.api.*;
import dev.isxander.yacl3.api.controller.TickBoxControllerBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Adds controls to the client category without touching the mod's serialized settings. */
public final class TelemetryOptions {
    private TelemetryOptions() {}

    private static Component text(String key) {
        return Component.translatable("yo_hooks.telemetry." + key);
    }

    private static OptionDescription description(String key) {
        return OptionDescription.createBuilder().text(text(key)).build();
    }

    public static ConfigCategory append(ConfigCategory original) {
        var builder = ConfigCategory.createBuilder().name(original.name()).tooltip(original.tooltip());
        for (var group : original.groups()) {
            if (group.isRoot()) builder.options(group.options());
            else builder.group(group);
        }
        return builder.group(group()).build();
    }

    public static ConfigCategory client() {
        return ConfigCategory.createBuilder().name(text("client")).group(group()).build();
    }

    public static OptionGroup group() {
        boolean waiting = TelemetryClient.control("pending");
        var toggle = Option.<Boolean>createBuilder()
            .name(text("toggle"))
            .description(description("info"))
            .binding(true, () -> TelemetryClient.control("active"),
                enabled -> TelemetryClient.control(enabled ? "enable" : "disable"))
            .controller(TickBoxControllerBuilder::create)
            .available(!waiting)
            .build();

        var delete = ButtonOption.createBuilder()
            .name(text(waiting ? "waiting" : "delete"))
            .text(text("action"))
            .description(description("confirm_info"))
            .available(!waiting && TelemetryClient.control("identity"))
            .action((screen, button) -> show(new ConfirmScreen(confirmed -> {
                if (confirmed) {
                    if (!TelemetryClient.control("delete")) {
                        show(new net.minecraft.client.gui.screens.AlertScreen(
                            () -> show(screen), text("delete"), text("error")));
                        return;
                    }
                    // A previously edited toggle must not undo deletion when YACL saves.
                    toggle.forgetPendingValue();
                    toggle.setAvailable(false);
                    button.setAvailable(false);
                }
                show(screen);
            }, text("delete"), text("confirm_info"), text("confirm"), text("cancel"))))
            .build();
        return OptionGroup.createBuilder().name(text("title"))
            .option(toggle).option(delete).build();
    }

    private static void show(Screen screen) {
    //? if >=26.2 {
        Minecraft.getInstance().gui.setScreen(screen);
        //? } else {
        /*Minecraft.getInstance().setScreen(screen);
        *///? }
    }

}
