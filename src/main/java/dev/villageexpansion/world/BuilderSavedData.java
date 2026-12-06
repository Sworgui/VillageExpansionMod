package dev.villageexpansion.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;

/** Vilas, projetos e construtores persistidos por dimensão (data/villageexpansion.dat). */
public final class BuilderSavedData extends PersistentState {
    private static final PersistentState.Type<BuilderSavedData> TYPE =
            new PersistentState.Type<>(BuilderSavedData::new, BuilderSavedData::fromNbt, null);

    private final Map<UUID, VillageRecord> villages = new LinkedHashMap<>();
    private final Map<UUID, Project> projects = new LinkedHashMap<>();
    private final Map<UUID, BuilderRecord> builders = new LinkedHashMap<>();
    private final Map<UUID, MineRecord> mines = new LinkedHashMap<>();

    public static BuilderSavedData get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "villageexpansion");
    }

    public Collection<VillageRecord> villages() {
        return villages.values();
    }

    public VillageRecord village(UUID id) {
        return id == null ? null : villages.get(id);
    }

    public void put(VillageRecord v) {
        villages.put(v.id, v);
        markDirty();
    }

    public Project project(UUID id) {
        return id == null ? null : projects.get(id);
    }

    public void put(Project p) {
        bumpCache();
        projects.put(p.id, p);
        markDirty();
    }

    /** A mina ativa da vila (uma só por vila: os construtores compartilham e só criam novos corredores). */
    public MineRecord mineOf(UUID villageId) {
        if (villageId == null) {
            return null;
        }
        for (MineRecord m : mines.values()) {
            if (villageId.equals(m.villageId) && m.status == MineRecord.Status.ACTIVE) {
                return m;
            }
        }
        return null;
    }

    public void put(MineRecord m) {
        mines.put(m.id, m);
        markDirty();
    }

    public Collection<Project> projects() {
        return projects.values();
    }

    /** Cache por vila: projectsOf é chamado em laços quentes (zona de coleta, vizinhança de obra). */
    private final transient Map<UUID, List<Project>> byVillage = new HashMap<>();
    private transient int cacheStamp = -1;
    private transient int stamp;

    public List<Project> projectsOf(UUID villageId) {
        if (villageId == null) {
            return List.of();
        }
        if (cacheStamp != stamp) {
            byVillage.clear();
            cacheStamp = stamp;
        }
        List<Project> hit = byVillage.get(villageId);
        if (hit != null) {
            return hit;
        }
        List<Project> out = new ArrayList<>();
        for (Project p : projects.values()) {
            if (villageId.equals(p.villageId)) {
                out.add(p);
            }
        }
        List<Project> view = java.util.Collections.unmodifiableList(out);
        byVillage.put(villageId, view);
        return view;
    }

    /** Qualquer mudança em projetos invalida o cache. */
    private void bumpCache() {
        stamp++;
    }

    /** Remove obras abandonadas antigas: elas não voltam e só incham o save. */
    /** Tira a obra da fila de vez (plano quebrado pelo jogador). */
    public void removeProject(UUID id) {
        if (projects.remove(id) != null) {
            bumpCache();
            markDirty();
        }
    }

    public int pruneAbandoned() {
        int before = projects.size();
        projects.values().removeIf(p -> p.status == Project.Status.ABANDONED);
        if (projects.size() != before) {
            bumpCache();
            markDirty();
        }
        return before - projects.size();
    }

    public BuilderRecord builder(UUID id) {
        BuilderRecord r = builders.get(id);
        if (r == null) {
            r = new BuilderRecord(id);
            builders.put(id, r);
            markDirty();
        }
        return r;
    }

    public Collection<BuilderRecord> builders() {
        return builders.values();
    }

    public void removeBuilder(UUID id) {
        if (builders.remove(id) != null) {
            markDirty();
        }
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        NbtList vl = new NbtList();
        villages.values().forEach(v -> vl.add(v.toNbt()));
        nbt.put("villages", vl);
        NbtList pl = new NbtList();
        projects.values().forEach(p -> pl.add(p.toNbt()));
        nbt.put("projects", pl);
        NbtList bl = new NbtList();
        builders.values().forEach(b -> bl.add(b.toNbt()));
        nbt.put("builders", bl);
        NbtList ml = new NbtList();
        mines.values().forEach(m -> ml.add(m.toNbt()));
        nbt.put("mines", ml);
        return nbt;
    }

    public static BuilderSavedData fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        BuilderSavedData d = new BuilderSavedData();
        NbtList vl = nbt.getList("villages", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < vl.size(); i++) {
            VillageRecord v = VillageRecord.fromNbt(vl.getCompound(i));
            d.villages.put(v.id, v);
        }
        NbtList pl = nbt.getList("projects", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < pl.size(); i++) {
            Project p = Project.fromNbt(pl.getCompound(i));
            d.projects.put(p.id, p);
        }
        NbtList bl = nbt.getList("builders", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < bl.size(); i++) {
            BuilderRecord b = BuilderRecord.fromNbt(bl.getCompound(i));
            d.builders.put(b.id, b);
        }
        NbtList ml = nbt.getList("mines", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < ml.size(); i++) {
            MineRecord m = MineRecord.fromNbt(ml.getCompound(i));
            d.mines.put(m.id, m);
        }
        return d;
    }
}
