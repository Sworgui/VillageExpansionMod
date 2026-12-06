package dev.villageexpansion.world;

import java.util.BitSet;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

/**
 * Plano persistente de uma construção. A lista de blocos é recalculada a partir de
 * (templateId, rotation, wood); só o progresso (bits) é salvo. Isso permite migrar a paleta
 * de materiais sem perder etapas já concluídas.
 */
public final class Project {
    public enum Kind { HOUSE, BELL, JOB, PATH }

    public enum Status { PLANNED, BUILDING, COMPLETED, ABANDONED }

    public final UUID id;
    public UUID villageId;
    public Kind kind = Kind.HOUSE;
    public Status status = Status.PLANNED;
    public BlockPos origin = BlockPos.ORIGIN;
    public int rotation;
    public String templateId = "";
    public String biome = "";
    public String style = "plains";
    /** null = não trocar madeira (ex.: deserto). */
    public String wood;
    public int sizeX = 1;
    public int sizeY = 1;
    public int sizeZ = 1;
    public UUID resident;
    public UUID builder;
    public long leaseUntil;
    public long cooldownUntil;
    public long completedAt;
    /** Madeira escolhida pelo construtor por falta da madeira do bioma: não migrar de volta. */
    public boolean woodLocked;
    /** Quantas vezes a obra foi retomada por falta de material (evita "casa pronta" com blocos faltando). */
    public int retries;
    /** Versão da ordem de construção usada por esta obra (para recalcular o progresso quando a ordem muda). */
    public int bpVersion;
    /** Quantidade de blocos da obra (para mostrar progresso sem carregar o template). */
    public int total;

    public int total() {
        return total;
    }
    /** Jogador que encomendou a obra com uma Planta de Obra (null = a própria vila decidiu). */
    public java.util.UUID requester;
    public String requesterName = "";
    /** Já foi tentado um caminho ligando esta obra à vila (dá certo ou não, não se tenta de novo). */
    public boolean pathDone;
    /** O terreno da obra já foi limpo (árvores e vegetação retiradas, com os recursos aproveitados). */
    public boolean cleared;
    /** Obra encomendada: o terreno já foi nivelado na altura do plano. */
    public boolean leveled;
    /** Bloco em que o Plano de Obra foi posto: o nivelamento usa esse mesmo bloco. Vazio = obra da vila. */
    public String levelBlock = "";
    /** Planta do catálogo que gerou esta obra (vazio = a vila decidiu sozinha). */
    public String planId = "";
    /** Material trocado por um equivalente (ex.: red_sand -> sand) quando o original não existe na região. */
    public final java.util.Map<String, String> substitutes = new java.util.LinkedHashMap<>();
    /** Células do caminho (projetos PATH), em ordem; o BitSet done indexa esta lista. */
    public final java.util.List<BlockPos> path = new java.util.ArrayList<>();
    public final BitSet done = new BitSet();
    public final BitSet skipped = new BitSet();

    public Project(UUID id) {
        this.id = id;
    }

    /**
     * A obra já saiu do papel: terreno mexido ou bloco posto. Um construtor ter <em>pegado</em> a obra não
     * conta — enquanto nada no mundo mudou, quebrar o plano devolve o papel.
     */
    public boolean started() {
        return leveled || cleared || !done.isEmpty();
    }

    public boolean active() {
        return status == Status.PLANNED || status == Status.BUILDING;
    }

    public boolean finished(int total) {
        for (int i = 0; i < total; i++) {
            if (!done.get(i) && !skipped.get(i)) {
                return false;
            }
        }
        return true;
    }

    public int remaining(int total) {
        int n = 0;
        for (int i = 0; i < total; i++) {
            if (!done.get(i) && !skipped.get(i)) {
                n++;
            }
        }
        return n;
    }

    public boolean overlaps(Project o, int margin) {
        return origin.getX() - margin < o.origin.getX() + o.sizeX && origin.getX() + sizeX + margin > o.origin.getX()
                && origin.getZ() - margin < o.origin.getZ() + o.sizeZ && origin.getZ() + sizeZ + margin > o.origin.getZ();
    }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putUuid("id", id);
        if (villageId != null) {
            n.putUuid("village", villageId);
        }
        n.putString("kind", kind.name());
        n.putString("status", status.name());
        n.putLong("origin", origin.asLong());
        n.putInt("rotation", rotation);
        n.putString("template", templateId);
        n.putString("biome", biome);
        n.putString("style", style);
        n.putString("wood", wood == null ? "" : wood);
        n.putBoolean("woodLocked", woodLocked);
        n.putInt("retries", retries);
        n.putInt("bpVersion", bpVersion);
        n.putInt("total", total);
        if (requester != null) {
            n.putUuid("requester", requester);
            n.putString("requesterName", requesterName);
        }
        n.putBoolean("pathDone", pathDone);
        n.putBoolean("cleared", cleared);
        n.putBoolean("leveled", leveled);
        n.putString("levelBlock", levelBlock);
        n.putString("planId", planId);
        NbtCompound subs = new NbtCompound();
        substitutes.forEach(subs::putString);
        n.put("subs", subs);
        if (!path.isEmpty()) {
            long[] cells = new long[path.size()];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = path.get(i).asLong();
            }
            n.putLongArray("path", cells);
        }
        n.putInt("sx", sizeX);
        n.putInt("sy", sizeY);
        n.putInt("sz", sizeZ);
        if (resident != null) {
            n.putUuid("resident", resident);
        }
        if (builder != null) {
            n.putUuid("builder", builder);
        }
        n.putLong("leaseUntil", leaseUntil);
        n.putLong("cooldownUntil", cooldownUntil);
        n.putLong("completedAt", completedAt);
        n.putLongArray("done", done.toLongArray());
        n.putLongArray("skipped", skipped.toLongArray());
        return n;
    }

    public static Project fromNbt(NbtCompound n) {
        Project p = new Project(n.getUuid("id"));
        if (n.contains("village")) {
            p.villageId = n.getUuid("village");
        }
        p.kind = parse(Kind.class, n.getString("kind"), Kind.HOUSE);
        p.status = parse(Status.class, n.getString("status"), Status.PLANNED);
        p.origin = BlockPos.fromLong(n.getLong("origin"));
        p.rotation = n.getInt("rotation");
        p.templateId = n.getString("template");
        p.biome = n.getString("biome");
        p.style = n.getString("style");
        String w = n.getString("wood");
        p.wood = w.isEmpty() ? null : w;
        p.woodLocked = n.getBoolean("woodLocked");
        p.retries = n.getInt("retries");
        p.bpVersion = n.getInt("bpVersion");
        p.total = n.getInt("total");
        if (n.contains("requester")) {
            p.requester = n.getUuid("requester");
            p.requesterName = n.getString("requesterName");
        }
        p.pathDone = n.getBoolean("pathDone");
        p.cleared = n.getBoolean("cleared");
        p.leveled = n.getBoolean("leveled");
        p.levelBlock = n.getString("levelBlock");
        p.planId = n.getString("planId");
        NbtCompound subs = n.getCompound("subs");
        for (String k : subs.getKeys()) {
            p.substitutes.put(k, subs.getString(k));
        }
        for (long c : n.getLongArray("path")) {
            p.path.add(BlockPos.fromLong(c));
        }
        p.sizeX = Math.max(1, n.getInt("sx"));
        p.sizeY = Math.max(1, n.getInt("sy"));
        p.sizeZ = Math.max(1, n.getInt("sz"));
        if (n.contains("resident")) {
            p.resident = n.getUuid("resident");
        }
        if (n.contains("builder")) {
            p.builder = n.getUuid("builder");
        }
        p.leaseUntil = n.getLong("leaseUntil");
        p.cooldownUntil = n.getLong("cooldownUntil");
        p.completedAt = n.getLong("completedAt");
        p.done.or(BitSet.valueOf(n.getLongArray("done")));
        p.skipped.or(BitSet.valueOf(n.getLongArray("skipped")));
        return p;
    }

    private static <E extends Enum<E>> E parse(Class<E> c, String s, E def) {
        try {
            return Enum.valueOf(c, s);
        } catch (IllegalArgumentException e) {
            return def;
        }
    }
}
