package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Traçado de caminhos na superfície (A* puro, sem Minecraft): segue o relevo, sobe no máximo
 * {@code maxClimb} por passo, evita colunas proibidas (casas, água) e prefere linhas retas,
 * como as ruas das vilas vanilla.
 */
public final class PathGrid {
    private PathGrid() {
    }

    public interface Terrain {
        /** Y do bloco de chão da coluna, ou Integer.MIN_VALUE se não serve para caminho. */
        int height(int x, int z);
    }

    private record Node(int x, int z, int g, int f, int dir) {
    }

    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};

    private static long key(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
    }

    private static int dist(int x, int z, int x1, int z1) {
        return Math.abs(x - x1) + Math.abs(z - z1);
    }

    /**
     * Rota de (x0,z0) até uma célula a um passo de (x1,z1). Devolve {x, y, z} por célula (sem a origem),
     * ou lista vazia se não houver rota dentro de {@code maxNodes} colunas examinadas.
     */
    public static List<int[]> route(Terrain t, int x0, int z0, int x1, int z1, int maxNodes, int maxClimb) {
        int y0 = t.height(x0, z0);
        if (y0 == Integer.MIN_VALUE) {
            return List.of();
        }
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Integer.compare(a.f(), b.f()));
        Map<Long, Long> from = new HashMap<>();
        Map<Long, Integer> best = new HashMap<>();
        open.add(new Node(x0, z0, 0, dist(x0, z0, x1, z1), -1));
        best.put(key(x0, z0), 0);
        int examined = 0;
        while (!open.isEmpty() && examined++ < maxNodes) {
            Node n = open.poll();
            if (dist(n.x(), n.z(), x1, z1) <= 1) {
                return rebuild(t, from, x0, z0, n.x(), n.z());
            }
            Integer known = best.get(key(n.x(), n.z()));
            if (known != null && known < n.g()) {
                continue;
            }
            int y = t.height(n.x(), n.z());
            for (int d = 0; d < 4; d++) {
                int nx = n.x() + DX[d];
                int nz = n.z() + DZ[d];
                int ny = t.height(nx, nz);
                if (ny == Integer.MIN_VALUE) {
                    continue;
                }
                if (Math.abs(ny - y) > maxClimb) {
                    continue;
                }
                int step = 10 + Math.abs(ny - y) * 8 + (n.dir() >= 0 && n.dir() != d ? 3 : 0);
                int g = n.g() + step;
                long k = key(nx, nz);
                Integer cur = best.get(k);
                if (cur != null && cur <= g) {
                    continue;
                }
                best.put(k, g);
                from.put(k, key(n.x(), n.z()));
                open.add(new Node(nx, nz, g, g + dist(nx, nz, x1, z1) * 10, d));
            }
        }
        return List.of();
    }

    private static List<int[]> rebuild(Terrain t, Map<Long, Long> from, int x0, int z0, int ex, int ez) {
        List<int[]> out = new ArrayList<>();
        int x = ex;
        int z = ez;
        for (int guard = 0; guard < 4096; guard++) {
            out.add(0, new int[]{x, t.height(x, z), z});
            if (x == x0 && z == z0) {
                break;
            }
            Long p = from.get(key(x, z));
            if (p == null) {
                break;
            }
            int px = (int) (p >> 32);
            int pz = (int) (p & 0xffffffffL);
            x = px;
            z = pz;
        }
        if (!out.isEmpty() && out.get(0)[0] == x0 && out.get(0)[2] == z0) {
            out.remove(0);
        }
        return out;
    }

    /**
     * Deixa o caminho com cara de rua vanilla: um buraco de grama a cada {@code gap} células, mas nunca
     * em curvas nem nas pontas (a ligação com a casa e com o sino fica sempre fechada).
     */
    public static boolean gapAt(List<int[]> route, int i, int gap) {
        if (gap <= 0 || i <= 0 || i >= route.size() - 1) {
            return false;
        }
        int[] a = route.get(i - 1);
        int[] b = route.get(i);
        int[] c = route.get(i + 1);
        boolean straight = (a[0] == b[0] && b[0] == c[0]) || (a[2] == b[2] && b[2] == c[2]);
        boolean flat = a[1] == b[1] && b[1] == c[1];
        return straight && flat && Math.floorMod(b[0] * 31 + b[2] * 17, gap) == 0;
    }
}
