package dev.villageexpansion.ai;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.core.PlanCatalog;
import dev.villageexpansion.item.BlueprintItem;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.PlacedPlans;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Obra encomendada pelo jogador com uma Planta de Obra. Usa a mesma fila das obras que a vila decide sozinha,
 * mas o lugar e a altura são escolha de quem colocou a planta — e o terreno pode estar torto, porque os
 * construtores nivelam antes de levantar parede.
 */
public final class SiteCommission {
    private SiteCommission() {
    }

    /**
     * Põe a obra na fila e deixa o plano no chão marcando o lugar.
     *
     * @param ground bloco de ar logo acima do chão clicado
     * @return null se entrou na fila, ou o motivo da recusa.
     */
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
        BlockState here = world.getBlockState(ground);
        if (!here.isAir() && !here.isReplaceable()) {
            return "tem bloco nesse lugar: a planta precisa de espaço livre no chão";
        }
        BlockPos floor = ground.down();
        BlockState floorState = world.getBlockState(floor);
        if (!floorState.isSideSolidFullSquare(world, floor, net.minecraft.util.math.Direction.UP)) {
            return "a planta precisa de chão firme embaixo";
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
        int levelY = ground.getY();
        List<Project> existing = data.projectsOf(vil.id);
        String problem = SitePlanner.commissionProblem(world, ground, bp, existing, levelY);
        if (problem != null) {
            return problem;
        }
        BlockPos origin = new BlockPos(ground.getX() - bp.sizeX / 2, levelY, ground.getZ() - bp.sizeZ / 2);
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
        p.levelBlock = Registries.BLOCK.getId(floorState.getBlock()).toString();
        p.planId = plan.id();
        data.put(p);

        world.setBlockState(ground, ModContent.BLUEPRINT_PLAN.getDefaultState());
        PlacedPlans.get(world).put(ground, p.id);
        ModConfig.LOG.info("Obra encomendada por {} em {} ({}), nivelar em y={} com {}",
                p.requesterName, origin, tpl, levelY, p.levelBlock);
        return null;
    }

    /**
     * Alguém quebrou o plano no chão. A obra sai da fila; o papel só volta se nada tiver sido feito ainda.
     * Se o mod é quem está tirando o plano, o registro já saiu antes e este método não faz nada.
     */
    public static void onPlanBroken(ServerWorld world, BlockPos pos) {
        UUID id = PlacedPlans.get(world).remove(pos);
        if (id == null) {
            return;
        }
        BuilderSavedData data = BuilderSavedData.get(world);
        Project p = data.project(id);
        if (p == null) {
            return;
        }
        boolean started = p.started();
        PlanCatalog.Entry plan = planOf(p);
        data.removeProject(id);
        BuilderManager.release(world, id);
        if (!started && plan != null) {
            ItemStack back = BlueprintItem.of(plan);
            Block.dropStack(world, pos, back);
        }
        ModConfig.LOG.info("Plano quebrado em {}: obra cancelada ({})", pos,
                started ? "já tinha começado, papel perdido" : "papel devolvido");
    }

    /** O mod tira o plano do chão (obra pronta, ou a construção precisa da célula): sem cancelar, sem drop. */
    public static void removePlan(ServerWorld world, Project p) {
        PlacedPlans plans = PlacedPlans.get(world);
        BlockPos at = plans.posOf(p.id);
        if (at == null) {
            return;
        }
        plans.remove(at);
        if (world.getBlockState(at).isOf(ModContent.BLUEPRINT_PLAN)) {
            world.removeBlock(at, false);
        }
    }

    /** A planta do catálogo que gerou esta obra, ou null se a vila a decidiu sozinha. */
    private static PlanCatalog.Entry planOf(Project p) {
        return PlanCatalog.byId(p.planId);
    }
}
