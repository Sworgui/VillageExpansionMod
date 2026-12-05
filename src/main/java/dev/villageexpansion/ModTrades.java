package dev.villageexpansion;

import dev.villageexpansion.ai.BuilderManager;
import dev.villageexpansion.ai.BuilderController;
import java.util.Optional;
import net.fabricmc.fabric.api.object.builder.v1.trade.TradeOfferHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.random.Random;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOffers;
import net.minecraft.village.TradedItem;

/**
 * Trocas do Construtor. A ideia é simples: nos primeiros níveis ele <b>compra</b> material (você abastece a
 * obra e ganha esmeralda), depois passa a <b>vender</b> o que a vila produz, e no fim vende Plantas de Obra.
 *
 * <p>Vender material para ele não é só dinheiro: se for justo o que ele está procurando, o estoque dele enche
 * e a obra anda na hora (ver {@link #advance}).
 */
public final class ModTrades {
    private ModTrades() {
    }

    /** Uma oferta simples: o villager compra {@code count} de {@code buy} por {@code emeralds} esmeraldas. */
    private static TradeOffers.Factory buy(Item item, int count, int emeralds, int maxUses, int xp) {
        return (entity, random) -> offer(new TradedItem(item, count),
                new ItemStack(Items.EMERALD, emeralds), maxUses, xp);
    }

    /** O villager vende {@code stack} por {@code emeralds} esmeraldas. */
    private static TradeOffers.Factory sell(ItemStack stack, int emeralds, int maxUses, int xp) {
        return (entity, random) -> offer(new TradedItem(Items.EMERALD, emeralds), stack.copy(), maxUses, xp);
    }

    /**
     * Único ponto que fala com a API de trocas do jogo: se a assinatura mudar de versão, é só aqui que mexe.
     */
    private static TradeOffer offer(TradedItem buy, ItemStack sell, int maxUses, int xp) {
        return new TradeOffer(buy, sell, maxUses, xp, 0.05f);
    }

    public static void register() {
        if (ModContent.BUILDER == null) {
            return;
        }
        // Novato: material bruto por esmeralda — é o jogador abastecendo a vila
        TradeOfferHelper.registerVillagerOffers(ModContent.BUILDER, 1, f -> {
            f.add(buy(Items.OAK_LOG, 32, 1, 16, 2));
            f.add(buy(Items.COBBLESTONE, 64, 1, 16, 2));
        });
        // Aprendiz: quantidades maiores e mais variedade
        TradeOfferHelper.registerVillagerOffers(ModContent.BUILDER, 2, f -> {
            f.add(buy(Items.COBBLED_DEEPSLATE, 64, 1, 12, 5));
            f.add(buy(Items.SAND, 64, 1, 12, 5));
            f.add(buy(Items.COAL, 24, 1, 12, 5));
            f.add(buy(Items.IRON_INGOT, 8, 1, 12, 5));
        });
        // Oficial: ferramentas e tochas prontas
        TradeOfferHelper.registerVillagerOffers(ModContent.BUILDER, 3, f -> {
            f.add(sell(new ItemStack(Items.TORCH, 16), 1, 16, 10));
            f.add(sell(new ItemStack(Items.STONE_PICKAXE), 2, 8, 10));
            f.add(sell(new ItemStack(Items.SCAFFOLDING, 8), 1, 12, 10));
        });
        // Perito: a Mesa do Construtor e coisas fabricadas pela vila
        TradeOfferHelper.registerVillagerOffers(ModContent.BUILDER, 4, f -> {
            f.add(sell(new ItemStack(ModContent.BUILDERS_TABLE_ITEM), 5, 4, 15));
            f.add(sell(new ItemStack(Items.CHEST, 4), 2, 8, 15));
            f.add(sell(new ItemStack(Items.LADDER, 16), 2, 8, 15));
            f.add(sell(new ItemStack(Items.REDSTONE_TORCH, 8), 2, 8, 15));
            f.add(sell(new ItemStack(Items.REPEATER, 2), 3, 6, 15));
        });
        // Mestre: a Mesa de Planejamento e papel em branco para as plantas
        TradeOfferHelper.registerVillagerOffers(ModContent.BUILDER, 5, f -> {
            f.add(sell(new ItemStack(ModContent.PLANNING_TABLE_ITEM), 12, 3, 30));
            f.add(sell(new ItemStack(Items.PAPER, 8), 1, 8, 30));
            f.add(sell(new ItemStack(Items.REDSTONE, 16), 3, 6, 30));
        });
    }

    /**
     * Vendeu ao construtor justo o que ele estava catando? Então a obra anda: o material entra no estoque dele.
     * Chamado quando uma troca é concluída.
     */
    public static void advance(VillagerEntity villager, ItemStack sold) {
        BuilderController c = BuilderManager.controllerOf(villager.getUuid());
        if (c == null || sold.isEmpty()) {
            return;
        }
        c.donate(sold);
    }

    /** Tarefa atual do construtor, para mostrar embaixo da tela de troca. */
    public static Optional<String> taskOf(Entity entity) {
        if (!(entity instanceof VillagerEntity v)) {
            return Optional.empty();
        }
        BuilderController c = BuilderManager.controllerOf(v.getUuid());
        return c == null ? Optional.empty() : Optional.of(c.taskLine());
    }

    /** Evita aviso de parâmetro não usado em lambdas de fábrica. */
    @SuppressWarnings("unused")
    private static void unused(Entity e, Random r) {
    }
}
