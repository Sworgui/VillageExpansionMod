package dev.villageexpansion.world;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

/** Uma vila criada/expandida por construtores. Só é "finalizada" quando o Sino existe. */
public final class VillageRecord {
    public final UUID id;
    public BlockPos center;
    public String style = "plains";
    public boolean hasBell;
    /** Canto da cascalheira da vila (poço de terra/areia), ou null se ainda não existe. */
    /** Baú de depósito da vila (encostado numa Mesa do Construtor). */
    public BlockPos depot;
    /** Próxima vistoria de danos nas obras concluídas (não é salvo: recomeça a cada carregamento). */
    public transient long nextRepairCheck;
    public BlockPos pit;
    /** Quantas células do poço já foram escavadas (ver {@link dev.villageexpansion.core.PitPlan}). */
    public int pitDone;
    /** Último lugar onde cada recurso foi obtido: atalho para a próxima busca (compartilhado na vila). */
    public final Map<String, BlockPos> lastResource = new LinkedHashMap<>();
    /** Veios do subsolo que ficaram pela metade (item -> lugar): o construtor volta neles quando precisar. */
    public final Map<String, BlockPos> veins = new LinkedHashMap<>();

    public VillageRecord(UUID id, BlockPos center) {
        this.id = id;
        this.center = center;
    }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putUuid("id", id);
        n.putLong("center", center.asLong());
        n.putString("style", style);
        n.putBoolean("bell", hasBell);
        if (depot != null) {
            n.putLong("depot", depot.asLong());
        }
        if (pit != null) {
            n.putLong("pit", pit.asLong());
            n.putInt("pitDone", pitDone);
        }
        NbtCompound lr = new NbtCompound();
        for (Map.Entry<String, BlockPos> e : lastResource.entrySet()) {
            lr.putLong(e.getKey(), e.getValue().asLong());
        }
        n.put("lastRes", lr);
        NbtCompound vn = new NbtCompound();
        for (Map.Entry<String, BlockPos> e : veins.entrySet()) {
            vn.putLong(e.getKey(), e.getValue().asLong());
        }
        n.put("veins", vn);
        return n;
    }

    public static VillageRecord fromNbt(NbtCompound n) {
        VillageRecord v = new VillageRecord(n.getUuid("id"), BlockPos.fromLong(n.getLong("center")));
        v.style = n.getString("style");
        v.hasBell = n.getBoolean("bell");
        if (n.contains("depot")) {
            v.depot = BlockPos.fromLong(n.getLong("depot"));
        }
        if (n.contains("pit")) {
            v.pit = BlockPos.fromLong(n.getLong("pit"));
            v.pitDone = n.getInt("pitDone");
        }
        NbtCompound lr = n.getCompound("lastRes");
        for (String k : lr.getKeys()) {
            v.lastResource.put(k, BlockPos.fromLong(lr.getLong(k)));
        }
        NbtCompound vn = n.getCompound("veins");
        for (String k : vn.getKeys()) {
            v.veins.put(k, BlockPos.fromLong(vn.getLong(k)));
        }
        return v;
    }
}
