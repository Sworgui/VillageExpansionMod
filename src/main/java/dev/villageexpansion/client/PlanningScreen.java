package dev.villageexpansion.client;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.core.PlanCatalog;
import dev.villageexpansion.screen.PlanningScreenHandler;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/**
 * Tela da Mesa de Planejamento, no layout da Mesa de Encantamento: os dois slots de material à esquerda e as
 * três ofertas à direita, escritas na fonte galáctica. A dica embaixo é o único jeito de adivinhar o que vem.
 */
public class PlanningScreen extends HandledScreen<PlanningScreenHandler> {
    private static final Identifier TEXTURE = ModContent.id("textures/gui/planning.png");
    private static final Style GALACTIC = Style.EMPTY.withFont(Identifier.ofVanilla("alt"));
    /** Posição das três linhas de oferta dentro do painel. */
    private static final int ROW_X = 59;
    private static final int ROW_Y = 14;
    private static final int ROW_W = 109;
    private static final int ROW_H = 18;
    private static final int ROW_STEP = 19;
    /** Linhas de estado guardadas na própria textura, fora do painel. */
    private static final int V_HOVER = 186;
    private static final int V_BLOCKED = 206;

    public PlanningScreen(PlanningScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        this.backgroundWidth = 176;
        this.backgroundHeight = 166;
        this.playerInventoryTitleY = this.backgroundHeight - 94;
    }

    @Override
    protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
        int x = (width - backgroundWidth) / 2;
        int y = (height - backgroundHeight) / 2;
        ctx.drawTexture(TEXTURE, x, y, 0, 0, backgroundWidth, backgroundHeight);
        for (int i = 0; i < 3; i++) {
            int ry = y + ROW_Y + i * ROW_STEP;
            boolean can = handler.affordable(i);
            boolean over = inRow(mouseX, mouseY, x, ry);
            if (!can) {
                ctx.drawTexture(TEXTURE, x + ROW_X, ry, ROW_X, V_BLOCKED, ROW_W, ROW_H);
            } else if (over) {
                ctx.drawTexture(TEXTURE, x + ROW_X, ry, ROW_X, V_HOVER, ROW_W, ROW_H);
            }
        }
    }

    private boolean inRow(double mouseX, double mouseY, int panelX, int rowY) {
        return mouseX >= panelX + ROW_X && mouseX < panelX + ROW_X + ROW_W
                && mouseY >= rowY && mouseY < rowY + ROW_H;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        super.render(ctx, mouseX, mouseY, delta);
        int x = (width - backgroundWidth) / 2;
        int y = (height - backgroundHeight) / 2;
        for (int i = 0; i < 3; i++) {
            PlanCatalog.Entry plan = handler.offer(i);
            if (plan == null) {
                continue;
            }
            int ry = y + ROW_Y + i * ROW_STEP;
            boolean can = handler.affordable(i);
            int ink = can ? 0x685E4A : 0x908878;
            ctx.drawText(textRenderer,
                    Text.literal(PlanCatalog.galactic(plan.id(), i)).setStyle(GALACTIC),
                    x + ROW_X + 4, ry + 2, ink, false);
            ctx.drawText(textRenderer,
                    Text.translatable(plan.hintKey()).formatted(can ? Formatting.DARK_GRAY : Formatting.GRAY),
                    x + ROW_X + 4, ry + 11, ink, false);
            String cost = String.valueOf(plan.redstone());
            ctx.drawText(textRenderer, cost, x + ROW_X + ROW_W - 4 - textRenderer.getWidth(cost), ry + 6,
                    can ? 0xA02020 : 0x8A6A6A, false);
        }
        drawMouseoverTooltip(ctx, mouseX, mouseY);
        hintTooltip(ctx, mouseX, mouseY, x, y);
    }

    /** Passar o mouse numa oferta explica o custo e por que ela não pode ser escolhida. */
    private void hintTooltip(DrawContext ctx, int mouseX, int mouseY, int x, int y) {
        for (int i = 0; i < 3; i++) {
            PlanCatalog.Entry plan = handler.offer(i);
            int ry = y + ROW_Y + i * ROW_STEP;
            if (plan == null || !inRow(mouseX, mouseY, x, ry)) {
                continue;
            }
            java.util.List<Text> lines = new java.util.ArrayList<>();
            lines.add(Text.translatable("screen.villageexpansion.planning_cost",
                    PlanCatalog.paperCost(), plan.redstone()));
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
        int x = (width - backgroundWidth) / 2;
        int y = (height - backgroundHeight) / 2;
        for (int i = 0; i < 3; i++) {
            int ry = y + ROW_Y + i * ROW_STEP;
            if (!inRow(mouseX, mouseY, x, ry) || !handler.affordable(i)) {
                continue;
            }
            if (client != null && client.interactionManager != null) {
                client.interactionManager.clickButton(handler.syncId, i);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
        ctx.drawText(textRenderer, title, titleX, titleY, 0x404040, false);
        ctx.drawText(textRenderer, playerInventoryTitle, playerInventoryTitleX, playerInventoryTitleY,
                0x404040, false);
    }
}
