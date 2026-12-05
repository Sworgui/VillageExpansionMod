package dev.villageexpansion.world;

import java.util.ArrayList;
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
        projects.put(p.id, p);
        markDirty();
    }

    public Collection<Project> projects() {
        return projects.values();
    }

    public List<Project> projectsOf(UUID villageId) {
        List<Project> out = new ArrayList<>();
        for (Project p : projects.values()) {
            if (villageId != null && villageId.equals(p.villageId)) {
                out.add(p);
            }
        }
        return out;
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
        return d;
    }
}
