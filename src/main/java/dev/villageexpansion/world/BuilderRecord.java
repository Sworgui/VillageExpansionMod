package dev.villageexpansion.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.BlockPos;

/** Estado persistente de um construtor: estoque de materiais, projeto atual, estação temporária. */
public final class BuilderRecord {
    public final UUID id;
    public UUID villageId;
    public UUID projectId;
    public final Map<String, Integer> stock = new LinkedHashMap<>();
    public BlockPos tempStation;
    public String tempStationBlock = "";
    /** Estações temporárias em pé (bloco -> posição): a bancada e a fornalha convivem, cada uma no seu lugar. */
    public final java.util.Map<String, BlockPos> tempStations = new java.util.LinkedHashMap<>();
    public String lastError = "";
    /** Plano em execução (diagnóstico/auditoria). Ao carregar, o plano é sempre recalculado do estado real. */
    public final List<String> planDump = new ArrayList<>();

    public BuilderRecord(UUID id) {
        this.id = id;
    }

    public int stockTotal() {
        int t = 0;
        for (int v : stock.values()) {
            t += v;
        }
        return t;
    }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putUuid("id", id);
        if (villageId != null) {
            n.putUuid("village", villageId);
        }
        if (projectId != null) {
            n.putUuid("project", projectId);
        }
        NbtCompound s = new NbtCompound();
        for (Map.Entry<String, Integer> e : stock.entrySet()) {
            if (e.getValue() > 0) {
                s.putInt(e.getKey(), e.getValue());
            }
        }
        n.put("stock", s);
        if (tempStation != null) {
            n.putLong("tempStation", tempStation.asLong());
            n.putString("tempStationBlock", tempStationBlock);
        }
        NbtCompound ts = new NbtCompound();
        tempStations.forEach((k, pos) -> ts.putLong(k, pos.asLong()));
        n.put("tempStations", ts);
        n.putString("lastError", lastError);
        NbtList plan = new NbtList();
        for (String line : planDump) {
            plan.add(NbtString.of(line));
        }
        n.put("plan", plan);
        return n;
    }

    public static BuilderRecord fromNbt(NbtCompound n) {
        BuilderRecord r = new BuilderRecord(n.getUuid("id"));
        if (n.contains("village")) {
            r.villageId = n.getUuid("village");
        }
        if (n.contains("project")) {
            r.projectId = n.getUuid("project");
        }
        NbtCompound s = n.getCompound("stock");
        for (String k : s.getKeys()) {
            r.stock.put(k, s.getInt(k));
        }
        if (n.contains("tempStation")) {
            r.tempStation = BlockPos.fromLong(n.getLong("tempStation"));
            r.tempStationBlock = n.getString("tempStationBlock");
            if (!r.tempStationBlock.isEmpty()) {
                r.tempStations.put(r.tempStationBlock, r.tempStation); // mundos salvos antes das duas estações
            }
        }
        NbtCompound ts = n.getCompound("tempStations");
        for (String k : ts.getKeys()) {
            r.tempStations.put(k, BlockPos.fromLong(ts.getLong(k)));
        }
        r.lastError = n.getString("lastError");
        NbtList plan = n.getList("plan", NbtElement.STRING_TYPE);
        for (int i = 0; i < plan.size(); i++) {
            r.planDump.add(plan.getString(i));
        }
        return r;
    }
}
