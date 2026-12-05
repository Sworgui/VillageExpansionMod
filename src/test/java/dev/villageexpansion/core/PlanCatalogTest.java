package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.villageexpansion.core.PlanCatalog.Entry;
import dev.villageexpansion.core.PlanCatalog.Rarity;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Catálogo de plantas da Mesa de Planejamento (lógica pura, sem Minecraft). */
class PlanCatalogTest {

    @Test
    void toda_entrada_tem_id_nome_dica_e_template() {
        Set<String> ids = new HashSet<>();
        for (Entry p : PlanCatalog.all()) {
            assertTrue(ids.add(p.id()), "id repetido: " + p.id());
            assertFalse(p.suffix().isBlank(), p.id() + " sem template");
            assertTrue(p.nameKey().startsWith("plan.villageexpansion."), p.id() + " sem nome");
            assertTrue(p.hintKey().startsWith("hint.villageexpansion."), p.id() + " sem dica");
            assertEquals(p, PlanCatalog.byId(p.id()));
        }
        assertNull(PlanCatalog.byId("nao_existe"));
    }

    @Test
    void obra_mais_rara_custa_mais_redstone() {
        int maxComum = 0;
        int minIncomum = Integer.MAX_VALUE;
        int maxIncomum = 0;
        int minRara = Integer.MAX_VALUE;
        for (Entry p : PlanCatalog.all()) {
            assertTrue(p.redstone() > 0, p.id() + " de graça");
            switch (p.rarity()) {
                case COMUM -> maxComum = Math.max(maxComum, p.redstone());
                case INCOMUM -> {
                    minIncomum = Math.min(minIncomum, p.redstone());
                    maxIncomum = Math.max(maxIncomum, p.redstone());
                }
                case RARA -> minRara = Math.min(minRara, p.redstone());
                default -> throw new IllegalStateException();
            }
        }
        assertTrue(maxComum < minIncomum, "comum " + maxComum + " >= incomum " + minIncomum);
        assertTrue(maxIncomum < minRara, "incomum " + maxIncomum + " >= rara " + minRara);
    }

    @Test
    void predio_de_profissao_nunca_e_comum() {
        for (Entry p : PlanCatalog.all()) {
            if (p.job()) {
                assertTrue(p.rarity() != Rarity.COMUM, p.id() + " é profissão e comum");
            }
        }
    }

    @Test
    void mesa_oferece_tres_obras_distintas_em_ordem_de_preco() {
        for (long seed = 0; seed < 500; seed++) {
            List<Entry> offers = PlanCatalog.offers(seed);
            assertEquals(3, offers.size());
            assertEquals(3, new HashSet<>(offers).size(), "oferta repetida na semente " + seed);
            assertEquals(Rarity.COMUM, offers.get(0).rarity());
            assertTrue(offers.get(1).redstone() > offers.get(0).redstone(),
                    "segunda não é mais cara na semente " + seed);
            assertTrue(offers.get(2).redstone() > offers.get(0).redstone(),
                    "terceira não é mais cara na semente " + seed);
        }
    }

    @Test
    void mesma_semente_da_sempre_a_mesma_mesa() {
        assertEquals(PlanCatalog.offers(1234L), PlanCatalog.offers(1234L));
        boolean mudou = false;
        for (long seed = 0; seed < 50 && !mudou; seed++) {
            mudou = !PlanCatalog.offers(seed).equals(PlanCatalog.offers(seed + 1));
        }
        assertTrue(mudou, "a mesa nunca muda de semente para semente");
    }

    @Test
    void rabisco_galactico_e_estavel_e_diferente_por_slot() {
        for (Entry p : PlanCatalog.all()) {
            String a = PlanCatalog.galactic(p.id(), 0);
            assertEquals(a, PlanCatalog.galactic(p.id(), 0), "rabisco mudou entre chamadas");
            assertNotNull(a);
            assertFalse(a.isBlank());
            assertTrue(a.matches("[a-z ]+"), "rabisco com caractere estranho: " + a);
            assertFalse(a.contains(p.id()), "o rabisco entrega a obra");
        }
        assertFalse(PlanCatalog.galactic("small_house", 0).equals(PlanCatalog.galactic("small_house", 1)));
    }

    @Test
    void papel_gasto_por_planta() {
        assertEquals(1, PlanCatalog.paperCost());
    }
}
