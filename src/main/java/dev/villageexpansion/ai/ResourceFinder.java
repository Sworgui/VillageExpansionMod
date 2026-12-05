package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.Ring;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.block.Block;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

/**
 * Busca incremental em anéis crescentes a partir de uma origem (a última posição coletada, quando existe).
 * Examina poucas colunas por tick; candidatos são avaliados por acessibilidade real (pathfinding),
 * não só pela distância em linha reta.
 */
final class ResourceFinder {
    record Found(BlockPos target, BlockPos stand) {
    }

    /** Filtro de colunas (x, z): colunas rejeitadas nem são examinadas (ex.: zona da vila). */
    interface ColumnFilter {
        boolean ok(int x, int z);
    }

    private final ServerWorld w;
    private final Set<Block> blocks;
    private final BlockPos origin;
    private final int maxRadius;
    private final Set<Long> rejected;
    private final Predicate<BlockPos> available;
    private final ColumnFilter columns;
    private boolean underground;
    private boolean outcrop;
    private final List<BlockPos> cands = new ArrayList<>();
    private int radius;
    private int k;
    private boolean exhausted;

    ResourceFinder(ServerWorld w, Set<Block> blocks, BlockPos origin, int maxRadius, Set<Long> rejected,
                   Predicate<BlockPos> available) {
        this(w, blocks, origin, maxRadius, rejected, available, null);
    }

    ResourceFinder(ServerWorld w, Set<Block> blocks, BlockPos origin, int maxRadius, Set<Long> rejected,
                   Predicate<BlockPos> available, ColumnFilter columns) {
        this.columns = columns;
        this.w = w;
        this.blocks = blocks;
        this.origin = origin;
        this.maxRadius = maxRadius;
        this.rejected = rejected;
        this.available = available;
    }

    /**
     * Modo afloramento (pedra e minérios na superfície): só aceita blocos com uma face LATERAL livre e no nível
     * da superfície. Sem isso o construtor mineraria o bloco de cima, depois o de baixo, e acabaria num poço
     * de 1x1 do qual não sai; pedra sem afloramento é assunto da mina planejada.
     */
    ResourceFinder outcrop() {
        this.outcrop = true;
        return this;
    }

    /** Modo mina: só enxerga minérios expostos ao ar e examina uma faixa vertical ao redor da origem. */
    ResourceFinder underground() {
        this.underground = true;
        return this;
    }

    BlockPos origin() {
        return origin;
    }

    boolean exhausted() {
        return exhausted && cands.isEmpty();
    }

    int radius() {
        return radius;
    }

    Found tick(VillagerEntity v, int columnBudget, int pathBudget) {
        if (!cands.isEmpty()) {
            cands.sort(java.util.Comparator.comparingDouble(p -> p.getSquaredDistance(v.getBlockPos())));
            int tries = 0;
            while (!cands.isEmpty() && tries < pathBudget) {
                BlockPos c = cands.remove(0);
                if (rejected.contains(c.asLong()) || !blocks.contains(w.getBlockState(c).getBlock())) {
                    continue;
                }
                if (!available.test(c)) {
                    rejected.add(c.asLong()); // reservado por outro, ou não é recurso natural (casa/obra)
                    continue;
                }
                tries++;
                // basta um apoio válido: quem leva o villager até lá é o Walker (etapas, desvio e escavação).
                // Exigir rota aqui descartava recurso do outro lado de um laguinho.
                BlockPos stand = Stand.find(w, v, c, ModConfig.mineReach, false, false, Set.of(), 3);
                if (stand != null) {
                    return new Found(c, stand);
                }
                rejected.add(c.asLong());
            }
            return null;
        }
        if (exhausted) {
            return null;
        }
        int bottom = w.getBottomY();
        int top = w.getTopY() - 1;
        int used = 0;
        while (used < columnBudget) {
            if (k >= Ring.columns(radius)) {
                radius++;
                k = 0;
                if (radius > maxRadius) {
                    exhausted = true;
                    return null;
                }
                if (!cands.isEmpty()) {
                    return null;
                }
                continue;
            }
            int[] d = Ring.coord(radius, k++);
            int x = origin.getX() + d[0];
            int z = origin.getZ() + d[1];
            used++;
            if (columns != null && !columns.ok(x, z)) {
                continue;
            }
            if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            int surface = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            int y0;
            int y1;
            if (underground) {
                y0 = Math.max(bottom, origin.getY() - 12);
                y1 = Math.min(top, origin.getY() + 12);
            } else {
                // a faixa acompanha a superfície DESTA coluna, não a altura da origem: assim uma árvore
                // numa colina alta (ou um afloramento numa encosta) também entra na busca
                y0 = Math.max(bottom, Math.min(origin.getY() - 4, surface - 10));
                y1 = Math.min(top, surface + 18);
            }
            for (int y = y0; y <= y1 && cands.size() < 48; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (blocks.contains(w.getBlockState(p).getBlock()) && !rejected.contains(p.asLong()) && accessible(p, surface)) {
                    cands.add(p);
                }
            }
        }
        return null;
    }

    /** Exposto ao ar ou coberto por no máximo 4 blocos (o minerador escava a cobertura). */
    private boolean accessible(BlockPos p, int surface) {
        if (outcrop) {
            return outcropExposed(p) && p.getY() >= surface - 1;
        }
        for (Direction d : Direction.values()) {
            BlockPos n = p.offset(d);
            if (w.getBlockState(n).getCollisionShape(w, n).isEmpty()) {
                return true;
            }
        }
        return !underground && surface - p.getY() <= 4;
    }

    /** Face lateral livre com espaço para o villager ficar de pé ao lado (parede de morro, pedreira natural). */
    private boolean outcropExposed(BlockPos p) {
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = p.offset(d);
            BlockPos above = n.up();
            if (w.getBlockState(n).getCollisionShape(w, n).isEmpty()
                    && w.getBlockState(above).getCollisionShape(w, above).isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
