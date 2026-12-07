package com.kodari.modupdatenotifier.client;

import com.kodari.modupdatenotifier.UpdateChecker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class UpdateScreen extends Screen {
    private final Screen parent;
    private EditBox key;
    private int page;

    public UpdateScreen(Screen parent) {
        super(Component.literal("Mod Updates"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2;
        addRenderableWidget(Button.builder(autoLabel(), button -> {
            UpdateNotifier.SETTINGS.automatic = !UpdateNotifier.SETTINGS.automatic;
            save();
            button.setMessage(autoLabel());
        }).bounds(x - 155, 32, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Check for updates"), button -> {
            save();
            page = 0;
            UpdateNotifier.check(false);
        }).bounds(x + 5, 32, 150, 20).build());
        key = new EditBox(font, x - 155, 68, 310, 20, Component.literal("CurseForge API key"));
        key.setMaxLength(512);
        key.setHint(Component.literal("Optional CurseForge API key"));
        key.setValue(UpdateNotifier.SETTINGS.curseKey);
        addRenderableWidget(key);
        addRenderableWidget(Button.builder(Component.literal("Update Notifier"), button -> UpdateNotifier.installNotifier())
                .bounds(x - 155, 92, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("<"), button -> page = Math.max(0, page - 1))
                .bounds(x - 155, height - 27, 35, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            int count = UpdateNotifier.result == null ? 0 : UpdateNotifier.result.updates().size();
            if ((page + 1) * rows() < count) page++;
        }).bounds(x - 115, height - 27, 35, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(x + 55, height - 27, 100, 20).build());
    }

    private Component autoLabel() {
        return Component.literal("Auto check: " + (UpdateNotifier.SETTINGS.automatic ? "ON" : "OFF"));
    }

    private void save() {
        UpdateNotifier.SETTINGS.curseKey = key.getValue().trim();
        UpdateNotifier.SETTINGS.save();
    }

    private int rows() {
        return Math.max(1, (height - 194) / 24);
    }

    @Override
    public void onClose() {
        save();
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int x = width / 2;
        graphics.drawCenteredString(font, title, x, 14, 0xffffff);
        graphics.drawString(font, "CurseForge key (saved locally as plain text):", x - 155, 57, 0xaaaaaa);
        graphics.drawString(font, font.plainSubstrByWidth(UpdateNotifier.installStatus, 310), x - 155, 116, 0xffcc55);
        graphics.drawString(font, "Results", x - 155, 128, 0xffffff);
        UpdateChecker.Result result = UpdateNotifier.result;
        if (UpdateNotifier.checking) {
            graphics.drawString(font, "Checking in the background...", x - 155, 144, 0xffff55);
        } else if (result == null) {
            graphics.drawString(font, "Press Check for updates to begin.", x - 155, 144, 0xaaaaaa);
        } else {
            String status = result.updates().size() + " update(s), " + result.unidentified() + " unidentified, " + result.errors() + " errors";
            graphics.drawString(font, font.plainSubstrByWidth(status, 310), x - 155, 140, 0xaaaaaa);
            if (!result.curseEnabled()) graphics.drawString(font, "CurseForge skipped: API key required.", x - 155, 152, 0xffcc55);
            int start = page * rows();
            for (int i = start; i < Math.min(start + rows(), result.updates().size()); i++) {
                UpdateChecker.Update update = result.updates().get(i);
                int y = 168 + (i - start) * 24;
                graphics.drawString(font, font.plainSubstrByWidth(update.name() + " [" + update.source() + "]", 310), x - 155, y, 0xffffff);
                graphics.drawString(font, font.plainSubstrByWidth(update.installed() + " -> " + update.available(), 310), x - 155, y + 10, 0xaaaaaa);
            }
            graphics.drawCenteredString(font, "Page " + (page + 1), x - 30, height - 21, 0xaaaaaa);
        }
    }
}