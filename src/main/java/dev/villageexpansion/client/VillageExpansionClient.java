package dev.villageexpansion.client;

import dev.villageexpansion.net.ModNet;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.MerchantScreen;
import net.minecraft.text.Text;

/**
 * Lado do cliente: as telas da Mesa do Construtor e da Mesa de Planejamento, o destaque da Planta de Obra e
 * a linha com a tarefa do construtor embaixo da tela de troca.
 */
public final class VillageExpansionClient implements ClientModInitializer {
    /** Tarefa do construtor com quem se está negociando (mandada pelo servidor durante a troca). */
    private static String tradeTask = "";

    public static String tradeTask() {
        return tradeTask;
    }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(ModNet.ReportS2C.ID, (payload, context) ->
                context.client().execute(() ->
                        context.client().setScreen(new ReportScreen(payload.lines()))));

        ClientPlayNetworking.registerGlobalReceiver(ModNet.PlanOptionsS2C.ID, (payload, context) ->
                context.client().execute(() ->
                        context.client().setScreen(new PlanningScreen(payload.table(), payload.lines()))));

        ClientPlayNetworking.registerGlobalReceiver(ModNet.TaskHintS2C.ID, (payload, context) ->
                context.client().execute(() -> tradeTask = payload.text()));

        PlanHighlight.register();

        // uma linha embaixo da tela de troca dizendo o que o construtor estava fazendo
        ScreenEvents.BEFORE_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof MerchantScreen)) {
                return;
            }
            ScreenEvents.afterRender(screen).register((s, ctx, mouseX, mouseY, delta) -> {
                if (tradeTask.isEmpty()) {
                    return;
                }
                MinecraftClient mc = MinecraftClient.getInstance();
                Text line = Text.translatable("screen.villageexpansion.trade_task", tradeTask);
                int tw = mc.textRenderer.getWidth(line);
                int x = (s.width - tw) / 2;
                int y = s.height / 2 + 90;
                ctx.fill(x - 4, y - 3, x + tw + 4, y + 11, 0xC0101010);
                ctx.drawText(mc.textRenderer, line, x, y, 0xC8C8C8, false);
            });
            ScreenEvents.remove(screen).register(s -> tradeTask = "");
        });
    }
}
