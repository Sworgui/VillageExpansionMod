package dev.villageexpansion.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Quadro de obras da vila. Lista as obras por prioridade, com ícone; clicar numa abre embaixo dela a lista
 * de construtores e o que cada um está fazendo. É só para olhar — nada aqui muda o mundo.
 */
public class ReportScreen extends Screen {
    private record Builder(String name, String task) {
    }

    private record Work(ItemStack icon, String title, String status, int done, int total, String requester,
                        List<Builder> builders) {
    }

    private static final int W = 280;
    private static final int H = 200;
    private static final int ROW = 20;

    private final String header;
    private final List<Work> works = new ArrayList<>();
    private final Set<Integer> open = new HashSet<>();
    private int scroll;

    public ReportScreen(List<String> lines) {
        super(Text.translatable("screen.villageexpansion.report"));
        String head = "";
        Work current = null;
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            if (f.length == 0) {
                continue;
            }
            switch (f[0]) {
                case "H" -> head = Text.translatable("screen.villageexpansion.header",
                        get(f, 1), get(f, 2), get(f, 3)).getString();
                case "P" -> {
                    current = new Work(icon(get(f, 1)), get(f, 2), get(f, 3),
                            num(get(f, 4)), Math.max(1, num(get(f, 5))), get(f, 6), new ArrayList<>());
                    works.add(current);
                }
                case "B" -> {
                    if (current != null) {
                        current.builders().add(new Builder(get(f, 1), get(f, 2)));
                    }
                }
                default -> {
                    // linha desconhecida: ignora, para versões diferentes conviverem
                }
            }
        }
        this.header = head;
    }

    private static String get(String[] f, int i) {
        return i < f.length ? f[i] : "";
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static ItemStack icon(String id) {
        Identifier i = Identifier.tryParse(id);
        if (i == null || !Registries.ITEM.containsId(i)) {
            return new ItemStack(Items.PAPER);
        }
        return new ItemStack(Registries.ITEM.get(i));
    }

    private int left() {
        return (this.width - W) / 2;
    }

    private int top() {
        return (this.height - H) / 2;
    }

    /** Linhas visíveis na ordem em que são desenhadas: obra ou construtor. */
    private List<Object> flatten() {
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < works.size(); i++) {
            out.add(works.get(i));
            if (open.contains(i)) {
                out.addAll(works.get(i).builders());
            }
        }
        return out;
    }

    @Override
    public boolean shouldPause() {
        return false; // a vila continua trabalhando enquanto você olha o quadro
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = left();
        int y = top() + 34;
        List<Object> rows = flatten();
        for (int i = scroll; i < rows.size(); i++) {
            if (y > top() + H - 10) {
                break;
            }
            if (rows.get(i) instanceof Work w && mouseX >= x + 6 && mouseX <= x + W - 6
                    && mouseY >= y && mouseY <= y + ROW) {
                int idx = works.indexOf(w);
                if (!open.remove(idx)) {
                    open.add(idx);
                }
                return true;
            }
            y += rows.get(i) instanceof Work ? ROW : 12;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0, Math.min(flatten().size() - 1, scroll - (int) Math.signum(vertical)));
        return true;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = left();
        int y = top();
        ctx.fill(x, y, x + W, y + H, 0xE0101010);
        ctx.fill(x, y, x + W, y + 1, 0xFF6A6A6A);
        ctx.fill(x, y + H - 1, x + W, y + H, 0xFF6A6A6A);
        ctx.fill(x, y, x + 1, y + H, 0xFF6A6A6A);
        ctx.fill(x + W - 1, y, x + W, y + H, 0xFF6A6A6A);
        ctx.drawText(this.textRenderer, this.title, x + 8, y + 8, 0xFFFFFF, false);
        ctx.drawText(this.textRenderer, Text.literal(header), x + 8, y + 20, 0xA0A0A0, false);

        int row = top() + 34;
        List<Object> rows = flatten();
        String hover = null;
        for (int i = scroll; i < rows.size(); i++) {
            if (row > top() + H - 16) {
                break;
            }
            Object o = rows.get(i);
            if (o instanceof Work w) {
                boolean on = mouseX >= x + 6 && mouseX <= x + W - 6 && mouseY >= row && mouseY <= row + ROW;
                ctx.fill(x + 5, row, x + W - 5, row + ROW - 2, on ? 0x40FFFFFF : 0x20FFFFFF);
                ctx.drawItem(w.icon(), x + 8, row + 1);
                int titleColor = w.builders().isEmpty() ? 0xBFBFBF : 0xFFFFFF;
                ctx.drawText(this.textRenderer, Text.literal(w.title()), x + 28, row + 2, titleColor, false);
                String prog = w.done() + "/" + w.total() + "  " + w.status();
                ctx.drawText(this.textRenderer, Text.literal(prog), x + 28, row + 11, 0x9A9A9A, false);
                int barX = x + W - 70;
                ctx.fill(barX, row + 7, barX + 50, row + 11, 0xFF303030);
                int fill = (int) (50.0 * Math.min(1.0, w.done() / (double) w.total()));
                ctx.fill(barX, row + 7, barX + fill, row + 11, 0xFF4CA64C);
                if (!w.requester().isEmpty()) {
                    ItemStack head = new ItemStack(Items.PLAYER_HEAD);
                    ctx.drawItem(head, x + W - 20, row + 1);
                    if (mouseX >= x + W - 20 && mouseX <= x + W - 4 && mouseY >= row && mouseY <= row + 16) {
                        hover = Text.translatable("screen.villageexpansion.requested_by",
                                w.requester()).getString();
                    }
                }
                row += ROW;
            } else if (o instanceof Builder b) {
                ctx.drawText(this.textRenderer, Text.literal("• " + b.name()), x + 32, row, 0x7FB2E5, false);
                ctx.drawText(this.textRenderer, Text.literal(b.task()), x + 120, row, 0xBFBFBF, false);
                row += 12;
            }
        }
        if (works.isEmpty()) {
            ctx.drawText(this.textRenderer, Text.translatable("screen.villageexpansion.no_works"),
                    x + 8, top() + 40, 0x9A9A9A, false);
        }
        ctx.drawText(this.textRenderer, Text.translatable("screen.villageexpansion.hint"),
                x + 8, top() + H - 12, 0x6A6A6A, false);
        if (hover != null) {
            ctx.drawTooltip(this.textRenderer, Text.literal(hover), mouseX, mouseY);
        }
    }
}
