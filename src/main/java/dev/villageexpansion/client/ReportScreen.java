package dev.villageexpansion.client;

import dev.villageexpansion.ModContent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/**
 * O quadro de obras da Mesa do Construtor: o que a vila está construindo, em ordem de prioridade, e quem
 * está em cada obra. Só leitura — daqui não se manda ninguém fazer nada.
 *
 * <p>Clicar numa obra abre, logo abaixo dela, a lista de construtores e o que cada um está fazendo. A
 * picareta no alto é a mina da vila: a tooltip conta onde fica e quanto já foi cavado.
 */
public class ReportScreen extends Screen {
    private static final Identifier ICONS = ModContent.id("textures/gui/icons.png");

    private static final int PANEL_W = 280;
    private static final int PANEL_H = 200;
    /** Contador de construtores, no cabeçalho. */
    private static final int BOX_X = 144;
    private static final int BOX_Y = 7;
    private static final int BOX_W = 42;
    private static final int BOX_H = 20;
    /** Botão da mina. */
    private static final int MINE_X = 248;
    private static final int MINE_Y = 3;
    private static final int MINE_S = 26;
    /** Lista e barra de rolagem. */
    private static final int LIST_X = 4;
    private static final int LIST_Y = 32;
    private static final int LIST_W = 250;
    private static final int LIST_H = 146;
    private static final int ROW_X = 6;
    private static final int ROW_W = 246;
    private static final int ROW_H = 19;
    private static final int ROW_STEP = 20;
    private static final int BAR_X = 140;
    private static final int BAR_W = 51;
    private static final int PCT_X = 194;
    private static final int SUB_H = 18;
    private static final int SCROLL_X = 259;
    private static final int SCROLL_W = 15;

    private static final int HEAD_U = 0;
    private static final int HEAD_V = 0;

    private static final int INK = 0x3A3326;
    private static final int INK_SEL = 0x0C3A3A;
    private static final int INK_DIM = 0x6B6254;
    private static final int TEAL = 0x2E8C8C;
    private static final int BAR_BG = 0xFF303030;
    private static final int BAR_FG = 0xFF4CA64C;

    private record Builder(String name, Text task) {
    }

    private record Work(ItemStack icon, Text name, Text status, int done, int total, String requester,
                        List<Builder> builders) {
        int percent() {
            return total <= 0 ? 0 : Math.min(100, done * 100 / total);
        }

        boolean running() {
            return done > 0 && done < total;
        }
    }

    private record Mine(boolean exists, int x, int y, int z, int levels, int corridors, int deepest,
                        int percent, boolean entranceDone) {
    }

    private final List<Work> works = new ArrayList<>();
    private Mine mine = new Mine(false, 0, 0, 0, 0, 0, 0, 0, false);
    private int builderCount;
    private int workCount;
    private int selected = -1;
    private int scroll;

    public ReportScreen(List<String> lines) {
        super(Text.translatable("screen.villageexpansion.report"));
        parse(lines);
    }

    private void parse(List<String> lines) {
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            switch (f[0]) {
                case "H" -> {
                    workCount = num(f, 1);
                    builderCount = num(f, 2);
                }
                case "M" -> mine = new Mine(num(f, 1) == 1, num(f, 2), num(f, 3), num(f, 4), num(f, 5),
                        num(f, 6), num(f, 7), num(f, 8), num(f, 9) == 1);
                case "P" -> works.add(new Work(stackOf(f.length > 1 ? f[1] : ""),
                        Text.translatable(f.length > 2 ? f[2] : ""),
                        Text.translatable(f.length > 3 ? f[3] : ""),
                        num(f, 4), Math.max(1, num(f, 5)),
                        f.length > 6 ? f[6] : "", new ArrayList<>()));
                case "B" -> {
                    if (!works.isEmpty()) {
                        works.get(works.size() - 1).builders().add(new Builder(
                                f.length > 1 ? f[1] : "",
                                TaskText.of(f.length > 2 ? f[2] : "done", f.length > 3 ? f[3] : "")));
                    }
                }
                default -> {
                }
            }
        }
    }

    private static int num(String[] f, int i) {
        try {
            return i < f.length ? Integer.parseInt(f[i]) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static ItemStack stackOf(String id) {
        Identifier parsed = Identifier.tryParse(id);
        if (parsed == null || !Registries.ITEM.containsId(parsed)) {
            return new ItemStack(Items.PAPER);
        }
        return new ItemStack(Registries.ITEM.get(parsed));
    }

    private int panelX() {
        return (width - PANEL_W) / 2;
    }

    private int panelY() {
        return (height - PANEL_H) / 2;
    }

    /** Altura de uma obra, contando o painel que abre quando ela está selecionada. */
    private int heightOf(int i) {
        if (i != selected) {
            return ROW_STEP;
        }
        return ROW_STEP + 16 + Math.max(1, works.get(i).builders().size()) * SUB_H;
    }

    private int contentHeight() {
        int h = 0;
        for (int i = 0; i < works.size(); i++) {
            h += heightOf(i);
        }
        return h;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight() - LIST_H + 2);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        int px = panelX();
        int py = panelY();
        Gui.panel(ctx, px, py, PANEL_W, PANEL_H);

        ctx.drawText(textRenderer, title, px + 6, py + 7, Gui.TEXT, false);
        ctx.drawText(textRenderer, Text.translatable("screen.villageexpansion.report_count", workCount),
                px + 6, py + 21, INK_DIM, false);

        Gui.sunken(ctx, px + BOX_X, py + BOX_Y, BOX_W, BOX_H, Gui.SLOT);
        ctx.drawTexture(ICONS, px + BOX_X + 2, py + BOX_Y + 2, HEAD_U, HEAD_V, 16, 16);
        ctx.drawText(textRenderer, "x" + builderCount, px + BOX_X + 24, py + BOX_Y + 6, 0xFFFFFF, true);

        boolean overMine = inBox(mouseX, mouseY, px + MINE_X, py + MINE_Y, MINE_S, MINE_S);
        Gui.button(ctx, px + MINE_X, py + MINE_Y, MINE_S, MINE_S, overMine);
        ctx.drawItem(new ItemStack(Items.IRON_PICKAXE), px + MINE_X + 5, py + MINE_Y + 5);

        Gui.sunken(ctx, px + LIST_X, py + LIST_Y, LIST_W, LIST_H, Gui.LIST_BG, Gui.LIST_LO, Gui.ROW_HI);
        drawList(ctx, px, py, mouseX, mouseY);
        int max = maxScroll();
        Gui.scrollbar(ctx, px + SCROLL_X, py + LIST_Y, SCROLL_W, LIST_H, 15,
                max == 0 ? 0f : (float) scroll / max, max > 0);

        ctx.drawText(textRenderer, Text.translatable("screen.villageexpansion.report_hint"),
                px + 6, py + 186, INK_DIM, false);

        super.render(ctx, mouseX, mouseY, delta);
        tooltips(ctx, px, py, mouseX, mouseY);
    }

    private void drawList(DrawContext ctx, int px, int py, int mouseX, int mouseY) {
        int x = px + ROW_X;
        int top = py + LIST_Y + 1;
        ctx.enableScissor(px + LIST_X + 1, top, px + LIST_X + LIST_W - 1, py + LIST_Y + LIST_H - 1);
        int y = top - scroll;
        for (int i = 0; i < works.size(); i++) {
            int h = heightOf(i);
            if (y + h >= top && y <= top + LIST_H) {
                drawWork(ctx, i, x, y, mouseX, mouseY);
            }
            y += h;
        }
        ctx.disableScissor();
    }

    private void drawWork(DrawContext ctx, int i, int x, int y, int mouseX, int mouseY) {
        Work w = works.get(i);
        boolean sel = i == selected;
        if (sel) {
            Gui.raised(ctx, x, y, ROW_W, ROW_H, Gui.SEL, Gui.SEL_HI, Gui.SEL_LO);
        } else {
            boolean over = overRow(i, mouseX, mouseY);
            Gui.raised(ctx, x, y, ROW_W, ROW_H, over ? Gui.ROW_HOVER : Gui.ROW, Gui.ROW_HI, Gui.ROW_LO);
        }
        ctx.drawItem(w.icon(), x + 1, y + 2);

        int ink = sel ? INK_SEL : INK;
        int right = x + ROW_W - 6;
        if (!w.requester().isEmpty()) {
            ctx.drawItem(new ItemStack(Items.PLAYER_HEAD), x + ROW_W - 18, y + 2);
            right = x + ROW_W - 22;
        }
        int textY = y + (ROW_H - 8) / 2;
        if (w.running()) {
            ctx.fill(x + BAR_X, textY, x + BAR_X + BAR_W, textY + 7, BAR_BG);
            ctx.fill(x + BAR_X, textY, x + BAR_X + BAR_W * w.percent() / 100, textY + 7, BAR_FG);
            ctx.drawText(textRenderer, w.percent() + "%", x + PCT_X, textY, ink, false);
            drawTrimmed(ctx, w.name(), x + 20, textY, BAR_X - 24, ink);
        } else {
            int sw = textRenderer.getWidth(w.status());
            ctx.drawText(textRenderer, w.status(), right - sw, textY, sel ? INK_SEL : INK_DIM, false);
            drawTrimmed(ctx, w.name(), x + 20, textY, right - sw - (x + 20) - 6, ink);
        }
        if (sel) {
            drawDetails(ctx, w, x, y + ROW_STEP);
        }
    }

    /** Escreve o texto encurtado no espaço que sobra: nada passa por cima da barra nem vaza da linha. */
    private void drawTrimmed(DrawContext ctx, Text text, int x, int y, int room, int color) {
        Text shown = text;
        if (room > 8 && textRenderer.getWidth(shown) > room) {
            shown = Text.literal(textRenderer.trimToWidth(text.getString(), room - 6) + "...");
        }
        ctx.drawText(textRenderer, shown, x, y, color, false);
    }

    private void drawDetails(DrawContext ctx, Work w, int x, int y) {
        int n = Math.max(1, w.builders().size());
        int h = 16 + n * SUB_H;
        ctx.fill(x, y, x + ROW_W, y + h, Gui.SUB_BG);
        String counter = w.done() + "/" + w.total() + " - " + w.status().getString();
        int cw = textRenderer.getWidth(counter);
        ctx.drawText(textRenderer, counter, x + ROW_W - 8 - cw, y + 5, TEAL, false);
        int ly = y + 16;
        if (w.builders().isEmpty()) {
            ctx.drawText(textRenderer, Text.translatable("screen.villageexpansion.report_nobody"),
                    x + 30, ly + 5, INK_DIM, false);
            return;
        }
        for (Builder b : w.builders()) {
            ctx.fill(x + 4, ly + 6, x + 8, ly + 10, 0xFF4FD0D0);
            ctx.drawTexture(ICONS, x + 11, ly + 1, HEAD_U, HEAD_V, 16, 16);
            drawTrimmed(ctx, b.task(), x + 30, ly + 5, ROW_W - 30 - 10, 0xFFFFFF);
            ly += SUB_H;
        }
    }

    private boolean overRow(int i, double mouseX, double mouseY) {
        int x = panelX() + ROW_X;
        int top = panelY() + LIST_Y + 1;
        if (mouseX < x || mouseX >= x + ROW_W || mouseY < top || mouseY >= top + LIST_H - 2) {
            return false;
        }
        int y = top - scroll;
        for (int k = 0; k < works.size(); k++) {
            if (k == i) {
                return mouseY >= y && mouseY < y + ROW_H;
            }
            y += heightOf(k);
        }
        return false;
    }

    private void tooltips(DrawContext ctx, int px, int py, int mouseX, int mouseY) {
        if (inBox(mouseX, mouseY, px + MINE_X, py + MINE_Y, MINE_S, MINE_S)) {
            ctx.drawTooltip(textRenderer, mineTooltip(), mouseX, mouseY);
            return;
        }
        if (inBox(mouseX, mouseY, px + BOX_X, py + BOX_Y, BOX_W, BOX_H)) {
            ctx.drawTooltip(textRenderer,
                    List.of(Text.translatable("screen.villageexpansion.report_builders", builderCount)),
                    mouseX, mouseY);
            return;
        }
        int x = px + ROW_X;
        int top = py + LIST_Y + 1;
        if (mouseX < x || mouseX >= x + ROW_W || mouseY < top || mouseY >= top + LIST_H - 2) {
            return;
        }
        int y = top - scroll;
        for (int i = 0; i < works.size(); i++) {
            Work w = works.get(i);
            if (mouseY >= y && mouseY < y + ROW_H && !w.requester().isEmpty()
                    && mouseX >= x + ROW_W - 18) {
                ctx.drawTooltip(textRenderer,
                        List.of(Text.translatable("screen.villageexpansion.ordered_by", w.requester())),
                        mouseX, mouseY);
                return;
            }
            y += heightOf(i);
        }
    }

    private List<Text> mineTooltip() {
        List<Text> out = new ArrayList<>();
        out.add(Text.translatable("screen.villageexpansion.mine_title").formatted(Formatting.AQUA));
        if (!mine.exists()) {
            out.add(Text.translatable("screen.villageexpansion.mine_none").formatted(Formatting.GRAY));
            return out;
        }
        out.add(Text.translatable("screen.villageexpansion.mine_at", mine.x(), mine.y(), mine.z())
                .formatted(Formatting.GRAY));
        out.add(Text.translatable("screen.villageexpansion.mine_levels", mine.levels())
                .formatted(Formatting.GRAY));
        out.add(Text.translatable("screen.villageexpansion.mine_corridors", mine.corridors())
                .formatted(Formatting.GRAY));
        out.add(Text.translatable("screen.villageexpansion.mine_deepest", mine.deepest())
                .formatted(Formatting.GRAY));
        out.add(Text.translatable("screen.villageexpansion.mine_dug", mine.percent() + "%")
                .formatted(Formatting.GRAY));
        if (!mine.entranceDone()) {
            out.add(Text.translatable("screen.villageexpansion.mine_entrance")
                    .formatted(Formatting.DARK_GRAY));
        }
        return out;
    }

    private static boolean inBox(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = panelX() + ROW_X;
        int top = panelY() + LIST_Y + 1;
        if (mouseX >= x && mouseX < x + ROW_W && mouseY >= top && mouseY < top + LIST_H - 2) {
            int y = top - scroll;
            for (int i = 0; i < works.size(); i++) {
                if (mouseY >= y && mouseY < y + ROW_H) {
                    selected = selected == i ? -1 : i;
                    scroll = Math.min(scroll, maxScroll());
                    return true;
                }
                y += heightOf(i);
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (vertical * 12)));
        return true;
    }
}
