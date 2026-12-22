package com.yori3o.yo_hooks.telemetry;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;

/** One instance owns the settings and lifecycle for the entire game process. */
public final class TelemetryClient {
    // All participating mods try once on the same client tick. Unlike picking the
    // first installed mod ID, this also works with older jars that have no sender.
    private static final boolean OWNER = System.getProperties().putIfAbsent(
        "com.yori3o.telemetry.client.v1", "yo_hooks") == null;

    private static final Map<String, String> PROJECTS = Map.of(
        "boss_checklist", "boss_checklist",
        "endrem_additions", "end_remastered_additions",
        "everfall", "everfall",
        "esw_fabric", "exosphere_worldgen_refabricated",
        "yo_bombs", "yori3os_explosives",
        "yo_hooks", "yori3os_grappling_hooks",
        "yo_relics", "yori3os_relics",
        "yo_trash", "yori3os_trash_n_brainrot"
    );

    private static boolean initialized;
    private static ModTelemetry session;
    private static Path config;
    private static Path settings;

    private TelemetryClient() {}

    // Each jar has its own Java package. Delegate changes to the one sender
    // elected on the first tick, even when a different mod's settings are open.
    public static boolean control(String command) {
        if (!OWNER) {
            String id = System.getProperty("com.yori3o.telemetry.client.v1");
            if (!PROJECTS.containsKey(id)) return false;
            try {
                Class<?> owner = Class.forName("com.yori3o." + id + ".telemetry.TelemetryClient");
                return Boolean.TRUE.equals(owner.getMethod("control", String.class).invoke(null, command));
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return false;
            }
        }
        return switch (command) {
            case "active" -> session != null;
            case "identity" -> hasIdentity();
            case "pending" -> pending();
            case "enable" -> setEnabled(true);
            case "disable" -> setEnabled(false);
            case "delete" -> deleteData();
            default -> false;
        };
    }

    private static boolean active() { return session != null; }
    private static boolean pending() { return config != null && ModTelemetry.deletionPending(config); }
    private static boolean hasIdentity() {
        return config != null && Files.isRegularFile(config.resolve("yori3o-telemetry/identity.json"));
    }

    public static void tick() {
        if (!OWNER) return;
        Minecraft client = Minecraft.getInstance();
        if (!initialized) {
            initialized = true;
            config = client.gameDirectory.toPath().resolve("config");
            settings = config.resolve("yori3o-telemetry/enabled.txt");
            boolean enabled = false;
            try {
                if (Files.notExists(settings)) {
                    Files.createDirectories(settings.getParent());
                    // Never automatically re-enable an installation awaiting removal.
                    Files.writeString(settings, Boolean.toString(!pending()),
                        java.nio.file.StandardOpenOption.CREATE_NEW);
                }
                enabled = Files.readString(settings).trim().equalsIgnoreCase("true") && !pending();
            } catch (IOException ignored) {
                // An unreadable preference or a concurrent writer must not enable collection.
            }
            if (enabled) begin(client);
            else ModTelemetry.open(false, config, "", "", "", Map.of(), "");
        }
        if (session != null) session.world(client.level != null);
    }



    private static void begin(Minecraft client) {
        try {
            Map<String, String> mods = new TreeMap<>();
            PROJECTS.forEach((id, project) -> {
                String v = version(id);
                if (!v.isBlank()) mods.put(project, v);
            });
            String loader = loader();
            String loaderVersion = version(loader.equals("fabric") ? "fabricloader" : loader);
            if (!mods.isEmpty()) {
                session = ModTelemetry.open(true, config, version("minecraft"), loader,
                    loaderVersion, mods, client.getLanguageManager().getSelected());
            }
        } catch (RuntimeException ignored) {
            // A loader metadata or local storage failure must not stop Minecraft.
        }
    }

    static boolean setEnabled(boolean enabled) {
        if (settings == null || pending()) return false;
        if (!enabled && session != null) {
            session.disable();
            session = null;
        }
        try {
            Files.createDirectories(settings.getParent());
            Path tmp = Files.createTempFile(settings.getParent(), "preference-", ".tmp");
            try {
                Files.writeString(tmp, Boolean.toString(enabled));
                Files.move(tmp, settings, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
            if (enabled && session == null) begin(Minecraft.getInstance());
            return enabled == active();
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    static boolean deleteData() {
        if (!setEnabled(false)) return false;
        try {
            return ModTelemetry.requestDeletion(config);
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    public static void close() {
        if (session != null) {
            session.finish();
            session = null;
        }
    }

    private static String loader() {
        //? if fabric {
        return "fabric";
        //? } else {
        /*return "neoforge";
        *///? }
    }

    private static String version(String id) {
        //? if fabric {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id)
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
        //? } else {
        /*return net.neoforged.fml.ModList.get().getModContainerById(id)
            .map(mod -> mod.getModInfo().getVersion().toString()).orElse("");
        *///? }
    }
}
