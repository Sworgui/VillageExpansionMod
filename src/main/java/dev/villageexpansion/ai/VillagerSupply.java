package dev.villageexpansion.ai;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

/**
 * Itens que villagers de certas profissões fornecem aos construtores sem custo
 * (ex.: o Ferreiro atualiza ferramentas; o Pastor dá lã).
 */
public final class VillagerSupply {
    private VillagerSupply() {
    }

    public static String professionOf(VillagerEntity v) {
        return Registries.VILLAGER_PROFESSION.getId(v.getVillagerData().getProfession()).getPath();
    }

    public static boolean provides(String profession, String item) {
        String path = item.contains(":") ? item.substring(item.indexOf(':') + 1) : item;
        switch (profession) {
            case "toolsmith":
                return path.matches("(wooden|stone|iron)_(pickaxe|axe|shovel|hoe)") || path.equals("iron_ingot");
            case "weaponsmith":
                return path.matches("(wooden|stone|iron)_(sword|axe)") || path.equals("iron_ingot");
            case "armorer":
                return path.equals("iron_ingot");
            case "shepherd":
                return path.equals("white_wool");
            case "mason":
                return List.of("cobblestone", "stone", "stone_bricks", "bricks", "terracotta", "sandstone").contains(path);
            case "fletcher":
                return path.equals("stick");
            case "leatherworker":
                return path.equals("leather");
            case "librarian":
            case "cartographer":
                return path.equals("paper");
            default:
                return false;
        }
    }

    public static Set<String> nearbyProfessions(ServerWorld w, VillagerEntity self, int radius) {
        Set<String> out = new HashSet<>();
        Box box = self.getBoundingBox().expand(radius);
        for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, box, e -> e != self && e.isAlive())) {
            out.add(professionOf(v));
        }
        return out;
    }

    public static Optional<VillagerEntity> find(ServerWorld w, VillagerEntity self, String item, int radius) {
        Box box = self.getBoundingBox().expand(radius);
        VillagerEntity best = null;
        double bd = Double.MAX_VALUE;
        for (VillagerEntity v : w.getEntitiesByClass(VillagerEntity.class, box, e -> e != self && e.isAlive())) {
            if (provides(professionOf(v), item)) {
                double d = v.squaredDistanceTo(self);
                if (d < bd) {
                    bd = d;
                    best = v;
                }
            }
        }
        return Optional.ofNullable(best);
    }
}
