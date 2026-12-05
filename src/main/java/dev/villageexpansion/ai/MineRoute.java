package dev.villageexpansion.ai;

import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.world.MineRecord;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/** Rotas dentro da mina: a mina é uma árvore de trechos, então ir e voltar é subir/descer a árvore. */
final class MineRoute {
    private MineRoute() {
    }

    static BlockPos floor(MinePlan.Seg s, int c) {
        int col = Math.max(0, Math.min(s.len() - 1, c));
        return new BlockPos(s.colX(col), s.colY(col), s.colZ(col));
    }

    static BlockPos floor(MineRecord m, int seg, int col) {
        return floor(m.seg(seg), col);
    }

    /** Trecho e coluna mais próximos de p (apenas colunas já escavadas); null se p está longe da mina. */
    static int[] locate(MineRecord m, BlockPos p, double maxDist) {
        double best = maxDist * maxDist;
        int[] out = null;
        for (int i = 0; i < m.segs.size(); i++) {
            MinePlan.Seg s = m.seg(i);
            int dug = m.done(i);
            for (int c = 0; c < dug; c++) {
                double dx = s.colX(c) - p.getX();
                double dy = s.colY(c) - p.getY();
                double dz = s.colZ(c) - p.getZ();
                double d = dx * dx + dy * dy * 2.0 + dz * dz;
                if (d < best) {
                    best = d;
                    out = new int[]{i, c};
                }
            }
        }
        return out;
    }

    private static List<Integer> ancestors(MineRecord m, int seg) {
        List<Integer> out = new ArrayList<>();
        int s = seg;
        int guard = 0;
        while (s >= 0 && guard++ < 4096) {
            out.add(s);
            s = m.segs.get(s).parent;
        }
        return out;
    }

    private static void add(List<BlockPos> out, BlockPos p) {
        if (out.isEmpty() || !out.get(out.size() - 1).equals(p)) {
            out.add(p);
        }
    }

    /** Pontos (pés) de (fromSeg, fromCol) até (toSeg, toCol), passando pelas ligações entre trechos. */
    static List<BlockPos> path(MineRecord m, int fromSeg, int fromCol, int toSeg, int toCol) {
        List<BlockPos> out = new ArrayList<>();
        List<Integer> a = ancestors(m, fromSeg);
        List<Integer> b = ancestors(m, toSeg);
        int lca = -1;
        for (int s : a) {
            if (b.contains(s)) {
                lca = s;
                break;
            }
        }
        add(out, floor(m, fromSeg, fromCol));
        if (lca < 0) {
            // sem ancestral comum (não deveria ocorrer): sobe até a entrada e desce
            lca = -1;
        }
        // subida: de fromSeg até o filho do ancestral comum
        for (int s : a) {
            if (s == lca) {
                break;
            }
            MineRecord.SegData d = m.segs.get(s);
            add(out, floor(m, s, 0));
            if (d.parent >= 0) {
                add(out, floor(m, d.parent, d.attach));
            }
        }
        // descida: do filho do ancestral comum até toSeg
        List<Integer> down = new ArrayList<>();
        for (int s : b) {
            if (s == lca) {
                break;
            }
            down.add(0, s);
        }
        for (int s : down) {
            MineRecord.SegData d = m.segs.get(s);
            if (d.parent >= 0) {
                add(out, floor(m, d.parent, d.attach));
            }
            add(out, floor(m, s, 0));
        }
        add(out, floor(m, toSeg, toCol));
        return out;
    }
}
