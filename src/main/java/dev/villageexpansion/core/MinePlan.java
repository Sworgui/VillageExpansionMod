package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometria pura (sem Minecraft) da mina dos construtores, no estilo das Minas Abandonadas:
 * <ul>
 *   <li>entrada larga (3 de largura, 4 de altura) em rampa diagonal 1:1 para baixo, com patamares e curvas;</li>
 *   <li>no fundo, um patamar-central ("hub") de onde saem corredores de 3 de largura por 4 de altura;</li>
 *   <li>corredores com suportes de madeira a cada 4 colunas, tochas e baús espalhados.</li>
 * </ul>
 * Tudo é determinístico: dados os parâmetros, a lista de segmentos, de células e de elementos é sempre a mesma,
 * então só o progresso (colunas concluídas) precisa ser salvo.
 */
public final class MinePlan {
    private MinePlan() {
    }

    /** Direções horizontais: 0=Leste(+x), 1=Sul(+z), 2=Oeste(-x), 3=Norte(-z). */
    public static final int[] DX = {1, 0, -1, 0};
    public static final int[] DZ = {0, 1, 0, -1};

    /** Altura livre da mina (rampa, patamares e corredores). */
    public static final int HEIGHT = 4;
    /** Largura livre (sempre 3: centro + um de cada lado). */
    public static final int WIDTH = 3;

    public static final int RUN = 24;
    public static final int CORRIDOR_LEN = 24;
    public static final int BRANCH_LEN = 16;
    public static final int PER_ROUND = 14;

    public enum Kind { RAMP, LANDING, HUB, CORRIDOR }

    public enum FType { POST, BEAM, TORCH, CHEST, SLEEPER }

    /**
     * Um trecho reto. (x,y,z) = pés da coluna 0. Rampa desce 1 bloco por coluna; os demais são planos.
     */
    public record Seg(Kind kind, int x, int y, int z, int dir, int len) {
        public int colX(int c) {
            return x + DX[dir] * c;
        }

        public int colZ(int c) {
            return z + DZ[dir] * c;
        }

        public int colY(int c) {
            return kind == Kind.RAMP ? y - c : y;
        }

        public int endY() {
            return colY(len - 1);
        }
    }

    public record Ramp(List<Seg> segs, int hubX, int hubY, int hubZ, int hubDir) {
    }

    public record Feat(FType type, int x, int y, int z, int dir) {
    }

    public static int left(int dir) {
        return (dir + 3) & 3;
    }

    public static int right(int dir) {
        return (dir + 1) & 3;
    }

    public static int back(int dir) {
        return (dir + 2) & 3;
    }

    /**
     * Rampa em espiral (curvas sempre à esquerda) a partir de (x,y,z) até que os pés cheguem a targetY.
     * Cada trecho tem no máximo {@code run} colunas; entre trechos há um patamar plano 3x3. O último patamar é o hub.
     */
    public static Ramp ramp(int x, int y, int z, int dir, int targetY, int run) {
        List<Seg> out = new ArrayList<>();
        int cx = x;
        int cy = y;
        int cz = z;
        int d = dir;
        for (int guard = 0; guard < 64; guard++) {
            int remaining = Math.max(1, cy - targetY + 1);
            int len = Math.min(run, remaining);
            Seg s = new Seg(Kind.RAMP, cx, cy, cz, d, len);
            out.add(s);
            int lx = s.colX(len - 1);
            int lz = s.colZ(len - 1);
            int ly = s.endY();
            boolean hub = ly <= targetY;
            Seg land = new Seg(hub ? Kind.HUB : Kind.LANDING, lx + DX[d], ly, lz + DZ[d], d, 3);
            out.add(land);
            int hx = land.colX(1);
            int hz = land.colZ(1);
            if (hub) {
                return new Ramp(out, hx, ly, hz, d);
            }
            int nd = left(d);
            cx = hx + DX[nd] * 2;
            cz = hz + DZ[nd] * 2;
            cy = ly - 1;
            d = nd;
        }
        throw new IllegalStateException("rampa longa demais");
    }

    /** k-ésimo corredor de um nível (0..). A cada rodada: 2 espinhas (esquerda/direita) + 12 ramais. */
    public static Seg corridor(int k, int hubX, int hubY, int hubZ, int hubDir) {
        int round = k / PER_ROUND;
        int j = k % PER_ROUND;
        int l = left(hubDir);
        int r = right(hubDir);
        int off = 2 + CORRIDOR_LEN * round;
        if (j == 0) {
            return new Seg(Kind.CORRIDOR, hubX + DX[l] * off, hubY, hubZ + DZ[l] * off, l, CORRIDOR_LEN);
        }
        if (j == 1) {
            return new Seg(Kind.CORRIDOR, hubX + DX[r] * off, hubY, hubZ + DZ[r] * off, r, CORRIDOR_LEN);
        }
        int b = j - 2;
        int i = b / 4;
        int spine = (b / 2) % 2;
        int side = b % 2;
        int sd = spine == 0 ? l : r;
        int ox = hubX + DX[sd] * off;
        int oz = hubZ + DZ[sd] * off;
        int pc = branchColumn(k);
        int bx = ox + DX[sd] * pc;
        int bz = oz + DZ[sd] * pc;
        int bd = side == 0 ? hubDir : back(hubDir);
        return new Seg(Kind.CORRIDOR, bx + DX[bd] * 2, hubY, bz + DZ[bd] * 2, bd, BRANCH_LEN);
    }

    /** Índice (dentro do nível) da espinha a que o corredor k se liga; -1 se k já é espinha. */
    public static int spineOf(int k) {
        int j = k % PER_ROUND;
        if (j < 2) {
            return -1;
        }
        int round = k / PER_ROUND;
        int spine = ((j - 2) / 2) % 2;
        return round * PER_ROUND + spine;
    }

    /** Coluna da espinha onde o ramal k se liga (0 se k é espinha). */
    public static int branchColumn(int k) {
        int j = k % PER_ROUND;
        if (j < 2) {
            return 0;
        }
        return 6 + 8 * ((j - 2) / 4);
    }

    /** Células (x,y,z) a escavar na coluna c: de cima para baixo, faixa central primeiro. */
    public static List<int[]> cells(Seg s, int c) {
        List<int[]> out = new ArrayList<>(WIDTH * HEIGHT);
        int lat = left(s.dir());
        int cx = s.colX(c);
        int cz = s.colZ(c);
        int fy = s.colY(c);
        int[] ws = {0, -1, 1};
        for (int h = HEIGHT - 1; h >= 0; h--) {
            for (int w : ws) {
                out.add(new int[]{cx + DX[lat] * w, fy + h, cz + DZ[lat] * w});
            }
        }
        return out;
    }

    /**
     * Casca da coluna: as células que delimitam o túnel (paredes, piso e teto). O que estiver vazio aqui é
     * fechado com pedregulho — é o acabamento da mina, que também veda caverna e água que apareçam na parede.
     */
    public static List<int[]> shell(Seg s, int c) {
        List<int[]> out = new ArrayList<>(2 * HEIGHT + 2 * WIDTH);
        int lat = left(s.dir());
        int cx = s.colX(c);
        int cz = s.colZ(c);
        int fy = s.colY(c);
        for (int h = 0; h < HEIGHT; h++) {
            for (int w = -2; w <= 2; w += 4) {
                out.add(new int[]{cx + DX[lat] * w, fy + h, cz + DZ[lat] * w});
            }
        }
        for (int w = -1; w <= 1; w++) {
            out.add(new int[]{cx + DX[lat] * w, fy - 1, cz + DZ[lat] * w});
            out.add(new int[]{cx + DX[lat] * w, fy + HEIGHT, cz + DZ[lat] * w});
        }
        return out;
    }

    /**
     * Desvio da rampa: um patamar 3x3 reto no nível atual e, a partir dele, a rampa segue noutra direção.
     * Usado quando a escavação encontra um mar/rio subterrâneo logo adiante.
     *
     * @param lastX,lastY,lastZ pés da última coluna já escavada da rampa
     * @param newDir            direção nova: o patamar já sai virado para ela
     */
    public static Ramp turn(int lastX, int lastY, int lastZ, int newDir, int targetY, int run) {
        List<Seg> out = new ArrayList<>();
        Seg land = new Seg(Kind.LANDING, lastX + DX[newDir], lastY, lastZ + DZ[newDir], newDir, 3);
        out.add(land);
        if (lastY - 1 <= targetY) {
            return new Ramp(out, land.colX(1), lastY, land.colZ(1), newDir);
        }
        Ramp rest = ramp(land.colX(2) + DX[newDir], lastY - 1, land.colZ(2) + DZ[newDir], newDir, targetY, run);
        out.addAll(rest.segs());
        return new Ramp(out, rest.hubX(), rest.hubY(), rest.hubZ(), rest.hubDir());
    }

    /** Elementos decorativos/estruturais da coluna c: suportes, tochas e baús. */
    public static List<Feat> features(Seg s, int c) {
        List<Feat> out = new ArrayList<>();
        int lat = left(s.dir());
        int cx = s.colX(c);
        int cz = s.colZ(c);
        int fy = s.colY(c);
        if (s.kind() == Kind.CORRIDOR && c % 4 == 2) {
            for (int w = -1; w <= 1; w += 2) {
                for (int h = 0; h < HEIGHT - 1; h++) {
                    out.add(new Feat(FType.POST, cx + DX[lat] * w, fy + h, cz + DZ[lat] * w, -1));
                }
            }
            for (int w = -1; w <= 1; w++) {
                out.add(new Feat(FType.BEAM, cx + DX[lat] * w, fy + HEIGHT - 1, cz + DZ[lat] * w, -1));
                // dormentes de tábua no piso, como os trilhos velhos das minas abandonadas
                out.add(new Feat(FType.SLEEPER, cx + DX[lat] * w, fy - 1, cz + DZ[lat] * w, -1));
            }
        }
        if ((s.kind() == Kind.RAMP || s.kind() == Kind.CORRIDOR) && c % 6 == 3) {
            int toSide = ((c / 6) % 2 == 0) ? lat : back(lat);
            out.add(new Feat(FType.TORCH, cx + DX[toSide], fy + 2, cz + DZ[toSide], back(toSide)));
        }
        if (s.kind() == Kind.CORRIDOR && c % 16 == 9) {
            int toSide = ((c / 16) % 2 == 0) ? lat : back(lat);
            out.add(new Feat(FType.CHEST, cx + DX[toSide], fy, cz + DZ[toSide], back(toSide)));
        }
        return out;
    }

    /** Célula "anterior" de onde o minerador alcança a coluna 0 do segmento (já escavada ou a superfície). */
    public static int[] backCell(Seg s, boolean first) {
        if (first) {
            return new int[]{s.x(), s.y(), s.z()};
        }
        return new int[]{s.x() - DX[s.dir()], s.y() + (s.kind() == Kind.RAMP ? 1 : 0), s.z() - DZ[s.dir()]};
    }

    /** Menor Y de pés e maior Y de topo (inclusive) tocados pelo segmento. */
    public static int[] yRange(Seg s) {
        int a = s.colY(0);
        int b = s.colY(s.len() - 1);
        return new int[]{Math.min(a, b), Math.max(a, b) + HEIGHT - 1};
    }
}
