package dev.villageexpansion.core;

import java.util.List;

/**
 * Lógica pura da busca de recursos na superfície: o villager procura num raio ao redor de onde está; se não achar,
 * anda em linha reta um diâmetro inteiro (2 x raio) numa direção e recomeça. Recursos dentro da zona da vila
 * (raio X do centro) são evitados.
 */
public final class SearchHops {
    private SearchHops() {
    }

    private static final double[][] UNIT = {
            {1, 0}, {Math.sqrt(0.5), Math.sqrt(0.5)}, {0, 1}, {-Math.sqrt(0.5), Math.sqrt(0.5)},
            {-1, 0}, {-Math.sqrt(0.5), -Math.sqrt(0.5)}, {0, -1}, {Math.sqrt(0.5), -Math.sqrt(0.5)}};

    private static final int[] ORDER = {0, 1, -1, 2, -2, 3, -3, 4};

    public static boolean inZone(double vx, double vz, double x, double z, double zone) {
        double dx = x - vx;
        double dz = z - vz;
        return dx * dx + dz * dz <= zone * zone;
    }

    /** O círculo de busca inteiro cabe na zona da vila: não há nada útil ali, pula direto para outro ponto. */
    public static boolean fullyInside(double vx, double vz, double cx, double cz, double radius, double zone) {
        return Math.hypot(cx - vx, cz - vz) + radius <= zone;
    }

    /**
     * Próximo centro de busca: a {@code hop} blocos em linha reta, preferindo a direção que se afasta da vila.
     * Rejeita destinos dentro da zona, perto demais de buscas anteriores (&lt; 1,5 x raio) ou longe demais da vila.
     *
     * @return {x, z} ou null se nenhuma direção servir
     */
    public static int[] next(double vx, double vz, int cx, int cz, List<int[]> searched, int hop, int radius,
                             int zone, int maxFromVillage) {
        int start = startIndex(vx, vz, cx, cz);
        for (int off : ORDER) {
            int idx = Math.floorMod(start + off, 8);
            int dx = (int) Math.round(UNIT[idx][0] * hop);
            int dz = (int) Math.round(UNIT[idx][1] * hop);
            int x = cx + dx;
            int z = cz + dz;
            if (inZone(vx, vz, x, z, zone)) {
                continue;
            }
            if (Math.hypot(x - vx, z - vz) > maxFromVillage) {
                continue;
            }
            boolean tooClose = false;
            for (int[] s : searched) {
                if (Math.hypot(x - s[0], z - s[1]) < radius * 1.5) {
                    tooClose = true;
                    break;
                }
            }
            if (!tooClose) {
                return new int[]{x, z};
            }
        }
        return null;
    }

    private static int startIndex(double vx, double vz, int cx, int cz) {
        double dx = cx - vx;
        double dz = cz - vz;
        if (Math.abs(dx) < 1 && Math.abs(dz) < 1) {
            return Math.floorMod(cx * 31 + cz, 8);
        }
        double ang = Math.atan2(dz, dx);
        int idx = (int) Math.round(ang / (Math.PI / 4));
        return Math.floorMod(idx, 8);
    }
}
