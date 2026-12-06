package dev.villageexpansion.ai;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.LeaseManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;

/**
 * Descobre construtores, mantém um controlador por Villager e distribui o tick.
 * O índice de receitas e as reservas (leases) são compartilhados; cada controlador guarda seu próprio estado.
 */
public final class BuilderManager {
    private BuilderManager() {
    }

    public static final RecipeIndex INDEX = new RecipeIndex();
    private static final Map<UUID, BuilderController> CONTROLLERS = new HashMap<>();
    private static final Map<UUID, Long> SUSPENDED = new HashMap<>();
    private static final Map<RegistryKey<World>, LeaseManager<String>> LEASES = new HashMap<>();

    public static LeaseManager<String> leases(ServerWorld w) {
        return LEASES.computeIfAbsent(w.getRegistryKey(), k -> new LeaseManager<>());
    }

    private static int pruneTick;

    public static void onWorldTick(ServerWorld world) {
        if (++pruneTick % 24000 == 0) {
            int gone = dev.villageexpansion.world.BuilderSavedData.get(world).pruneAbandoned();
            if (gone > 0) {
                dev.villageexpansion.config.ModConfig.LOG.info("{} obras abandonadas removidas do save", gone);
            }
        }
        if (ModContent.BUILDER == null) {
            return;
        }
        if (world.getRegistryKey() == World.OVERWORLD) {
            INDEX.step(world);
        }
        long t = world.getTime();
        if (t % 20 == 0) {
            discover(world);
        }
        if (t % 200 == 0) {
            leases(world).purge(t);
        }
        for (BuilderController c : new ArrayList<>(CONTROLLERS.values())) {
            if (c.world != world) {
                continue;
            }
            if (c.v.isRemoved()) {
                continue;
            }
            Long until = SUSPENDED.get(c.v.getUuid());
            if (until != null) {
                if (t < until) {
                    continue;
                }
                SUSPENDED.remove(c.v.getUuid());
            }
            try {
                c.tick();
            } catch (RuntimeException e) {
                // um construtor com defeito nunca derruba o servidor
                ModConfig.LOG.error("Erro no construtor " + c.v.getUuid() + "; suspenso por 10s", e);
                SUSPENDED.put(c.v.getUuid(), t + 200);
                try {
                    c.hardReset();
                } catch (RuntimeException ignored) {
                    // ignora
                }
            }
        }
    }

    private static void discover(ServerWorld world) {
        List<? extends VillagerEntity> found = world.getEntitiesByType(EntityType.VILLAGER,
                e -> e.isAlive() && e.getVillagerData().getProfession() == ModContent.BUILDER);
        Set<UUID> seen = new HashSet<>();
        for (VillagerEntity v : found) {
            seen.add(v.getUuid());
            BuilderController c = CONTROLLERS.get(v.getUuid());
            if (c == null || c.v != v) {
                if (c != null) {
                    c.dispose();
                }
                CONTROLLERS.put(v.getUuid(), new BuilderController(world, v));
            }
        }
        List<UUID> gone = new ArrayList<>();
        for (Map.Entry<UUID, BuilderController> e : CONTROLLERS.entrySet()) {
            if (e.getValue().world == world && !seen.contains(e.getKey())) {
                gone.add(e.getKey());
            }
        }
        for (UUID id : gone) {
            BuilderController c = CONTROLLERS.remove(id);
            if (c != null) {
                c.dispose();
            }
        }
    }

    public static List<BuilderController> controllers(ServerWorld w) {
        List<BuilderController> out = new ArrayList<>();
        for (BuilderController c : CONTROLLERS.values()) {
            if (c.world == w) {
                out.add(c);
            }
        }
        return out;
    }

    /** Faz quem estiver nesta obra largá-la (o plano foi quebrado). */
    public static void release(ServerWorld w, UUID projectId) {
        for (BuilderController c : controllers(w)) {
            if (projectId.equals(c.projectId())) {
                c.releaseProject();
            }
        }
    }

    public static BuilderController controllerOf(UUID id) {
        return CONTROLLERS.get(id);
    }

    public static void onReload() {
        INDEX.invalidate();
        Sources.invalidate();
        Blueprint.clearCache();
        HouseTemplates.clearCache();
    }

    public static void onServerStopped() {
        for (BuilderController c : CONTROLLERS.values()) {
            c.dispose();
        }
        CONTROLLERS.clear();
        SUSPENDED.clear();
        LEASES.clear();
        INDEX.invalidate();
        Sources.invalidate();
        Blueprint.clearCache();
        HouseTemplates.clearCache();
    }
}
