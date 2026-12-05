package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.PathGrid;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

/**
 * Caminhos no padrão vanilla: as ruas das vilas de planície, savana, taiga e neve são de <i>dirt path</i> sobre
 * terra/grama (feito com pá, sem material), e as de deserto são de <i>smooth sandstone</i>. O traçado segue o
 * relevo, desvia das casas e deixa pequenas falhas de grama, como as ruas geradas pelo jogo.
 */
final class PathBuild {
    private PathBuild() {
    }

    static final int MAX_CELLS = 160;
    static final int MAX_CELLS_PAID = 64;

    static boolean desert(String style) {
        return "desert".equals(style);
    }

    static BlockState state(String style) {
        return desert(style) ? Blocks.SMOOTH_SANDSTONE.getDefaultState() : Blocks.DIRT_PATH.getDefaultState();
    }

    /** Item gasto por célula (null = de graça, só a pá). */
    static String item(String style) {
        return desert(style) ? Registries.ITEM.getId(Blocks.SMOOTH_SANDSTONE.asItem()).toString() : null;
    }

    /** O bloco de chão aceita virar caminho? (o jogo também só troca grama, terra, areia e arenito) */
    static boolean convertible(BlockState s, String style) {
        if (desert(style)) {
            return s.isIn(BlockTags.SAND) || s.isOf(Blocks.SANDSTONE) || s.isOf(Blocks.RED_SANDSTONE)
                    || s.isOf(Blocks.SMOOTH_SANDSTONE) || s.isIn(BlockTags.DIRT);
        }
        return s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.DIRT) || s.isOf(Blocks.COARSE_DIRT)
                || s.isOf(Blocks.PODZOL) || s.isOf(Blocks.MYCELIUM) || s.isOf(Blocks.ROOTED_DIRT);
    }

    static boolean isPath(BlockState s, String style) {
        return s.isOf(Blocks.DIRT_PATH) || s.isOf(Blocks.SMOOTH_SANDSTONE) && desert(style);
    }

    /** Colunas dentro de uma obra (casa/sino) não podem receber caminho. */
    private static boolean insideProject(List<Project> projects, int x, int z) {
        for (Project p : projects) {
            if (p.kind == Project.Kind.PATH || p.status == Project.Status.ABANDONED) {
                continue;
            }
            if (x >= p.origin.getX() - 1 && x <= p.origin.getX() + p.sizeX
                    && z >= p.origin.getZ() - 1 && z <= p.origin.getZ() + p.sizeZ) {
                return true;
            }
        }
        return false;
    }

    private static PathGrid.Terrain terrain(ServerWorld w, List<Project> projects, BlockPos from, BlockPos to) {
        int limit = 200;
        java.util.Map<Long, Integer> cache = new java.util.HashMap<>();
        return (x, z) -> {
            long key = (((long) x) << 32) ^ (z & 0xffffffffL);
            Integer hit = cache.get(key);
            if (hit != null) {
                return hit;
            }
            int y = height(w, projects, from, to, x, z, limit);
            cache.put(key, y);
            return y;
        };
    }

    private static int height(ServerWorld w, List<Project> projects, BlockPos from, BlockPos to,
                              int x, int z, int limit) {
        if (Math.abs(x - from.getX()) > limit || Math.abs(z - from.getZ()) > limit) {
            return Integer.MIN_VALUE;
        }
        if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) {
            return Integer.MIN_VALUE;
        }
        boolean endpoint = (x == from.getX() && z == from.getZ()) || (x == to.getX() && z == to.getZ());
        if (!endpoint && insideProject(projects, x, z)) {
            return Integer.MIN_VALUE;
        }
        int y = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos g = new BlockPos(x, y, z);
        BlockState s = w.getBlockState(g);
        if (!s.getFluidState().isEmpty() || !w.getFluidState(g.up()).isEmpty()) {
            return Integer.MIN_VALUE; // o jogo troca caminho sobre água por tábuas; aqui a rota desvia
        }
        if (!s.isSideSolidFullSquare(w, g, Direction.UP)) {
            return Integer.MIN_VALUE;
        }
        return y;
    }

    /** Célula livre em frente à porta da casa (ou a borda da obra, se não houver porta). */
    static BlockPos entrance(ServerWorld w, Project p, Blueprint bp) {
        if (bp != null && bp.doorRel != null) {
            BlockPos door = p.origin.add(bp.doorRel);
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos out = door.offset(d, 2);
                if (!insideProject(List.of(p), out.getX(), out.getZ())) {
                    int g = SitePlanner.groundY(w, out.getX(), out.getZ());
                    if (g != Integer.MIN_VALUE) {
                        return new BlockPos(out.getX(), g, out.getZ());
                    }
                }
            }
        }
        int x = p.origin.getX() + p.sizeX / 2;
        int z = p.origin.getZ() - 2;
        int g = SitePlanner.groundY(w, x, z);
        return g == Integer.MIN_VALUE ? null : new BlockPos(x, g, z);
    }

    /** Ponto de destino: o sino, ou a célula de caminho já existente mais próxima (os caminhos formam uma rede). */
    static BlockPos target(ServerWorld w, BuilderSavedData data, VillageRecord vil, BlockPos from) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (Project p : data.projectsOf(vil.id)) {
            if (p.kind == Project.Kind.PATH) {
                for (BlockPos c : p.path) {
                    double d = c.getSquaredDistance(from);
                    if (d < bd) {
                        bd = d;
                        best = c;
                    }
                }
            } else if (p.kind == Project.Kind.BELL) {
                double d = p.origin.getSquaredDistance(from);
                if (d < bd) {
                    bd = d;
                    best = p.origin;
                }
            }
        }
        if (best != null) {
            return best;
        }
        int g = SitePlanner.groundY(w, vil.center.getX(), vil.center.getZ());
        return g == Integer.MIN_VALUE ? vil.center : new BlockPos(vil.center.getX(), g, vil.center.getZ());
    }

    /**
     * Cria o projeto de caminho ligando uma obra concluída ao sino (ou à rede de caminhos).
     * Devolve null se não houver rota, se a obra não tiver entrada acessível ou se o caminho seria longo demais.
     */
    static Project create(ServerWorld w, BuilderSavedData data, VillageRecord vil, Project house, Blueprint bp) {
        BlockPos from = entrance(w, house, bp);
        if (from == null) {
            return null;
        }
        BlockPos to = target(w, data, vil, from);
        if (from.isWithinDistance(to, 2.5)) {
            return null;
        }
        List<Project> projects = data.projectsOf(vil.id);
        List<int[]> route = PathGrid.route(terrain(w, projects, from, to), from.getX(), from.getZ(),
                to.getX(), to.getZ(), 12000, 1);
        if (route.isEmpty()) {
            return null;
        }
        int cap = desert(vil.style) ? MAX_CELLS_PAID : MAX_CELLS;
        if (route.size() > cap) {
            return null;
        }
        Project p = new Project(UUID.randomUUID());
        p.villageId = vil.id;
        p.kind = Project.Kind.PATH;
        p.templateId = "villageexpansion:path";
        p.style = vil.style;
        p.origin = from;
        p.sizeX = 1;
        p.sizeY = 1;
        p.sizeZ = 1;
        p.biome = BiomeResolver.biomeId(w, from);
        for (int i = 0; i < route.size(); i++) {
            if (PathGrid.gapAt(route, i, 9)) {
                continue; // falha de grama, como nas ruas vanilla
            }
            int[] c = route.get(i);
            p.path.add(new BlockPos(c[0], c[1], c[2]));
        }
        if (p.path.isEmpty()) {
            return null;
        }
        data.put(p);
        ModConfig.LOG.info("Caminho de {} células de {} até {}", p.path.size(), from, to);
        return p;
    }

    /** Obra concluída que ainda não teve caminho tentado. */
    static Project nextWithoutPath(BuilderSavedData data, VillageRecord vil) {
        for (Project p : data.projectsOf(vil.id)) {
            if (p.kind == Project.Kind.PATH || p.status != Project.Status.COMPLETED || p.pathDone) {
                continue;
            }
            return p;
        }
        return null;
    }
}
