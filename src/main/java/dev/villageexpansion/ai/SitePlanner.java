package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.PlacedBlocks;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.Collection;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

/** Escolha de terreno: espiral ao redor do centro da vila, plano, firme, sem água e sem sobrepor outros projetos. */
final class SitePlanner {
    private SitePlanner() {
    }

    /** Até onde as construções da vila chegam, a partir do centro (0 se nada foi construído ainda). */
    static int spread(BuilderSavedData data, VillageRecord vil) {
        int r = 0;
        for (Project p : data.projectsOf(vil.id)) {
            if (p.kind == Project.Kind.PATH || p.status == Project.Status.ABANDONED) {
                continue;
            }
            int dx = Math.max(Math.abs(p.origin.getX() - vil.center.getX()),
                    Math.abs(p.origin.getX() + p.sizeX - vil.center.getX()));
            int dz = Math.max(Math.abs(p.origin.getZ() - vil.center.getZ()),
                    Math.abs(p.origin.getZ() + p.sizeZ - vil.center.getZ()));
            r = Math.max(r, (int) Math.ceil(Math.hypot(dx, dz)));
        }
        return r;
    }

    static BlockPos candidate(BlockPos center, int index, long seed) {
        int ring = 1 + index / 8;
        double angle = Math.toRadians((index % 8) * 45.0 + ((ring * 17 + seed) % 45));
        int r = 9 + ring * 7;
        return new BlockPos(center.getX() + (int) Math.round(Math.cos(angle) * r), center.getY(),
                center.getZ() + (int) Math.round(Math.sin(angle) * r));
    }

    static boolean loaded(ServerWorld w, int x, int z) {
        return w.getChunkManager().isChunkLoaded(x >> 4, z >> 4);
    }

    /** Y do bloco de chão da coluna, ou Integer.MIN_VALUE se inadequada. */
    static int groundY(ServerWorld w, int x, int z) {
        if (!loaded(w, x, z)) {
            return Integer.MIN_VALUE;
        }
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos g = new BlockPos(x, top - 1, z);
        BlockState s = w.getBlockState(g);
        if (!s.getFluidState().isEmpty() || !s.isSideSolidFullSquare(w, g, Direction.UP)) {
            return Integer.MIN_VALUE;
        }
        return top - 1;
    }

    /**
     * O volume da obra (com 1 bloco de margem) só pode conter ar, vegetação, árvores, terra, pedra, areia ou neve.
     * Qualquer outra coisa (tábuas, pedregulho, vidro, portas, cercas...) indica uma construção existente.
     */
    private static boolean clear(ServerWorld w, int ox, int oz, int sx, int sz, int groundY, int sizeY) {
        int top = Math.min(sizeY, 12);
        for (int x = ox - 1; x <= ox + sx; x++) {
            for (int z = oz - 1; z <= oz + sz; z++) {
                if (!loaded(w, x, z)) {
                    return false;
                }
                for (int y = groundY + 1; y <= groundY + top; y++) {
                    BlockState s = w.getBlockState(new BlockPos(x, y, z));
                    if (s.isAir() || s.isReplaceable() || s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS)
                            || s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.BASE_STONE_OVERWORLD)
                            || s.isIn(BlockTags.SAND) || s.isIn(BlockTags.SNOW)
                            || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.CLAY)) {
                        continue;
                    }
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Origem (canto mínimo) do projeto se o terreno servir; null caso contrário. A vila cresce por distância:
     * a obra nova precisa ficar a {@code ModConfig.minBuildingGap} blocos de qualquer construção da vila
     * ({@code existing}) e dos pontos em {@code keepAway} (entrada da mina, cascalheira).
     */
    static BlockPos evaluate(ServerWorld w, BlockPos center, Blueprint bp, Collection<Project> existing,
                             List<BlockPos> keepAway) {
        int sx = bp.sizeX;
        int sz = bp.sizeZ;
        int ox = center.getX() - sx / 2;
        int oz = center.getZ() - sz / 2;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int[] xs = {-1, sx / 2, sx};
        int[] zs = {-1, sz / 2, sz};
        for (int dx : xs) {
            for (int dz : zs) {
                int g = groundY(w, ox + dx, oz + dz);
                if (g == Integer.MIN_VALUE) {
                    return null;
                }
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        if (max - min > 2) {
            return null;
        }
        if (!clear(w, ox, oz, sx, sz, min, bp.sizeY)) {
            return null;
        }
        BlockPos origin = new BlockPos(ox, min, oz);
        if (ModConfig.protectPlayerBuilds
                && PlacedBlocks.get(w).anyNear(origin.add(sx / 2, 0, sz / 2), Math.max(sx, sz) + 6)) {
            return null; // tem construção de jogador aqui perto: a vila não invade
        }
        int gap = ModConfig.minBuildingGap;
        Project probe = new Project(java.util.UUID.randomUUID());
        probe.origin = origin;
        probe.sizeX = sx;
        probe.sizeZ = sz;
        for (Project o : existing) {
            if (o.status == Project.Status.ABANDONED || o.kind == Project.Kind.PATH) {
                continue; // caminhos encostam nas casas de propósito
            }
            if (probe.overlaps(o, gap)) {
                return null;
            }
        }
        for (BlockPos k : keepAway) {
            if (k.getX() >= ox - gap && k.getX() <= ox + sx + gap
                    && k.getZ() >= oz - gap && k.getZ() <= oz + sz + gap) {
                return null;
            }
        }
        return origin;
    }

    /**
     * Terreno de uma obra <em>encomendada</em>. Aqui o jogador escolhe o lugar e a altura, então o terreno não
     * precisa estar plano: basta não ter desnível demais ({@link ModConfig#maxLevelDiff}) e não ter construção
     * no caminho. Quem deixa o chão plano depois são os construtores.
     *
     * @return null se serve; caso contrário, o motivo da recusa, já em português.
     */
    static String commissionProblem(ServerWorld w, BlockPos center, Blueprint bp, Collection<Project> existing,
                                    int levelY) {
        int sx = bp.sizeX;
        int sz = bp.sizeZ;
        int ox = center.getX() - sx / 2;
        int oz = center.getZ() - sz / 2;
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int x = ox - 1; x <= ox + sx; x++) {
            for (int z = oz - 1; z <= oz + sz; z++) {
                if (!loaded(w, x, z)) {
                    return "esse pedaço do mundo ainda não carregou: chegue mais perto";
                }
                int g = surfaceY(w, x, z);
                if (g == Integer.MIN_VALUE) {
                    return "tem água ou vão aberto dentro da área da obra";
                }
                lowest = Math.min(lowest, g);
                highest = Math.max(highest, g);
            }
        }
        int max = ModConfig.maxLevelDiff;
        if (highest - levelY > max || levelY - lowest > max) {
            return "o terreno é acidentado demais aqui: mais de " + max
                    + " blocos de desnível em relação à planta";
        }
        if (!clearOfBuildings(w, ox, oz, sx, sz, Math.max(levelY, highest), bp.sizeY)) {
            return "tem construção no caminho dentro da área da obra";
        }
        BlockPos origin = new BlockPos(ox, levelY, oz);
        if (ModConfig.protectPlayerBuilds
                && PlacedBlocks.get(w).anyNear(origin.add(sx / 2, 0, sz / 2), Math.max(sx, sz) + 6)) {
            return "tem construção de jogador aqui perto: escolha outro lugar";
        }
        int gap = ModConfig.minBuildingGap;
        Project probe = new Project(java.util.UUID.randomUUID());
        probe.origin = origin;
        probe.sizeX = sx;
        probe.sizeZ = sz;
        for (Project o : existing) {
            if (o.status == Project.Status.ABANDONED || o.kind == Project.Kind.PATH) {
                continue;
            }
            if (probe.overlaps(o, gap)) {
                return "muito perto de outra construção da vila (mínimo de " + gap + " blocos)";
            }
        }
        return null;
    }

    /** Y do topo sólido da coluna, aceitando terreno irregular (sem exigir que esteja plano). */
    private static int surfaceY(ServerWorld w, int x, int z) {
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
        for (int y = top - 1; y >= top - 8; y--) {
            BlockPos g = new BlockPos(x, y, z);
            BlockState s = w.getBlockState(g);
            if (!s.getFluidState().isEmpty()) {
                return Integer.MIN_VALUE;
            }
            if (s.isSideSolidFullSquare(w, g, Direction.UP)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * Só procura construção: terra, pedra, areia e vegetação podem estar no caminho, porque o nivelamento
     * tira ou põe o que for preciso.
     */
    private static boolean clearOfBuildings(ServerWorld w, int ox, int oz, int sx, int sz, int fromY, int sizeY) {
        int top = Math.min(sizeY, 12);
        for (int x = ox - 1; x <= ox + sx; x++) {
            for (int z = oz - 1; z <= oz + sz; z++) {
                for (int y = fromY + 1; y <= fromY + top; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    BlockState s = w.getBlockState(at);
                    if (s.isAir() || s.isReplaceable() || s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS)
                            || s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.BASE_STONE_OVERWORLD)
                            || s.isIn(BlockTags.SAND) || s.isIn(BlockTags.SNOW)
                            || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.CLAY)) {
                        continue;
                    }
                    return false;
                }
            }
        }
        return true;
    }
}
