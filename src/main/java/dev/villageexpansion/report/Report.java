package dev.villageexpansion.report;

import dev.villageexpansion.ai.BuilderController;
import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.core.MinePlan;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.MineRecord;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Monta o relatório que a Mesa do Construtor mostra. Vai como texto simples para o cliente:
 * <pre>
 * H|&lt;obras em andamento&gt;|&lt;construtores&gt;
 * M|&lt;tem mina 0/1&gt;|&lt;x&gt;|&lt;y&gt;|&lt;z&gt;|&lt;níveis&gt;|&lt;corredores&gt;|&lt;fundo&gt;|&lt;% escavado&gt;|&lt;entrada pronta 0/1&gt;
 * P|&lt;item do ícone&gt;|&lt;chave do nome&gt;|&lt;chave da situação&gt;|&lt;feito&gt;|&lt;total&gt;|&lt;quem encomendou&gt;
 * B|&lt;nome&gt;|&lt;estado&gt;|&lt;detalhe&gt;        um construtor da obra acima
 * </pre>
 *
 * <p>O que viaja são <b>chaves de tradução</b>, nunca frases prontas: a tela do jogador é que traduz, então o
 * relatório sai no idioma de quem está olhando e não no do servidor. O detalhe do construtor pode ser o id de
 * um item ({@code minecraft:oak_log}), e aí o cliente mostra o nome traduzido dele.
 */
public final class Report {
    private Report() {
    }

    /** Palavra do modelo → bloco de profissão que representa a obra na lista. */
    private static final Map<String, String> JOB_ICON = new LinkedHashMap<>();

    static {
        JOB_ICON.put("butcher", "minecraft:smoker");
        JOB_ICON.put("fletcher", "minecraft:fletching_table");
        JOB_ICON.put("shepherd", "minecraft:loom");
        JOB_ICON.put("tannery", "minecraft:cauldron");
        JOB_ICON.put("leather", "minecraft:cauldron");
        JOB_ICON.put("mason", "minecraft:stonecutter");
        JOB_ICON.put("cartographer", "minecraft:cartography_table");
        JOB_ICON.put("armorer", "minecraft:blast_furnace");
        JOB_ICON.put("toolsmith", "minecraft:smithing_table");
        JOB_ICON.put("weaponsmith", "minecraft:grindstone");
        JOB_ICON.put("library", "minecraft:lectern");
        JOB_ICON.put("temple", "minecraft:brewing_stand");
        JOB_ICON.put("farm", "minecraft:composter");
        JOB_ICON.put("fisher", "minecraft:barrel");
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

    /** A profissão da obra, pelo id da planta ou, na falta dele, por uma palavra do modelo. */
    private static String job(Project p) {
        if (p.planId != null && JOB_ICON.containsKey(p.planId)) {
            return p.planId;
        }
        String tpl = p.templateId == null ? "" : p.templateId.toLowerCase(java.util.Locale.ROOT);
        for (String key : JOB_ICON.keySet()) {
            if (tpl.contains(key)) {
                return key;
            }
        }
        return null;
    }

    private static String icon(Project p) {
        String job = job(p);
        if (job != null) {
            return JOB_ICON.get(job);
        }
        return switch (p.kind) {
            case HOUSE -> "minecraft:white_bed";
            case JOB -> "minecraft:smithing_table";
            case BELL -> "minecraft:bell";
            default -> "minecraft:dirt";
        };
    }

    /**
     * Chave do nome da obra. Nada de modelo aqui: o jogador quer saber que é uma casa de ferreiro, não qual
     * das variantes do bioma saiu no sorteio.
     */
    private static String nameKey(Project p) {
        if (p.planId != null && !p.planId.isEmpty()) {
            return "plan.villageexpansion." + p.planId;
        }
        String job = job(p);
        if (job != null) {
            return "plan.villageexpansion." + job;
        }
        return switch (p.kind) {
            case HOUSE -> "work.villageexpansion.house";
            case JOB -> "work.villageexpansion.job";
            case BELL -> "work.villageexpansion.bell";
            default -> "work.villageexpansion.path";
        };
    }

    private static String statusKey(Project p, long now) {
        if (p.status == Project.Status.COMPLETED) {
            return "status.villageexpansion.done";
        }
        if (now < p.cooldownUntil) {
            return "status.villageexpansion.waiting";
        }
        if (p.builder != null && now <= p.leaseUntil) {
            return "status.villageexpansion.building";
        }
        return "status.villageexpansion.queued";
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

    /** Linha da mina: o que a tooltip da picareta mostra. */
    private static String mineLine(MineRecord mine) {
        if (mine == null || mine.levels.isEmpty() || mine.status == MineRecord.Status.ABANDONED) {
            return "M|0|0|0|0|0|0|0|0|0";
        }
        int corridors = 0;
        int dug = 0;
        int total = 0;
        for (MineRecord.SegData s : mine.segs) {
            if (s.dead) {
                continue;
            }
            if (s.kind == MinePlan.Kind.CORRIDOR) {
                corridors++;
            }
            dug += Math.min(s.done, s.len);
            total += s.len;
        }
        int pct = total <= 0 ? 0 : (int) Math.round(100.0 * dug / total);
        MineRecord.Level deep = mine.deepest();
        return "M|1|" + mine.entrance.getX() + "|" + mine.entrance.getY() + "|" + mine.entrance.getZ()
                + "|" + mine.levels.size() + "|" + corridors + "|" + (deep == null ? 0 : deep.hubY)
                + "|" + pct + "|" + (mine.entranceDone ? 1 : 0);
    }

    /** Relatório da vila mais próxima de {@code at}. */
    public static List<String> build(ServerWorld world, BlockPos at) {
        List<String> out = new ArrayList<>();
        BuilderSavedData data = BuilderSavedData.get(world);
        VillageRecord vil = nearest(data, at);
        if (vil == null) {
            out.add("H|0|0");
            out.add("M|0|0|0|0|0|0|0|0|0");
            return out;
        }
        List<Project> projects = new ArrayList<>(data.projectsOf(vil.id));
        projects.removeIf(p -> p.status == Project.Status.ABANDONED);
        projects.sort(Comparator.<Project>comparingInt(p -> p.status == Project.Status.COMPLETED ? 1 : 0)
                .thenComparingInt(Report::rank)
                .thenComparingDouble(p -> p.origin.getSquaredDistance(vil.center)));

        List<BuilderController> builders = BuilderManager.controllers(world);
        int active = 0;
        for (Project p : projects) {
            if (p.active()) {
                active++;
            }
        }
        out.add("H|" + active + "|" + builders.size());
        out.add(mineLine(data.mineOf(vil.id)));

        long now = world.getTime();
        for (Project p : projects) {
            int total = Math.max(1, p.total());
            out.add("P|" + icon(p) + "|" + nameKey(p) + "|" + statusKey(p, now) + "|"
                    + p.done.cardinality() + "|" + total + "|" + clean(p.requesterName));
            for (BuilderController c : builders) {
                UUID pid = c.projectId();
                if (pid != null && pid.equals(p.id)) {
                    out.add("B|" + clean(c.builderName()) + "|" + c.taskState() + "|" + clean(c.taskDetail()));
                }
            }
        }
        // construtores sem obra aparecem no fim
        boolean header = false;
        for (BuilderController c : builders) {
            if (c.projectId() == null) {
                if (!header) {
                    out.add("P|minecraft:clock|work.villageexpansion.idle|status.villageexpansion.idle|0|1|");
                    header = true;
                }
                out.add("B|" + clean(c.builderName()) + "|" + c.taskState() + "|" + clean(c.taskDetail()));
            }
        }
        return out;
    }
}
