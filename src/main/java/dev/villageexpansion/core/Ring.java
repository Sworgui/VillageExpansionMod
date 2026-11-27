package dev.villageexpansion.core;

/** Coordenadas do anel (distância de Chebyshev == r) para varredura incremental em lotes. */
public final class Ring {
    private Ring() {
    }

    public static long columns(int r) {
        return r == 0 ? 1 : 8L * r;
    }

    /** Retorna {dx, dz} da k-ésima coluna do anel de raio r. */
    public static int[] coord(int r, int k) {
        if (r == 0) {
            return new int[]{0, 0};
        }
        int side = k / (2 * r);
        int off = k % (2 * r);
        return switch (side) {
            case 0 -> new int[]{-r + off, -r};
            case 1 -> new int[]{r, -r + off};
            case 2 -> new int[]{r - off, r};
            default -> new int[]{-r, r - off};
        };
    }
}
