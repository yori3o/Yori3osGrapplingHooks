package com.yori3o.yo_hooks.telemetry;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Client-only link. The library owns the settings and the session. */
public final class TelemetryOptions {
    private TelemetryOptions() {}

    public static Screen create(Screen parent) {
        try {
            Class<?> type = Class.forName("com.yori3o.telemetry.TelemetryScreen");
            return type.asSubclass(Screen.class).getConstructor(Screen.class).newInstance(parent);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return parent;
        }
    }

    private static Component text(String key) {
        return Component.translatable("yo_hooks.telemetry." + key);
    }

    public static OptionGroup group() {
        var open = ButtonOption.createBuilder()
            .name(text("title"))
            .text(text("open"))
            .description(OptionDescription.createBuilder().text(text("info")).build())
            .available(available())
            .action((screen, button) -> show(create(screen)))
            .build();
        return OptionGroup.createBuilder().name(Component.literal("Yori3o")).option(open).build();
    }

    private static boolean available() {
        try {
            Class.forName("com.yori3o.telemetry.TelemetryScreen", false, TelemetryOptions.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    private static void show(Screen screen) {
    //? if >=26.2 {
        Minecraft.getInstance().gui.setScreen(screen);
        //? } else {
        /*Minecraft.getInstance().setScreen(screen);
        *///? }
    }
}
