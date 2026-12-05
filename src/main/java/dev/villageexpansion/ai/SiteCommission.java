package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.core.PlanCatalog;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Obra encomendada pelo jogador com uma Planta de Obra. Usa o mesmo caminho das obras que a vila decide
 * sozinha — mesma validação de terreno, mesma fila — só que o lugar é escolhido por quem colocou a planta,
 * e a obra fica marcada com o nome de quem pediu.
 */
public final class SiteCommission {
    private SiteCommission() {
    }

    /** @return null se a obra entrou na fila, ou o motivo da recusa. */
    public static String commission(ServerWorld world, ServerPlayerEntity player, BlockPos ground,
                                    PlanCatalog.Entry plan) {
        BuilderSavedData data = BuilderSavedData.get(world);
        VillageRecord vil = null;
        double best = Double.MAX_VALUE;
        for (VillageRecord v : data.villages()) {
            double d = v.center.getSquaredDistance(ground);
            if (d < best) {
                best = d;
                vil = v;
            }
        }
        double reach = Math.pow(ModConfig.maxVillageRadius + 48.0, 2);
        if (vil == null || best > reach) {
            return "não há vila com construtores por perto para assumir esta obra";
        }
        BiomePalette.Entry pal = BiomeResolver.palette(world, ground);
        long seed = ground.asLong();
        String tpl = null;
        Blueprint bp = null;
        int rot = 0;
        for (int r = 0; r < 4 && bp == null; r++) {
            rot = (int) ((seed + r) & 3);
            String direct = "minecraft:village/" + pal.style() + "/houses/" + pal.style() + "_" + plan.suffix();
            Blueprint b = Blueprint.load(world, direct, rot, pal.wood());
            if (b != null) {
                tpl = direct;
                bp = b;
                break;
            }
            // o estilo do bioma pode não ter esse modelo: cai para outro do mesmo tipo
            String alt = HouseTemplates.pick(world, pal.style(), rot, pal.wood(), seed + r, plan.job());
            if (alt != null) {
                b = Blueprint.load(world, alt, rot, pal.wood());
                if (b != null) {
                    tpl = alt;
                    bp = b;
                }
            }
        }
        if (bp == null) {
            return "não existe modelo dessa obra para este bioma";
        }
        List<Project> existing = data.projectsOf(vil.id);
        BlockPos origin = SitePlanner.evaluate(world, ground, bp, existing, List.of());
        if (origin == null) {
            return "o terreno aqui não serve: precisa estar plano, livre e a "
                    + ModConfig.minBuildingGap + " blocos de outra construção";
        }
        Project p = new Project(UUID.randomUUID());
        p.villageId = vil.id;
        p.kind = plan.job() ? Project.Kind.JOB : Project.Kind.HOUSE;
        p.origin = origin;
        p.rotation = rot;
        p.templateId = tpl;
        p.biome = BiomeResolver.biomeId(world, origin);
        p.style = pal.style();
        p.wood = pal.wood();
        p.sizeX = bp.sizeX;
        p.sizeY = bp.sizeY;
        p.sizeZ = bp.sizeZ;
        p.total = bp.size();
        p.bpVersion = Blueprint.ORDER_VERSION;
        p.requester = player.getUuid();
        p.requesterName = player.getGameProfile().getName();
        data.put(p);
        ModConfig.LOG.info("Obra encomendada por {} em {} ({})", p.requesterName, origin, tpl);
        return null;
    }
}
