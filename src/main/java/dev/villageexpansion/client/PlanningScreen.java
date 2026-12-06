package dev.villageexpansion.client;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.core.PlanCatalog;
import dev.villageexpansion.screen.PlanningScreenHandler;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/**
 * Tela da Mesa de Planejamento, no painel padrão do jogo (176×166) e com a mesma estrutura da Mesa de
 * Encantamento: os encaixes à esquerda, três ofertas à direita em escrita ilegível.
 *
 * <p>O custo em redstone fica escrito na própria oferta, em vermelho. A tooltip traz só a dica do que é
 * aquela construção.
 */
public class PlanningScreen extends HandledScreen<PlanningScreenHandler> {
    private static final Identifier ICONS = ModContent.id("textures/gui/icons.png");
    private static final Style GALACTIC = Style.EMPTY.withFont(Identifier.ofVanilla("alt"));

    private static final int PANEL_W = 176;
    private static final int PANEL_H = 166;
    /** Encaixes de papel e redstone (quadro de 18, item em +1). */
    private static final int SLOT_A_X = 14;
    private static final int SLOT_B_X = 34;
    private static final int SLOT_Y = 46;
    /** Ícone do plano, acima dos encaixes. */
    private static final int ICON_X = 20;
    private static final int ICON_Y = 18;
    private static final int ICON = 26;
    private static final int ICON_V = 16;
    /** Linhas de oferta. */
    private static final int ROW_X = 61;
    private static final int ROW_Y = 15;
    private static final int ROW_W = 106;
    private static final int ROW_H = 18;
    private static final int ROW_STEP = 19;
    private static final int PAD = 5;

    private static final int INK = 0x3A3326;
    private static final int COST = 0xB02424;
    private static final int INK_OFF = 0x8A8070;
    private static final int COST_OFF = 0xA06060;

    public PlanningScreen(PlanningScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        this.backgroundWidth = PANEL_W;
        this.backgroundHeight = PANEL_H;
        this.playerInventoryTitleY = PANEL_H - 94;
    }

    private int rowY(int i) {
        return (height - PANEL_H) / 2 + ROW_Y + i * ROW_STEP;
    }

    private boolean inRow(double mouseX, double mouseY, int i) {
        int x = (width - PANEL_W) / 2 + ROW_X;
        int y = rowY(i);
        return mouseX >= x && mouseX < x + ROW_W && mouseY >= y && mouseY < y + ROW_H;
    }

    @Override
    protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
        int x = (width - PANEL_W) / 2;
        int y = (height - PANEL_H) / 2;
        Gui.panel(ctx, x, y, PANEL_W, PANEL_H);

        boolean ready = handler.hasMaterials();
        ctx.drawTexture(ICONS, x + ICON_X, y + ICON_Y, ready ? 0 : ICON, ICON_V, ICON, ICON);

        Gui.sunken(ctx, x + SLOT_A_X, y + SLOT_Y, 18, 18, Gui.SLOT);
        Gui.sunken(ctx, x + SLOT_B_X, y + SLOT_Y, 18, 18, Gui.SLOT);
        if (handler.paperCount() <= 0) {
            ctx.drawTexture(ICONS, x + SLOT_A_X + 1, y + SLOT_Y + 1, 0, 44, 16, 16);
        }
        if (handler.redstoneCount() <= 0) {
            ctx.drawTexture(ICONS, x + SLOT_B_X + 1, y + SLOT_Y + 1, 16, 44, 16, 16);
        }
        for (int col = 0; col < 9; col++) {
            for (int r = 0; r < 3; r++) {
                Gui.sunken(ctx, x + 7 + col * 18, y + 83 + r * 18, 18, 18, Gui.SLOT);
            }
            Gui.sunken(ctx, x + 7 + col * 18, y + 141, 18, 18, Gui.SLOT);
        }

        for (int i = 0; i < 3; i++) {
            boolean can = ready && handler.affordable(i);
            int ry = rowY(i);
            if (!can) {
                Gui.sunken(ctx, x + ROW_X, ry, ROW_W, ROW_H, Gui.LIST_BG, Gui.LIST_LO, Gui.ROW_LO);
            } else {
                boolean over = inRow(mouseX, mouseY, i);
                Gui.raised(ctx, x + ROW_X, ry, ROW_W, ROW_H,
                        over ? Gui.ROW_HOVER : Gui.ROW, Gui.ROW_HI, Gui.ROW_LO);
            }
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        super.render(ctx, mouseX, mouseY, delta);
        if (handler.hasMaterials()) {
            drawOffers(ctx);
        }
        drawMouseoverTooltip(ctx, mouseX, mouseY);
        offerTooltip(ctx, mouseX, mouseY);
    }

    private void drawOffers(DrawContext ctx) {
        int x = (width - PANEL_W) / 2 + ROW_X;
        for (int i = 0; i < 3; i++) {
            PlanCatalog.Entry plan = handler.offer(i);
            if (plan == null) {
                continue;
            }
            boolean can = handler.affordable(i);
            int y = rowY(i) + (ROW_H - 8) / 2;
            String cost = String.valueOf(plan.redstone());
            int costW = textRenderer.getWidth(cost);
            ctx.drawText(textRenderer, cost, x + ROW_W - PAD - costW, y, can ? COST : COST_OFF, false);
            Text scribble = fit(PlanCatalog.galactic(plan.id(), i), ROW_W - PAD * 3 - costW);
            ctx.drawText(textRenderer, scribble, x + PAD, y, can ? INK : INK_OFF, false);
        }
    }

    /**
     * Encurta a escrita até caber. A medida é feita no texto já estilizado, porque a fonte galáctica tem
     * larguras próprias — medir a string crua daria um número errado.
     */
    private Text fit(String raw, int room) {
        String s = raw;
        Text styled = Text.literal(s).setStyle(GALACTIC);
        while (s.length() > 1 && textRenderer.getWidth(styled) > room) {
            s = s.substring(0, s.length() - 1);
            styled = Text.literal(s).setStyle(GALACTIC);
        }
        return styled;
    }

    /** Só a dica: o custo já está escrito na oferta. */
    private void offerTooltip(DrawContext ctx, int mouseX, int mouseY) {
        if (!handler.hasMaterials()) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            PlanCatalog.Entry plan = handler.offer(i);
            if (plan == null || !inRow(mouseX, mouseY, i)) {
                continue;
            }
            List<Text> lines = new ArrayList<>();
            lines.add(Text.translatable(plan.hintKey()));
            if (!handler.affordable(i)) {
                lines.add(Text.translatable("screen.villageexpansion.planning_missing")
                        .formatted(Formatting.RED));
            }
            ctx.drawTooltip(textRenderer, lines, mouseX, mouseY);
            return;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (handler.hasMaterials()) {
            for (int i = 0; i < 3; i++) {
                if (inRow(mouseX, mouseY, i) && handler.affordable(i)
                        && client != null && client.interactionManager != null) {
                    client.interactionManager.clickButton(handler.syncId, i);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
        ctx.drawText(textRenderer, title, titleX, titleY, Gui.TEXT, false);
        ctx.drawText(textRenderer, playerInventoryTitle, playerInventoryTitleX, playerInventoryTitleY,
                Gui.TEXT, false);
    }
}
