package dev.villageexpansion.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Catálogo de obras que uma Planta de Obra pode conter. Cada entrada aponta para um sufixo de template vanilla
 * (o estilo do bioma entra na hora de construir), tem raridade e custo em redstone.
 *
 * <p>Lógica pura: dá para testar sem o jogo.
 */
public final class PlanCatalog {
    private PlanCatalog() {
    }

    public enum Rarity { COMUM, INCOMUM, RARA }

    /**
     * @param id        identificador curto, salvo no papel
     * @param suffix    sufixo do template vanilla (village/&lt;estilo&gt;/houses/&lt;estilo&gt;_&lt;sufixo&gt;)
     * @param nameKey   chave de tradução do nome da obra
     * @param hintKey   chave da dica mostrada na mesa, antes de se saber o que é
     * @param rarity    raridade
     * @param redstone  custo em redstone
     * @param job       é prédio de profissão
     */
    public record Entry(String id, String suffix, String nameKey, String hintKey, Rarity rarity,
                       int redstone, boolean job) {
    }

    private static final List<Entry> ALL = List.of(
            new Entry("small_house", "small_house_1", "plan.villageexpansion.small_house",
                    "hint.villageexpansion.small_house", Rarity.COMUM, 2, false),
            new Entry("medium_house", "medium_house_1", "plan.villageexpansion.medium_house",
                    "hint.villageexpansion.medium_house", Rarity.COMUM, 4, false),
            new Entry("big_house", "big_house_1", "plan.villageexpansion.big_house",
                    "hint.villageexpansion.big_house", Rarity.INCOMUM, 7, false),
            new Entry("butcher", "butcher_shop_1", "plan.villageexpansion.butcher",
                    "hint.villageexpansion.butcher", Rarity.INCOMUM, 8, true),
            new Entry("fletcher", "fletcher_house_1", "plan.villageexpansion.fletcher",
                    "hint.villageexpansion.fletcher", Rarity.INCOMUM, 8, true),
            new Entry("shepherd", "shepherds_house_1", "plan.villageexpansion.shepherd",
                    "hint.villageexpansion.shepherd", Rarity.INCOMUM, 8, true),
            new Entry("tannery", "tannery_1", "plan.villageexpansion.tannery",
                    "hint.villageexpansion.tannery", Rarity.INCOMUM, 9, true),
            new Entry("mason", "masons_house_1", "plan.villageexpansion.mason",
                    "hint.villageexpansion.mason", Rarity.INCOMUM, 10, true),
            new Entry("cartographer", "cartographer_house_1", "plan.villageexpansion.cartographer",
                    "hint.villageexpansion.cartographer", Rarity.RARA, 12, true),
            new Entry("armorer", "armorer_house_1", "plan.villageexpansion.armorer",
                    "hint.villageexpansion.armorer", Rarity.RARA, 14, true),
            new Entry("toolsmith", "tool_smith_1", "plan.villageexpansion.toolsmith",
                    "hint.villageexpansion.toolsmith", Rarity.RARA, 14, true),
            new Entry("weaponsmith", "weaponsmith_1", "plan.villageexpansion.weaponsmith",
                    "hint.villageexpansion.weaponsmith", Rarity.RARA, 15, true),
            new Entry("library", "library_1", "plan.villageexpansion.library",
                    "hint.villageexpansion.library", Rarity.RARA, 16, true),
            new Entry("temple", "temple_1", "plan.villageexpansion.temple",
                    "hint.villageexpansion.temple", Rarity.RARA, 18, true));

    public static List<Entry> all() {
        return ALL;
    }

    public static Entry byId(String id) {
        for (Entry p : ALL) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    /** Papel gasto por planta. */
    public static int paperCost() {
        return 1;
    }

    /**
     * As três opções que a mesa oferece para uma dada semente, como na mesa de encantamento: uma barata,
     * uma do meio e uma cara. A semente vem do lugar da mesa e do jogador, então as opções só mudam quando
     * uma planta é retirada.
     */
    public static List<Entry> offers(long seed) {
        Random r = new Random(seed);
        List<Entry> out = new ArrayList<>();
        out.add(pick(r, Rarity.COMUM, out));
        out.add(pick(r, Rarity.INCOMUM, out));
        out.add(r.nextInt(100) < 70 ? pick(r, Rarity.RARA, out) : pick(r, Rarity.INCOMUM, out));
        return out;
    }

    /** Sorteia uma obra da raridade pedida, nunca repetindo o que já está na mesa. */
    private static Entry pick(Random r, Rarity rarity, List<Entry> taken) {
        List<Entry> pool = new ArrayList<>();
        for (Entry p : ALL) {
            if (p.rarity() == rarity && !taken.contains(p)) {
                pool.add(p);
            }
        }
        if (pool.isEmpty()) {
            for (Entry p : ALL) {
                if (!taken.contains(p)) {
                    pool.add(p);
                }
            }
        }
        return pool.get(r.nextInt(pool.size()));
    }

    /**
     * Palavra sem sentido no alfabeto galáctico, como a mesa de encantamento mostra. Determinística pelo id,
     * para a mesma oferta mostrar sempre o mesmo rabisco.
     */
    public static String galactic(String id, int slot) {
        Random r = new Random(id.hashCode() * 31L + slot);
        String[] parts = {"ad", "ba", "co", "de", "en", "fa", "gi", "ho", "il", "ka", "lu", "me", "ni", "or",
                "pa", "qu", "ra", "si", "ta", "um", "ve", "xa", "yl", "zo"};
        StringBuilder sb = new StringBuilder();
        // duas palavras curtas: assim a escrita cabe na linha da mesa sem precisar ser cortada
        int words = 2;
        for (int w = 0; w < words; w++) {
            int n = 2 + r.nextInt(2);
            for (int i = 0; i < n; i++) {
                sb.append(parts[r.nextInt(parts.length)]);
            }
            if (w < words - 1) {
                sb.append(' ');
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }
}
