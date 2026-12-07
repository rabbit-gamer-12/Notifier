package com.kodari.modupdatenotifier.client;

import com.kodari.modupdatenotifier.Settings;
import com.kodari.modupdatenotifier.UpdateChecker;
import com.kodari.modupdatenotifier.NotifierInstaller;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = "modupdatenotifier", dist = Dist.CLIENT)
public final class UpdateNotifier {
    static final Settings SETTINGS = new Settings(FMLPaths.CONFIGDIR.get().resolve("mod-update-notifier.properties"));
    static UpdateChecker.Result result;
    static boolean checking;
    static boolean installing;
    static boolean scheduled;
    static String installStatus = "";
    private static boolean startupChecked;
    private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId();

    public UpdateNotifier() {
        NeoForge.EVENT_BUS.addListener(UpdateNotifier::screenInit);
    }

    private static void screenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TitleScreen)) return;
        var screen = event.getScreen();
        event.addListener(Button.builder(Component.literal("Mod Updates"), button -> Minecraft.getInstance().setScreen(new UpdateScreen(screen)))
                .bounds(screen.width - 106, 5, 100, 20).build());
        if (!startupChecked) {
            startupChecked = true;
            if (SETTINGS.automatic) check(true);
        }
    }

    static void installNotifier() {
        if (installing || scheduled) return;
        var container = ModList.get().getModContainerById("modupdatenotifier").orElse(null);
        if (container == null) {
            installStatus = "Could not locate the installed Notifier.";
            return;
        }
        var info = container.getModInfo();
        Path file = info.getOwningFile().getFile().getFilePath();
        String version = info.getVersion().toString();
        installing = true;
        installStatus = "Checking GitHub and downloading...";
        Thread worker = new Thread(() -> {
            String status;
            boolean success = false;
            try {
                status = NotifierInstaller.schedule(file, version, FMLPaths.MODSDIR.get(), FMLPaths.CONFIGDIR.get());
                success = true;
            } catch (Exception e) {
                status = "Update failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            String message = status;
            boolean done = success;
            Minecraft.getInstance().execute(() -> {
                installing = false;
                scheduled = done;
                installStatus = message;
            });
        }, "notifier-self-update");
        worker.setDaemon(true);
        worker.start();
    }

    static void check(boolean notify) {
        if (checking) return;
        checking = true;
        String key = SETTINGS.curseKey.trim();
        Map<Path, UpdateChecker.Installed> files = new LinkedHashMap<>();
        for (var mod : ModList.get().getMods()) {
            Path file = mod.getOwningFile().getFile().getFilePath();
            if (file != null) files.putIfAbsent(file, new UpdateChecker.Installed(mod.getDisplayName(), mod.getVersion().toString(), file));
        }
        List<UpdateChecker.Installed> mods = new ArrayList<>(files.values());
        Thread worker = new Thread(() -> {
            UpdateChecker.Result found = UpdateChecker.check(mods, key);
            Minecraft.getInstance().execute(() -> {
                result = found;
                checking = false;
                if (notify && !found.updates().isEmpty()) {
                    SystemToast.addOrUpdate(Minecraft.getInstance().getToasts(), TOAST_ID,
                            Component.literal("Mod updates available"),
                            Component.literal(found.updates().size() + " update(s) found. Open Mod Updates."));
                }
            });
        }, "mod-update-checker");
        worker.setDaemon(true);
        worker.start();
    }
}