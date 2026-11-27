package dev.villageexpansion.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import dev.villageexpansion.ModContent;
import dev.villageexpansion.ai.BuilderController;
import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.config.ModConfig;
import java.util.Comparator;
import java.util.List;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

/** /villageexpansion builder | debug <bool> | status | reset */
public final class ModCommands {
    private ModCommands() {
    }

    public static void register(CommandDispatcher<ServerCommandSource> d) {
        d.register(CommandManager.literal("villageexpansion")
                .requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.literal("builder").executes(ctx -> makeBuilder(ctx.getSource())))
                .then(CommandManager.literal("debug").then(CommandManager.argument("enabled", BoolArgumentType.bool())
                        .executes(ctx -> {
                            ModConfig.debug = BoolArgumentType.getBool(ctx, "enabled");
                            ctx.getSource().sendFeedback(() -> Text.literal("Debug: " + ModConfig.debug), false);
                            return 1;
                        })))
                .then(CommandManager.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(CommandManager.literal("reset").executes(ctx -> reset(ctx.getSource()))));
    }

    private static VillagerEntity nearestVillager(ServerCommandSource src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        ServerWorld w = src.getWorld();
        List<VillagerEntity> l = w.getEntitiesByClass(VillagerEntity.class, p.getBoundingBox().expand(8), e -> e.isAlive());
        l.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(p)));
        return l.isEmpty() ? null : l.get(0);
    }

    private static int makeBuilder(ServerCommandSource src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (ModContent.BUILDER == null) {
            src.sendError(Text.literal("A profissão Construtor não está disponível."));
            return 0;
        }
        VillagerEntity v = nearestVillager(src);
        if (v == null) {
            src.sendError(Text.literal("Nenhum villager a até 8 blocos."));
            return 0;
        }
        v.setVillagerData(v.getVillagerData().withProfession(ModContent.BUILDER));
        v.setExperience(Math.max(1, v.getExperience()));
        v.reinitializeBrain(src.getWorld());
        src.sendFeedback(() -> Text.literal("Villager agora é Construtor."), true);
        return 1;
    }

    private static int status(ServerCommandSource src) {
        List<BuilderController> l = BuilderManager.controllers(src.getWorld());
        src.sendFeedback(() -> Text.literal("Construtores ativos: " + l.size()
                + " | receitas indexadas: " + BuilderManager.INDEX.size()
                + " | índice pronto: " + BuilderManager.INDEX.ready()), false);
        for (BuilderController c : l) {
            String s = c.describe();
            src.sendFeedback(() -> Text.literal(s), false);
        }
        return l.size();
    }

    private static int reset(ServerCommandSource src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        VillagerEntity v = nearestVillager(src);
        BuilderController c = v == null ? null : BuilderManager.controllerOf(v.getUuid());
        if (c == null) {
            src.sendError(Text.literal("Nenhum construtor a até 8 blocos."));
            return 0;
        }
        c.hardReset();
        src.sendFeedback(() -> Text.literal("Construtor reiniciado."), true);
        return 1;
    }
}
