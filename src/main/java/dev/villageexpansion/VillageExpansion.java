package dev.villageexpansion;

import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.command.ModCommands;
import dev.villageexpansion.config.ModConfig;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import dev.villageexpansion.net.ModNet;
import dev.villageexpansion.world.PlacedBlocks;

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
        ModNet.registerCommon();
        ModNet.registerServerReceivers();

        // tudo que um jogador coloca fica marcado: o construtor nunca coleta de volta
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world instanceof ServerWorld sw && !player.isSpectator()) {
                ItemStack st = player.getStackInHand(hand);
                if (st.getItem() instanceof BlockItem) {
                    BlockPos at = world.getBlockState(hit.getBlockPos()).isReplaceable()
                            ? hit.getBlockPos() : hit.getBlockPos().offset(hit.getSide());
                    PlacedBlocks.get(sw).add(at);
                }
            }
            return ActionResult.PASS;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (world instanceof ServerWorld sw) {
                PlacedBlocks.get(sw).remove(pos);
            }
        });

        ModConfig.LOG.info("Village Expansion carregado (profissão Construtor: {})",
                ModContent.BUILDER != null ? "ok" : "INDISPONÍVEL");
    }
}
