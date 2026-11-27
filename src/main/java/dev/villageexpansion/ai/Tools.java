package dev.villageexpansion.ai;

import dev.villageexpansion.core.ToolFamily;
import dev.villageexpansion.core.ToolRules;
import dev.villageexpansion.core.ToolSpec;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.AxeItem;
import net.minecraft.item.HoeItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PickaxeItem;
import net.minecraft.item.ShovelItem;
import net.minecraft.item.SwordItem;
import net.minecraft.item.ToolItem;
import net.minecraft.registry.Registries;

/** Busca e troca segura de ferramentas (mão principal, mão secundária, inventário). Nunca perde itens. */
final class Tools {
    private Tools() {
    }

    static final int MAIN = -1;
    static final int OFF = -2;

    static String idOf(ItemStack s) {
        return Registries.ITEM.getId(s.getItem()).toString();
    }

    static Optional<ToolSpec> spec(ItemStack s) {
        if (s.isEmpty()) {
            return Optional.empty();
        }
        Optional<ToolSpec> p = ToolRules.parse(idOf(s));
        if (p.isPresent()) {
            return p;
        }
        Item item = s.getItem();
        ToolFamily fam = null;
        if (item instanceof PickaxeItem) {
            fam = ToolFamily.PICKAXE;
        } else if (item instanceof AxeItem) {
            fam = ToolFamily.AXE;
        } else if (item instanceof ShovelItem) {
            fam = ToolFamily.SHOVEL;
        } else if (item instanceof HoeItem) {
            fam = ToolFamily.HOE;
        } else if (item instanceof SwordItem) {
            fam = ToolFamily.SWORD;
        }
        if (fam == null || !(item instanceof ToolItem ti)) {
            return Optional.empty();
        }
        String tag = ti.getMaterial().getInverseTag().id().getPath();
        int level = tag.contains("wooden") || tag.contains("gold") ? 0
                : tag.contains("stone") ? 1 : tag.contains("iron") ? 2 : 3;
        return Optional.of(new ToolSpec(idOf(s), fam, level, 4f + level));
    }

    private static ItemStack at(VillagerEntity v, int loc) {
        if (loc == MAIN) {
            return v.getMainHandStack();
        }
        if (loc == OFF) {
            return v.getOffHandStack();
        }
        return v.getInventory().getStack(loc);
    }

    /** Localização da melhor ferramenta que satisfaz (família, nível); Integer.MIN_VALUE se não houver. */
    static int findBest(VillagerEntity v, ToolFamily fam, int level) {
        int best = Integer.MIN_VALUE;
        float bestSpeed = -1;
        SimpleInventory inv = v.getInventory();
        int n = inv.size();
        for (int loc = OFF; loc < n; loc++) {
            Optional<ToolSpec> s = spec(at(v, loc));
            if (s.isPresent() && ToolRules.satisfies(s.get(), fam, level) && s.get().speed() > bestSpeed) {
                bestSpeed = s.get().speed();
                best = loc;
            }
        }
        return best;
    }

    /** Equipa na mão principal trocando de lugar (troca atômica: nada é duplicado nem perdido). */
    static void equip(VillagerEntity v, int loc) {
        if (loc == MAIN || loc == Integer.MIN_VALUE) {
            return;
        }
        ItemStack main = v.getMainHandStack();
        ItemStack picked = at(v, loc);
        if (picked.isEmpty()) {
            return;
        }
        if (loc == OFF) {
            v.equipStack(EquipmentSlot.OFFHAND, main);
        } else {
            v.getInventory().setStack(loc, main);
        }
        v.equipStack(EquipmentSlot.MAINHAND, picked);
    }

    static Map<ToolFamily, Integer> levels(VillagerEntity v) {
        Map<ToolFamily, Integer> m = new EnumMap<>(ToolFamily.class);
        for (int loc = OFF; loc < v.getInventory().size(); loc++) {
            Optional<ToolSpec> s = spec(at(v, loc));
            s.ifPresent(t -> m.merge(t.family(), t.level(), Math::max));
        }
        return m;
    }

    /** Guarda a ferramenta no inventário; se estiver cheio usa a mão; por último, dropa (preserva o item). */
    static void give(VillagerEntity v, ItemStack s) {
        ItemStack left = v.getInventory().addStack(s);
        if (left.isEmpty()) {
            return;
        }
        if (v.getMainHandStack().isEmpty()) {
            v.equipStack(EquipmentSlot.MAINHAND, left);
        } else {
            v.dropStack(left);
        }
    }
}
