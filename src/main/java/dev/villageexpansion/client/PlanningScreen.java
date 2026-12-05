package dev.villageexpansion.client;

import dev.villageexpansion.net.ModNet;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Mesa de Planejamento. Como na mesa de encantamento, o que está escrito não se lê: um rabisco em alfabeto
 * galáctico e, embaixo, uma dica do tipo de obra. Só depois de pegar a planta é que se sabe o que saiu.
 */
public class PlanningScreen extends Screen {
    private record Offer(String id, int redstone, String hintKey, String scribble, boolean affordable) {
    }

    private static final int W = 230;
    private static final int H = 150;
    private static final int ROW = 34;

    private final BlockPos table;
    private final List<Offer> offers = new ArrayList<>();

    public PlanningScreen(BlockPos table, List<String> lines) {
        super(Text.translatable("screen.villageexpansion.planning"));
        this.table = table;
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            if (f.length < 5) {
                continue;
            }
            int cost;
            try {
                cost = Integer.parseInt(f[1].trim());
            } catch (NumberFormatException e) {
                cost = 0;
            }
            offers.add(new Offer(f[0], cost, f[2], f[3], "1".equals(f[4])));
        }
    }

    private int left() {
        return (this.width - W) / 2;
    }

    private int top() {
        return (this.height - H) / 2;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = left();
        int y = top() + 28;
        for (int i = 0; i < offers.size(); i++) {
            if (mouseX >= x + 6 && mouseX <= x + W - 6 && mouseY >= y && mouseY <= y + ROW - 4) {
                if (offers.get(i).affordable()) {
                    ClientPlayNetworking.send(new ModNet.PlanPickC2S(table, i));
                    this.close();
                }
                return true;
            }
            y += ROW;
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
        ctx.drawText(this.textRenderer, Text.translatable("screen.villageexpansion.planning_cost"),
                x + 8, y + 18, 0x9A9A9A, false);

        int row = y + 28;
        Style galactic = Style.EMPTY.withFont(Identifier.ofVanilla("alt"));
        for (Offer o : offers) {
            boolean on = mouseX >= x + 6 && mouseX <= x + W - 6 && mouseY >= row && mouseY <= row + ROW - 4;
            int bg = !o.affordable() ? 0x18FFFFFF : on ? 0x50FFFFFF : 0x28FFFFFF;
            ctx.fill(x + 5, row, x + W - 5, row + ROW - 6, bg);
            int color = o.affordable() ? 0xD8D8FF : 0x686868;
            ctx.drawText(this.textRenderer, Text.literal(o.scribble()).setStyle(galactic),
                    x + 10, row + 4, color, false);
            ctx.drawText(this.textRenderer, Text.translatable(o.hintKey()),
                    x + 10, row + 16, o.affordable() ? 0x9A9A9A : 0x5A5A5A, false);
            ctx.drawItem(new ItemStack(Items.REDSTONE), x + W - 44, row + 6);
            ctx.drawText(this.textRenderer, Text.literal("x" + o.redstone()),
                    x + W - 26, row + 10, o.affordable() ? 0xFF8A8A : 0x7A4A4A, false);
            row += ROW;
        }
        if (offers.isEmpty()) {
            ctx.drawText(this.textRenderer, Text.translatable("screen.villageexpansion.planning_empty"),
                    x + 8, y + 34, 0x9A9A9A, false);
        }
    }
}
