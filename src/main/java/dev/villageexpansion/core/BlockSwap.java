package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Famílias de materiais equivalentes: trocar um pelo outro muda a cor/variante, não a construção.
 * Serve para a casa não ficar com blocos faltando quando o material do template não existe na região
 * (por exemplo <i>red sand</i> numa vila que não é de badlands, ou <i>cobbled deepslate</i> na superfície).
 *
 * <p>A troca é feita por pedaços do nome do bloco, nos dois sentidos, então ela vale para todas as variantes
 * (lajota, escada, parede, polido, liso...) sem precisar listar cada uma.
 */
public final class BlockSwap {
    private BlockSwap() {
    }

    /** Pares equivalentes: {de, para}. A ordem indica a preferência quando ambos existem. */
    private static final String[][] PAIRS = {
            {"red_sand", "sand"},
            {"cobbled_deepslate", "cobblestone"},
            {"polished_deepslate", "stone"},
            {"deepslate_bricks", "stone_bricks"},
            {"deepslate_tiles", "stone_bricks"},
            {"deepslate", "stone"},
            {"mossy_cobblestone", "cobblestone"},
            {"mossy_stone_bricks", "stone_bricks"},
            {"cracked_stone_bricks", "stone_bricks"},
            {"chiseled_stone_bricks", "stone_bricks"},
            {"polished_granite", "stone"},
            {"polished_diorite", "stone"},
            {"polished_andesite", "stone"},
            {"granite", "stone"},
            {"diorite", "stone"},
            {"andesite", "stone"},
            {"tuff", "stone"},
            {"calcite", "stone"},
            {"coarse_dirt", "dirt"},
            {"rooted_dirt", "dirt"},
            {"podzol", "dirt"},
            {"mycelium", "dirt"},
            {"packed_mud", "dirt"},
            {"mud", "dirt"},
            {"smooth_sandstone", "sandstone"},
            {"chiseled_sandstone", "sandstone"},
            {"cut_sandstone", "sandstone"},
            {"smooth_stone", "stone"},
    };

    private static final List<String> COLORS = List.of("white", "orange", "magenta", "light_blue", "yellow",
            "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    /** Blocos coloridos cuja cor não importa para a obra: a versão sem cor serve. */
    private static final List<String> COLORED = List.of("terracotta", "glazed_terracotta", "concrete",
            "concrete_powder", "stained_glass", "stained_glass_pane");

    private static String namespace(String id) {
        int i = id.indexOf(':');
        return i < 0 ? "minecraft" : id.substring(0, i);
    }

    private static String path(String id) {
        int i = id.indexOf(':');
        return i < 0 ? id : id.substring(i + 1);
    }

    /**
     * Materiais que podem substituir {@code item}, do mais parecido para o menos. Não inclui o próprio item,
     * e não trata madeira (isso é da paleta de bioma). Quem chama precisa checar se o id existe no registro.
     */
    public static List<String> alternatives(String item) {
        if (item == null) {
            return List.of();
        }
        String ns = namespace(item);
        String p = path(item);
        Set<String> out = new LinkedHashSet<>();
        // cor irrelevante: cyan_terracotta -> terracotta
        for (String kind : COLORED) {
            for (String color : COLORS) {
                String prefix = color + "_";
                if (p.equals(prefix + kind)) {
                    out.add(ns + ":" + kind);
                }
            }
        }
        // pares, no sentido "variante -> base"
        for (String[] pair : PAIRS) {
            if (p.contains(pair[0])) {
                out.add(ns + ":" + p.replace(pair[0], pair[1]));
            }
        }
        // pares, no sentido "base -> variante" (badlands tem red sand, não sand)
        for (String[] pair : PAIRS) {
            if (p.contains(pair[1]) && !p.contains(pair[0])) {
                out.add(ns + ":" + p.replace(pair[1], pair[0]));
            }
        }
        out.remove(item);
        return new ArrayList<>(out);
    }
}
