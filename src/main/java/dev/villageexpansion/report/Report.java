package dev.villageexpansion.report;

import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.ai.BuilderController;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Monta o relatório que a Mesa do Construtor mostra. Vai como texto simples para o cliente:
 * <pre>
 * H|&lt;obras&gt;|&lt;construtores&gt;|&lt;mina: profundidade ou -&gt;   cabeçalho
 * P|&lt;item do ícone&gt;|&lt;título&gt;|&lt;situação&gt;|&lt;feito&gt;|&lt;total&gt;|&lt;quem pediu&gt;   uma obra
 * B|&lt;nome&gt;|&lt;o que está fazendo&gt;                                um construtor da obra acima
 * </pre>
 */
public final class Report {
    private Report() {
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('|', '/');
    }

    private static int rank(Project p) {
        return switch (p.kind) {
            case HOUSE -> 0;
            case JOB -> 1;
            case BELL -> 2;
            default -> 3;
        };
    }

    private static String icon(Project p) {
        return switch (p.kind) {
            case HOUSE -> "minecraft:white_bed";
            case JOB -> "minecraft:smithing_table";
            case BELL -> "minecraft:bell";
            default -> "minecraft:dirt";
        };
    }

    private static String title(Project p) {
        String base = switch (p.kind) {
            case HOUSE -> "Casa";
            case JOB -> "Prédio de profissão";
            case BELL -> "Sino da vila";
            default -> "Caminho";
        };
        String tpl = p.templateId == null ? "" : p.templateId;
        int slash = tpl.lastIndexOf('/');
        if (slash >= 0 && p.kind != Project.Kind.PATH) {
            base = base + " (" + tpl.substring(slash + 1) + ")";
        }
        return base;
    }

    private static String status(Project p, long now) {
        if (p.status == Project.Status.COMPLETED) {
            return "pronta";
        }
        if (now < p.cooldownUntil) {
            return "aguardando material";
        }
        if (p.builder != null && now <= p.leaseUntil) {
            return "em obra";
        }
        return "na fila";
    }

    /** Vila mais próxima de {@code at}, ou nulo se não houver nenhuma. */
    private static VillageRecord nearest(BuilderSavedData data, BlockPos at) {
        VillageRecord best = null;
        double bestDist = Double.MAX_VALUE;
        for (VillageRecord v : data.villages()) {
            double d = v.center.getSquaredDistance(at);
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        return best;
    }

    /** Relatório da vila mais próxima de {@code at}. */
    public static List<String> build(ServerWorld world, BlockPos at) {
        List<String> out = new ArrayList<>();
        BuilderSavedData data = BuilderSavedData.get(world);
        VillageRecord vil = nearest(data, at);
        if (vil == null) {
            out.add("H|0|0|-");
            return out;
        }
        List<Project> projects = new ArrayList<>(data.projectsOf(vil.id));
        projects.removeIf(p -> p.status == Project.Status.ABANDONED);
        projects.sort(Comparator.<Project>comparingInt(p -> p.status == Project.Status.COMPLETED ? 1 : 0)
                .thenComparingInt(Report::rank)
                .thenComparingDouble(p -> p.origin.getSquaredDistance(vil.center)));

        List<BuilderController> builders = BuilderManager.controllers(world);
        MineRecord mine = data.mineOf(vil.id);
        String mineInfo = "-";
        if (mine != null && !mine.levels.isEmpty()) {
            mineInfo = "y " + mine.deepest().hubY + " / " + mine.segs.size() + " trechos";
        }
        int active = 0;
        for (Project p : projects) {
            if (p.active()) {
                active++;
            }
        }
        out.add("H|" + active + "|" + builders.size() + "|" + clean(mineInfo));

        long now = world.getTime();
        for (Project p : projects) {
            int total = Math.max(1, p.total());
            out.add("P|" + icon(p) + "|" + clean(title(p)) + "|" + status(p, now) + "|"
                    + p.done.cardinality() + "|" + total + "|" + clean(p.requesterName));
            for (BuilderController c : builders) {
                UUID pid = c.projectId();
                if (pid != null && pid.equals(p.id)) {
                    out.add("B|" + clean(c.builderName()) + "|" + clean(c.taskLine()));
                }
            }
        }
        // construtores sem obra aparecem no fim
        boolean header = false;
        for (BuilderController c : builders) {
            if (c.projectId() == null) {
                if (!header) {
                    out.add("P|minecraft:clock|Sem obra|ocioso|0|1|");
                    header = true;
                }
                out.add("B|" + clean(c.builderName()) + "|" + clean(c.taskLine()));
            }
        }
        return out;
    }
}
