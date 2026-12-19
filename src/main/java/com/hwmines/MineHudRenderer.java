package com.hwmines;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.Identifier;

import java.util.List;

public class MineHudRenderer {
    private static final int BG_COLOR = 0xAA10131A;
    private static final int HEADER_BG_COLOR = 0xCC1B2230;
    private static final int BORDER_COLOR = 0x884F8CFF;
    private static final int TITLE_COLOR = 0xFFFFFFFF;
    private static final int SUB_COLOR = 0xFFB0BCD0;
    private static final int ACTIVE_COLOR = 0xFF55FF77;
    private static final int SOON_COLOR = 0xFFFFD166;
    private static final int LATER_COLOR = 0xFFD0D7E2;

    private final MineConfig config;
    private final HolyWorldApiService apiService;

    public MineHudRenderer(MineConfig config, HolyWorldApiService apiService) {
        this.config = config;
        this.apiService = apiService;
    }

    public void register() {
        Identifier id = Identifier.of("hwmines", "mines_hud");
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR, id, this::render);
    }

    private void render(DrawContext context, RenderTickCounter tickCounter) {
        if (!config.hudEnabled) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.options.hudHidden) {
            return;
        }

        TextRenderer tr = client.textRenderer;
        List<MineEntry> entries = apiService.getEntries();
        long nowMillis = System.currentTimeMillis();

        String title = "⛏ Шахты HolyWorld";
        String filterBadge = config.serverFilter.equalsIgnoreCase("ALL") ? "ВСЕ" : config.serverFilter;
        String headerRight = "[" + filterBadge + "]";

        int visibleRows = Math.min(entries.size(), config.maxRows);
        int contentRows = Math.max(visibleRows, 1);

        int maxWidth = tr.getWidth(title + "  " + headerRight);
        for (int i = 0; i < visibleRows; i++) {
            MineEntry e = entries.get(i);
            String left = (e.active() ? "● " : "○ ") + e.server() + " • " + e.name();
            String right = e.formatRemaining(nowMillis);
            int rowW = tr.getWidth(left) + 14 + tr.getWidth(right);
            if (rowW > maxWidth) maxWidth = rowW;
        }

        String status = apiService.getStatusMessage();
        if (visibleRows == 0 && !status.isEmpty()) {
            maxWidth = Math.max(maxWidth, tr.getWidth(status));
        }

        int padX = 6;
        int padY = 4;
        int lineH = 11;
        int headerH = 14;
        int panelW = maxWidth + padX * 2;
        int panelH = headerH + contentRows * lineH + padY * 2;

        int x = Math.max(0, Math.min(config.hudX, context.getScaledWindowWidth() - panelW));
        int y = Math.max(0, Math.min(config.hudY, context.getScaledWindowHeight() - panelH));

        // Background + header + subtle border
        context.fill(x, y, x + panelW, y + panelH, BG_COLOR);
        context.fill(x, y, x + panelW, y + headerH, HEADER_BG_COLOR);
        context.fill(x, y, x + panelW, y + 1, BORDER_COLOR);
        context.fill(x, y + panelH - 1, x + panelW, y + panelH, BORDER_COLOR);
        context.fill(x, y, x + 1, y + panelH, BORDER_COLOR);
        context.fill(x + panelW - 1, y, x + panelW, y + panelH, BORDER_COLOR);

        // Title & server badge
        context.drawTextWithShadow(tr, title, x + padX, y + 3, TITLE_COLOR);
        int rightBadgeX = x + panelW - padX - tr.getWidth(headerRight);
        context.drawTextWithShadow(tr, headerRight, rightBadgeX, y + 3, SUB_COLOR);

        int rowY = y + headerH + padY;
        if (visibleRows == 0) {
            String msg = status.isEmpty() ? "Нет активных шахт" : status;
            context.drawTextWithShadow(tr, msg, x + padX, rowY, SUB_COLOR);
            return;
        }

        for (int i = 0; i < visibleRows; i++) {
            MineEntry e = entries.get(i);
            long leftSec = e.getRemainingSeconds(nowMillis);
            String prefix = e.active() ? "● " : "○ ";
            String leftText = prefix + e.server() + " • " + e.name();
            String timeText = e.formatRemaining(nowMillis);

            int timeColor;
            if (e.active()) {
                timeColor = ACTIVE_COLOR;
            } else if (leftSec >= 0 && leftSec <= 300) {
                timeColor = SOON_COLOR;
            } else {
                timeColor = LATER_COLOR;
            }

            context.drawTextWithShadow(tr, leftText, x + padX, rowY, e.active() ? 0xFFE6FFE9 : TITLE_COLOR);
            int tx = x + panelW - padX - tr.getWidth(timeText);
            context.drawTextWithShadow(tr, timeText, tx, rowY, timeColor);

            rowY += lineH;
        }
    }
}
