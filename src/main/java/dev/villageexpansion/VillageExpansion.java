package dev.villageexpansion;

import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.command.ModCommands;
import dev.villageexpansion.config.ModConfig;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public final class VillageExpansion implements ModInitializer {
    @Override
    public void onInitialize() {
        ModConfig.load();
        ModContent.register();

        ServerTickEvents.END_WORLD_TICK.register(BuilderManager::onWorldTick);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resourceManager, success) -> BuilderManager.onReload());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BuilderManager.onServerStopped());
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess, environment) -> ModCommands.register(dispatcher));

        ModConfig.LOG.info("Village Expansion carregado (profissão Construtor: {})",
                ModContent.BUILDER != null ? "ok" : "INDISPONÍVEL");
    }
}
