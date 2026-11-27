package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Planejador recursivo de receitas (DFS com pilha explícita de itens em resolução).
 *
 * <ul>
 *   <li>Detecção de ciclos: um item já em resolução na pilha nunca é reexpandido.</li>
 *   <li>Limites de profundidade e de nós; ramos inviáveis são desfeitos (rollback) e outra alternativa é tentada.</li>
 *   <li>Ordem do plano = pós-ordem: dependências mais próximas do recurso primeiro, objetivo por último.</li>
 *   <li>Ferramentas exigidas para coletar são planejadas como dependências (cadeia madeira -> pedra -> ferro...).</li>
 * </ul>
 */
public final class RecipePlanner {

    public interface Oracle {
        List<RecipeDef> recipesFor(String item);

        Optional<GatherInfo> gather(String item);

        boolean villagerProvides(String item);

        boolean stationAvailable(Station station);

        String stationItem(Station station);

        /** Menor = preferido (ex.: madeira do bioma). */
        int rank(String item);
    }

    public static final class Limits {
        public int maxDepth = 14;
        public int maxNodes = 4000;
    }

    private final Oracle oracle;
    private final Limits limits;
    private Map<String, Integer> inv;
    private Map<ToolFamily, Integer> tools;
    private Set<Station> stations;
    private List<PlanStep> steps = new ArrayList<>();
    private final Set<String> path = new HashSet<>();
    private int nodes;
    private String failReason = "sem receita ou recurso viável";

    private RecipePlanner(Oracle oracle, Limits limits) {
        this.oracle = oracle;
        this.limits = limits;
    }

    /**
     * @param inventory   itens disponíveis (id -> quantidade)
     * @param toolLevels  maior nível de coleta possuído por família (ausente = nenhuma)
     */
    public static Plan plan(Oracle oracle, String goal, int count, Map<String, Integer> inventory,
                            Map<ToolFamily, Integer> toolLevels, Limits limits) {
        RecipePlanner p = new RecipePlanner(oracle, limits == null ? new Limits() : limits);
        p.inv = new HashMap<>(inventory);
        p.tools = new HashMap<>(toolLevels);
        p.stations = EnumSet.noneOf(Station.class);
        boolean ok = p.resolve(goal, count, 0);
        return ok ? new Plan(true, List.copyOf(p.steps), "", p.nodes) : Plan.failed(p.failReason, p.nodes);
    }

    // ---------------------------------------------------------------- snapshots

    private record Snap(Map<String, Integer> inv, Map<ToolFamily, Integer> tools, Set<Station> stations, int steps) {
    }

    private Snap snap() {
        return new Snap(new HashMap<>(inv), new HashMap<>(tools), EnumSet.copyOf(stations.isEmpty()
                ? EnumSet.noneOf(Station.class) : stations), steps.size());
    }

    private void restore(Snap s) {
        inv = new HashMap<>(s.inv());
        tools = new HashMap<>(s.tools());
        stations = EnumSet.noneOf(Station.class);
        stations.addAll(s.stations());
        while (steps.size() > s.steps()) {
            steps.remove(steps.size() - 1);
        }
    }

    // ---------------------------------------------------------------- resolução

    private boolean resolve(String item, int needed, int depth) {
        if (needed <= 0) {
            return true;
        }
        if (++nodes > limits.maxNodes) {
            failReason = "limite de expansão do planejador";
            return false;
        }
        if (depth > limits.maxDepth) {
            failReason = "limite de profundidade";
            return false;
        }
        int have = inv.getOrDefault(item, 0);
        int use = Math.min(have, needed);
        if (use > 0) {
            inv.put(item, have - use);
            needed -= use;
        }
        if (needed <= 0) {
            return true;
        }
        if (!path.add(item)) {
            failReason = "ciclo de dependência em " + item;
            return false;
        }
        try {
            return acquire(item, needed, depth);
        } finally {
            path.remove(item);
        }
    }

    private boolean acquire(String item, int needed, int depth) {
        if (oracle.villagerProvides(item)) {
            addStep(PlanStep.fetch(item, needed));
            return true;
        }
        Optional<GatherInfo> g = oracle.gather(item);
        if (g.isPresent()) {
            Snap s = snap();
            if (gather(item, needed, g.get(), depth)) {
                return true;
            }
            restore(s);
        }
        return craft(item, needed, depth);
    }

    private boolean gather(String item, int needed, GatherInfo g, int depth) {
        if (g.kind() == GatherInfo.Kind.BLOCK && g.toolRequired() && g.family() != null
                && tools.getOrDefault(g.family(), -1) < g.minLevel()) {
            boolean got = false;
            for (String toolItem : ToolRules.ladder(g.family(), g.minLevel())) {
                Snap s = snap();
                if (resolve(toolItem, 1, depth + 1)) {
                    int level = ToolRules.parse(toolItem).map(ToolSpec::level).orElse(g.minLevel());
                    tools.merge(g.family(), level, Math::max);
                    got = true;
                    break;
                }
                restore(s);
            }
            if (!got) {
                failReason = "sem ferramenta viável para coletar " + item;
                return false;
            }
        }
        addStep(PlanStep.gather(item, needed));
        return true;
    }

    private boolean craft(String item, int needed, int depth) {
        List<RecipeDef> rs = new ArrayList<>(oracle.recipesFor(item));
        rs.removeIf(r -> r.needs().isEmpty() || r.outputCount() <= 0 || !item.equals(r.output()));
        rs.sort(Comparator.comparing((RecipeDef r) -> !r.vanilla())
                .thenComparingInt(r -> r.needs().size())
                .thenComparing(RecipeDef::id));
        for (RecipeDef r : rs) {
            Snap s = snap();
            int crafts = (needed + r.outputCount() - 1) / r.outputCount();
            if (craftWith(r, crafts, needed, depth)) {
                return true;
            }
            restore(s);
        }
        return false;
    }

    private boolean craftWith(RecipeDef r, int crafts, int needed, int depth) {
        Map<String, Integer> inputs = new LinkedHashMap<>();
        for (Need n : r.needs()) {
            if (!resolveNeed(n, n.count() * crafts, inputs, depth)) {
                return false;
            }
        }
        if (r.station() != Station.NONE && !ensureStation(r.station(), depth)) {
            return false;
        }
        int produced = crafts * r.outputCount();
        PlanStep.Kind kind = r.station() == Station.FURNACE ? PlanStep.Kind.SMELT : PlanStep.Kind.CRAFT;
        steps.add(new PlanStep(kind, r.output(), produced, r, crafts, inputs));
        if (produced > needed) {
            inv.merge(r.output(), produced - needed, Integer::sum);
        }
        return true;
    }

    private boolean resolveNeed(Need n, int total, Map<String, Integer> inputs, int depth) {
        List<String> alts = new ArrayList<>(n.alternatives());
        if (alts.isEmpty()) {
            return false;
        }
        int remaining = total;
        // 1) usa o que já existe no inventário (várias alternativas, mais abundante primeiro)
        List<String> byStock = new ArrayList<>(alts);
        byStock.sort(Comparator.comparingInt((String a) -> -inv.getOrDefault(a, 0))
                .thenComparingInt(oracle::rank).thenComparing(a -> a));
        for (String a : byStock) {
            int have = inv.getOrDefault(a, 0);
            if (have > 0 && remaining > 0) {
                int take = Math.min(have, remaining);
                inv.put(a, have - take);
                inputs.merge(a, take, Integer::sum);
                remaining -= take;
            }
        }
        if (remaining == 0) {
            return true;
        }
        // 2) adquire o restante pela melhor alternativa viável
        alts.sort(Comparator.comparingInt(oracle::rank).thenComparing(a -> a));
        for (String a : alts) {
            Snap s = snap();
            if (resolve(a, remaining, depth + 1)) {
                inputs.merge(a, remaining, Integer::sum);
                return true;
            }
            restore(s);
            if (nodes > limits.maxNodes) {
                break;
            }
        }
        return false;
    }

    private boolean ensureStation(Station st, int depth) {
        if (stations.contains(st)) {
            return true;
        }
        if (oracle.stationAvailable(st)) {
            stations.add(st);
            return true;
        }
        String item = oracle.stationItem(st);
        Snap s = snap();
        if (item != null && resolve(item, 1, depth + 1)) {
            inv.merge(item, 1, Integer::sum); // a estação é recolhida e reutilizada, não consumida
            stations.add(st);
            return true;
        }
        restore(s);
        failReason = "estação indisponível: " + st;
        return false;
    }

    private void addStep(PlanStep s) {
        if (!steps.isEmpty()) {
            PlanStep last = steps.get(steps.size() - 1);
            if (last.kind() == s.kind() && last.item().equals(s.item())
                    && (s.kind() == PlanStep.Kind.GATHER || s.kind() == PlanStep.Kind.FETCH)) {
                steps.set(steps.size() - 1, new PlanStep(s.kind(), s.item(), last.count() + s.count(), null, 0, Map.of()));
                return;
            }
        }
        steps.add(s);
    }
}
