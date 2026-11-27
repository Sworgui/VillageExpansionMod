package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.core.Need;
import dev.villageexpansion.core.RecipeDef;
import dev.villageexpansion.core.Station;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.SpecialCraftingRecipe;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;

/**
 * Índice compartilhado de receitas (saída -> receitas), construído em lotes pequenos por tick
 * para não causar picos com muitos mods. Consulta o RecipeManager: receitas de qualquer mod.
 */
public final class RecipeIndex {
    private Map<String, List<RecipeDef>> ready = Collections.emptyMap();
    private Map<String, List<RecipeDef>> building;
    private List<RecipeEntry<?>> pending;
    private int cursor;
    private boolean isReady;
    private List<String> fuels;

    public synchronized void invalidate() {
        isReady = false;
        pending = null;
        building = null;
        fuels = null;
    }

    public boolean ready() {
        return isReady;
    }

    public int size() {
        return ready.size();
    }

    public List<RecipeDef> recipesFor(String item) {
        return ready.getOrDefault(item, List.of());
    }

    /** Chamado a cada tick; processa no máximo um lote. */
    public synchronized void step(ServerWorld world) {
        if (isReady) {
            return;
        }
        if (pending == null) {
            pending = new ArrayList<>(world.getRecipeManager().values());
            building = new HashMap<>();
            cursor = 0;
        }
        int end = Math.min(pending.size(), cursor + ModConfig.recipeIndexBatch);
        for (; cursor < end; cursor++) {
            try {
                index(world, pending.get(cursor));
            } catch (RuntimeException e) {
                if (ModConfig.verbose) {
                    ModConfig.LOG.warn("Receita ignorada ({}): {}", pending.get(cursor).id(), e.toString());
                }
            }
        }
        if (cursor >= pending.size()) {
            ready = building;
            building = null;
            pending = null;
            isReady = true;
            ModConfig.LOG.info("Índice de receitas pronto: {} itens com receita", ready.size());
        }
    }

    private void index(ServerWorld world, RecipeEntry<?> entry) {
        Recipe<?> r = entry.value();
        if (r instanceof SpecialCraftingRecipe) {
            return;
        }
        RecipeType<?> type = r.getType();
        Station station;
        boolean smelt = false;
        if (type == RecipeType.CRAFTING) {
            station = smallGrid(r) ? Station.NONE : Station.CRAFTING_TABLE;
        } else if (type == RecipeType.SMELTING) {
            station = Station.FURNACE;
            smelt = true;
        } else {
            return;
        }
        ItemStack result = r.getResult(world.getRegistryManager());
        if (result.isEmpty()) {
            return;
        }
        String out = Registries.ITEM.getId(result.getItem()).toString();

        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, List<String>> alts = new HashMap<>();
        for (Ingredient ing : r.getIngredients()) {
            if (ing.isEmpty()) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            for (ItemStack s : ing.getMatchingStacks()) {
                String id = Registries.ITEM.getId(s.getItem()).toString();
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
            if (ids.isEmpty() || ids.contains(out)) {
                return; // impossível ou autorreferente
            }
            Collections.sort(ids);
            String key = String.join("|", ids);
            counts.merge(key, 1, Integer::sum);
            alts.put(key, ids);
        }
        if (counts.isEmpty()) {
            return;
        }
        List<Need> needs = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            needs.add(new Need(List.copyOf(alts.get(e.getKey())), e.getValue()));
        }
        if (smelt) {
            needs.add(new Need(fuels(), 1));
        }
        boolean vanilla = entry.id().getNamespace().equals("minecraft");
        RecipeDef def = new RecipeDef(entry.id().toString(), out, result.getCount(), List.copyOf(needs), station, vanilla);
        building.computeIfAbsent(out, k -> new ArrayList<>()).add(def);
    }

    private static boolean smallGrid(Recipe<?> r) {
        if (r instanceof ShapedRecipe s) {
            return s.getWidth() <= 2 && s.getHeight() <= 2;
        }
        return r.getIngredients().size() <= 4;
    }

    private List<String> fuels() {
        if (fuels == null) {
            List<String> f = new ArrayList<>();
            f.add("minecraft:charcoal");
            f.add("minecraft:coal");
            for (net.minecraft.item.Item item : Registries.ITEM) {
                if (item.getDefaultStack().isIn(ItemTags.LOGS_THAT_BURN)) {
                    f.add(Registries.ITEM.getId(item).toString());
                }
            }
            fuels = List.copyOf(f);
        }
        return fuels;
    }
}
