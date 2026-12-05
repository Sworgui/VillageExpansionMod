package dev.villageexpansion.core;

/**
 * Zona da vila: nada dentro do raio X do centro é colhido (árvores, minérios e demais blocos ficam de pé).
 * A varredura de recursos usa isso como filtro de colunas.
 */
public final class SearchHops {
    private SearchHops() {
    }

    public static boolean inZone(double vx, double vz, double x, double z, double zone) {
        double dx = x - vx;
        double dz = z - vz;
        return dx * dx + dz * dz <= zone * zone;
    }
}
