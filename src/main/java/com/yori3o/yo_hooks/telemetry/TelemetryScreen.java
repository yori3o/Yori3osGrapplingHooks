package com.yori3o.yo_hooks.telemetry;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class TelemetryScreen extends Screen {
    private final Screen parent;
    private boolean confirming;
    private boolean waiting;
    private String message = "";

    public TelemetryScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    private static Component text(String key) {
        return Component.translatable("yo_hooks.telemetry." + key);
    }

    public static void show(Screen screen) {
    //? if >=26.2 {
        Minecraft.getInstance().gui.setScreen(screen);
        //? } else {
        /*Minecraft.getInstance().setScreen(screen);
        *///? }
    }

    @Override public void onClose() { show(parent); }

    private void label(Component content, int y, int color) {
        MultiLineTextWidget label = new MultiLineTextWidget(
            content.copy().withStyle(style -> style.withColor(color & 0xFFFFFF)), font)
            .setMaxWidth(Math.min(340, width - 18)).setCentered(true);
        label.setPosition((width - label.getWidth()) / 2, y);
        addRenderableWidget(label);
    }

    private void button(String key, int y, Runnable action) {
        addRenderableWidget(Button.builder(text(key), ignored -> action.run())
            .bounds(width / 2 - 112, y, 224, 20).build());
    }

    @Override protected void init() {
        waiting = TelemetryClient.pending();
        int y = Math.max(5, (height - 216) / 2);
        label(title, y, 0xFFFFFFFF);
        label(text(confirming ? "confirm_info" : "info"), y + 18, 0xFFE0E4EA);
        boolean active = TelemetryClient.active();
        String status = waiting ? "waiting" : !message.isEmpty() ? message : active ? "on" : "off";
        label(text(status), y + 124, active ? 0xFF96E4A1 : 0xFFFFDB93);

        if (confirming) {
            button("confirm", y + 144, () -> {
                confirming = false;
                message = TelemetryClient.deleteData() ? "deleted" : "error";
                rebuildWidgets();
            });
            button("cancel", y + 168, () -> { confirming = false; rebuildWidgets(); });
            return;
        }
        if (!waiting) {
            button(active ? "disable" : "enable", y + 144, () -> {
                message = TelemetryClient.setEnabled(!active) ? "" : "error";
                rebuildWidgets();
            });
            if (TelemetryClient.hasIdentity()) {
                button("delete", y + 168, () -> { confirming = true; rebuildWidgets(); });
            }
        }
        button("done", y + 192, this::onClose);
    }

    @Override public void tick() {
        if (waiting && !TelemetryClient.pending()) {
            message = "deleted";
            rebuildWidgets();
        }
    }
}
