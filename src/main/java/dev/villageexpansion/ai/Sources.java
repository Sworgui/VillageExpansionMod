package dev.villageexpansion.ai;

import dev.villageexpansion.core.GatherInfo;
import dev.villageexpansion.core.ToolFamily;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;

/** Mapeia item -> blocos do mundo que o fornecem diretamente (e a ferramenta exigida). */
public final class Sources {
    private Sources() {
    }

    public static final String WOOL = "minecraft:white_wool";

    private record Def(List<Block> blocks, GatherInfo info) {
    }

    private static Map<String, Def> table;

    /** Itens que praticamente não existem na superfície: vão direto para a mina, sem busca ao redor. */
    private static final Set<String> MINE_FIRST = Set.of("minecraft:cobbled_deepslate", "minecraft:diamond",
            "minecraft:redstone", "minecraft:lapis_lazuli");
    /**
     * Recursos de caverna/subsolo: se não houver nenhum por perto (em afloramento), vêm da mina.
     * Pedra, carvão, ferro, cobre, ouro, redstone, lápis e esmeralda entram aqui.
     */
    private static final Set<String> MINABLE = Set.of("minecraft:cobblestone", "minecraft:cobbled_deepslate",
            "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff", "minecraft:coal",
            "minecraft:raw_iron", "minecraft:raw_copper", "minecraft:raw_gold", "minecraft:diamond",
            "minecraft:redstone", "minecraft:lapis_lazuli", "minecraft:emerald", "minecraft:obsidian",
            "minecraft:flint");

    public static boolean mineFirst(String item) {
        return MINE_FIRST.contains(item);
    }

    public static boolean minable(String item) {
        return MINABLE.contains(item);
    }

    /** Y (pés) em que o item costuma ser mais abundante; Integer.MAX_VALUE = qualquer profundidade serve. */
    public static int preferredY(String item) {
        switch (item) {
            case "minecraft:raw_iron":
                return 16;
            case "minecraft:raw_copper":
                return 40;
            case "minecraft:cobbled_deepslate":
                return -8;
            case "minecraft:raw_gold":
                return -16;
            case "minecraft:lapis_lazuli":
                return 0;
            case "minecraft:coal":
                return 48;
            case "minecraft:diamond":
            case "minecraft:redstone":
            case "minecraft:obsidian":
                return -54;
            default:
                return Integer.MAX_VALUE;
        }
    }

    public static synchronized void invalidate() {
        table = null;
    }

    private static synchronized Map<String, Def> table() {
        if (table == null) {
            table = build();
        }
        return table;
    }

    public static Optional<GatherInfo> info(String item) {
        if (WOOL.equals(item)) {
            return Optional.of(GatherInfo.sheep());
        }
        Def d = table().get(item);
        return d == null ? Optional.empty() : Optional.of(d.info());
    }

    public static List<Block> blocks(String item) {
        Def d = table().get(item);
        return d == null ? List.of() : d.blocks();
    }

    private static Map<String, Def> build() {
        Map<String, List<Block>> m = new LinkedHashMap<>();
        for (Block b : Registries.BLOCK) {
            BlockState s = b.getDefaultState();
            if (s.isIn(BlockTags.LOGS)) {
                Identifier id = Registries.BLOCK.getId(b);
                if (id.getPath().startsWith("stripped_")) {
                    continue;
                }
                add(m, Registries.ITEM.getId(b.asItem()).toString(), b);
            }
        }
        fixed(m, "cobblestone", "stone");
        fixed(m, "cobbled_deepslate", "deepslate");
        fixed(m, "dirt", "dirt", "grass_block", "podzol", "mycelium");
        fixed(m, "sand", "sand");
        fixed(m, "red_sand", "red_sand");
        fixed(m, "gravel", "gravel");
        fixed(m, "flint", "gravel");
        fixed(m, "clay_ball", "clay");
        fixed(m, "andesite", "andesite");
        fixed(m, "diorite", "diorite");
        fixed(m, "granite", "granite");
        fixed(m, "sandstone", "sandstone");
        fixed(m, "red_sandstone", "red_sandstone");
        fixed(m, "terracotta", "terracotta");
        fixed(m, "coal", "coal_ore", "deepslate_coal_ore");
        fixed(m, "raw_iron", "iron_ore", "deepslate_iron_ore");
        fixed(m, "raw_copper", "copper_ore", "deepslate_copper_ore");
        fixed(m, "raw_gold", "gold_ore", "deepslate_gold_ore");
        fixed(m, "diamond", "diamond_ore", "deepslate_diamond_ore");
        fixed(m, "redstone", "redstone_ore", "deepslate_redstone_ore");
        fixed(m, "lapis_lazuli", "lapis_ore", "deepslate_lapis_ore");
        fixed(m, "emerald", "emerald_ore", "deepslate_emerald_ore");
        fixed(m, "tuff", "tuff");
        fixed(m, "obsidian", "obsidian");

        Map<String, Def> out = new HashMap<>();
        for (Map.Entry<String, List<Block>> e : m.entrySet()) {
            if (!e.getValue().isEmpty()) {
                out.put(e.getKey(), new Def(List.copyOf(e.getValue()), infoOf(e.getValue().get(0).getDefaultState())));
            }
        }
        return out;
    }

    private static void fixed(Map<String, List<Block>> m, String item, String... blocks) {
        for (String b : blocks) {
            Identifier id = Identifier.of("minecraft", b);
            if (Registries.BLOCK.containsId(id)) {
                add(m, "minecraft:" + item, Registries.BLOCK.get(id));
            }
        }
    }

    private static void add(Map<String, List<Block>> m, String item, Block b) {
        m.computeIfAbsent(item, k -> new ArrayList<>()).add(b);
    }

    public static ToolFamily familyOf(BlockState s) {
        if (s.isIn(BlockTags.PICKAXE_MINEABLE)) {
            return ToolFamily.PICKAXE;
        }
        if (s.isIn(BlockTags.AXE_MINEABLE)) {
            return ToolFamily.AXE;
        }
        if (s.isIn(BlockTags.SHOVEL_MINEABLE)) {
            return ToolFamily.SHOVEL;
        }
        if (s.isIn(BlockTags.HOE_MINEABLE)) {
            return ToolFamily.HOE;
        }
        return null;
    }

    public static int levelOf(BlockState s) {
        if (s.isIn(BlockTags.NEEDS_DIAMOND_TOOL)) {
            return 3;
        }
        if (s.isIn(BlockTags.NEEDS_IRON_TOOL)) {
            return 2;
        }
        if (s.isIn(BlockTags.NEEDS_STONE_TOOL)) {
            return 1;
        }
        return 0;
    }

    private static GatherInfo infoOf(BlockState s) {
        ToolFamily fam = familyOf(s);
        return GatherInfo.block(fam, levelOf(s), fam != null && s.isToolRequired());
    }
}
