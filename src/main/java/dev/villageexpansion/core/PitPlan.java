package dev.villageexpansion.core;

/**
 * Geometria da cascalheira (poço de terra/areia) da vila: um poço aberto de {@code WIDTH}x{@code WIDTH} e
 * {@code LAYERS} camadas de profundidade. Duas camadas bastam para o villager entrar e sair andando
 * (degraus de 1 bloco), então ele não fica preso nem precisa de rampa.
 *
 * <p>A ordem é determinística (camada por camada, linha por linha), então só o número de células já
 * escavadas precisa ser salvo.
 */
public final class PitPlan {
    private PitPlan() {
    }

    public static final int WIDTH = 7;
    public static final int LAYERS = 2;
    public static final int PER_LAYER = WIDTH * WIDTH;

    public static int size() {
        return PER_LAYER * LAYERS;
    }

    /**
     * Deslocamento {dx, dy, dz} da célula {@code i} em relação ao canto do poço (y = bloco de chão).
     * dy vale 0 na primeira camada e -1 na segunda.
     */
    public static int[] cell(int i) {
        int idx = Math.max(0, Math.min(size() - 1, i));
        int layer = idx / PER_LAYER;
        int k = idx % PER_LAYER;
        int dz = k / WIDTH;
        int dx = k % WIDTH;
        // linhas alternadas em zigue-zague: a célula seguinte é sempre vizinha da anterior
        if (dz % 2 == 1) {
            dx = WIDTH - 1 - dx;
        }
        return new int[]{dx, -layer, dz};
    }

    /** Centro do poço (para rota/aproximação). */
    public static int center() {
        return WIDTH / 2;
    }
}
