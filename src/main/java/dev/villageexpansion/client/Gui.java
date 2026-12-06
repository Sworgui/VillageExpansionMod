package dev.villageexpansion.client;

import net.minecraft.client.gui.DrawContext;

/**
 * Os relevos das janelas do Minecraft, desenhados com retângulos em vez de textura.
 *
 * <p>Motivo: {@code drawTexture} na forma curta assume textura de 256×256, e o quadro de obras tem 280 de
 * largura. Em vez de arriscar a sobrecarga longa (que muda de assinatura entre versões), os painéis são
 * desenhados com as mesmas cores chapadas que o jogo usa — fica igual e serve para qualquer tamanho.
 */
final class Gui {
    private Gui() {
    }

    /** Paleta das janelas vanilla. */
    static final int PANEL = 0xFFC6C6C6;
    static final int PANEL_HI = 0xFFFFFFFF;
    static final int PANEL_LO = 0xFF555555;
    static final int SLOT = 0xFF8B8B8B;
    static final int SLOT_HI = 0xFFFFFFFF;
    static final int SLOT_LO = 0xFF373737;
    static final int TEXT = 0xFF404040;

    /** Cores do quadro de obras, tiradas do desenho do jogador. */
    static final int LIST_BG = 0xFF51493A;
    static final int LIST_LO = 0xFF2A251D;
    static final int ROW = 0xFFA09172;
    static final int ROW_HI = 0xFFDFC99E;
    static final int ROW_LO = 0xFF5A523F;
    static final int ROW_HOVER = 0xFFB7A98C;
    static final int SEL = 0xFF66A7AC;
    static final int SEL_HI = 0xFF8EEBF1;
    static final int SEL_LO = 0xFF385F62;
    static final int SUB_BG = 0xFF8B8B8B;

    /** Fundo de janela: claro em cima e à esquerda, escuro embaixo e à direita. */
    static void panel(DrawContext ctx, int x, int y, int w, int h) {
        raised(ctx, x, y, w, h, PANEL, PANEL_HI, PANEL_LO);
    }

    /** Encaixe afundado, como os slots de inventário. */
    static void sunken(DrawContext ctx, int x, int y, int w, int h, int fill) {
        sunken(ctx, x, y, w, h, fill, SLOT_LO, SLOT_HI);
    }

    static void sunken(DrawContext ctx, int x, int y, int w, int h, int fill, int dark, int light) {
        ctx.fill(x, y, x + w, y + h, fill);
        ctx.fill(x, y, x + w - 1, y + 1, dark);
        ctx.fill(x, y, x + 1, y + h - 1, dark);
        ctx.fill(x + w - 1, y + 1, x + w, y + h, light);
        ctx.fill(x + 1, y + h - 1, x + w, y + h, light);
    }

    static void raised(DrawContext ctx, int x, int y, int w, int h, int fill, int light, int dark) {
        ctx.fill(x, y, x + w, y + h, fill);
        ctx.fill(x, y, x + w - 1, y + 1, light);
        ctx.fill(x, y, x + 1, y + h - 1, light);
        ctx.fill(x + w - 1, y + 1, x + w, y + h, dark);
        ctx.fill(x + 1, y + h - 1, x + w, y + h, dark);
    }

    /** Botão quadrado com contorno preto, como no desenho do quadro de obras. */
    static void button(DrawContext ctx, int x, int y, int w, int h, boolean hovered) {
        ctx.fill(x, y, x + w, y + h, 0xFF000000);
        raised(ctx, x + 1, y + 1, w - 2, h - 2, hovered ? 0xFFD6D6D6 : PANEL, PANEL_HI, 0xFF8B8B8B);
    }

    /** Barra de rolagem no formato do jogo: trilho afundado e punho em relevo. */
    static void scrollbar(DrawContext ctx, int x, int y, int w, int h, int knobH, float progress,
                          boolean active) {
        sunken(ctx, x, y, w, h, SLOT);
        if (!active) {
            return;
        }
        int travel = h - 2 - knobH;
        int ky = y + 1 + Math.round(travel * Math.max(0f, Math.min(1f, progress)));
        raised(ctx, x + 1, ky, w - 2, knobH, PANEL, PANEL_HI, PANEL_LO);
    }
}
