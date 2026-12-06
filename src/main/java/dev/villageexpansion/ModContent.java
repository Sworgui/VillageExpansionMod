package dev.villageexpansion;

import com.google.common.collect.ImmutableSet;
import dev.villageexpansion.config.ModConfig;
import java.lang.reflect.Constructor;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.world.poi.PointOfInterestHelper;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.village.VillagerProfession;
import net.minecraft.world.poi.PointOfInterestType;

/** Bloco/item da Mesa do Construtor, POI e a profissão visual "Construtor". */
public final class ModContent {
    private ModContent() {
    }

    public static final String MOD_ID = "villageexpansion";

    public static Block BUILDERS_TABLE;
    public static Item BUILDERS_TABLE_ITEM;
    public static Block PLANNING_TABLE;
    public static Item PLANNING_TABLE_ITEM;
    public static Item BLUEPRINT;
    public static Block BLUEPRINT_PLAN;
    public static net.minecraft.screen.ScreenHandlerType<dev.villageexpansion.screen.PlanningScreenHandler>
            PLANNING_SCREEN;
    public static RegistryKey<PointOfInterestType> BUILDER_POI;
    /** Pode ser null se a criação da profissão falhar (o mod então apenas não registra o construtor). */
    public static VillagerProfession BUILDER;

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    public static void register() {
        Identifier tableId = id("builders_table");
        BUILDERS_TABLE = Registry.register(Registries.BLOCK, tableId,
                new dev.villageexpansion.block.BuildersTable(AbstractBlock.Settings.copy(Blocks.CRAFTING_TABLE)));
        BUILDERS_TABLE_ITEM = Registry.register(Registries.ITEM, tableId,
                new BlockItem(BUILDERS_TABLE, new Item.Settings()));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL)
                .register(entries -> entries.add(BUILDERS_TABLE_ITEM));

        Identifier planId = id("planning_table");
        PLANNING_TABLE = Registry.register(Registries.BLOCK, planId,
                new dev.villageexpansion.block.PlanningTable(
                        AbstractBlock.Settings.copy(Blocks.CARTOGRAPHY_TABLE)));
        PLANNING_TABLE_ITEM = Registry.register(Registries.ITEM, planId,
                new BlockItem(PLANNING_TABLE, new Item.Settings()));
        Identifier planBlockId = id("blueprint_plan");
        BLUEPRINT_PLAN = Registry.register(Registries.BLOCK, planBlockId,
                new dev.villageexpansion.block.BlueprintPlanBlock(AbstractBlock.Settings.create()
                        .strength(0.1f)
                        .sounds(net.minecraft.sound.BlockSoundGroup.WOOL)
                        .nonOpaque()
                        .pistonBehavior(net.minecraft.block.piston.PistonBehavior.DESTROY)));

        Identifier blueprintId = id("blueprint");
        BLUEPRINT = Registry.register(Registries.ITEM, blueprintId,
                new dev.villageexpansion.item.BlueprintItem(new Item.Settings().maxCount(16)));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL)
                .register(entries -> entries.add(PLANNING_TABLE_ITEM));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS)
                .register(entries -> entries.add(BLUEPRINT));

        PLANNING_SCREEN = Registry.register(Registries.SCREEN_HANDLER, id("planning"),
                new net.minecraft.screen.ScreenHandlerType<>(
                        dev.villageexpansion.screen.PlanningScreenHandler::new,
                        net.minecraft.resource.featuretoggle.FeatureSet.empty()));

        Identifier builderId = id("builder");
        BUILDER_POI = RegistryKey.of(RegistryKeys.POINT_OF_INTEREST_TYPE, builderId);
        PointOfInterestHelper.register(builderId, ModConfig.buildersPerTable, 1, BUILDERS_TABLE);

        BUILDER = createProfession(builderId);
        if (BUILDER != null) {
            Registry.register(Registries.VILLAGER_PROFESSION, builderId, BUILDER);
            ModTrades.register();
        }
    }

    /**
     * O construtor de VillagerProfession é privado em algumas versões do Yarn; usamos reflexão
     * (procura o construtor de 6 parâmetros que começa por String) para independer de nomes mapeados.
     */
    private static VillagerProfession createProfession(Identifier id) {
        try {
            Predicate<RegistryEntry<PointOfInterestType>> poi = entry -> entry.matchesKey(BUILDER_POI);
            Constructor<?> ctor = null;
            for (Constructor<?> c : VillagerProfession.class.getDeclaredConstructors()) {
                if (c.getParameterCount() == 6 && c.getParameterTypes()[0] == String.class) {
                    ctor = c;
                    break;
                }
            }
            if (ctor == null) {
                throw new IllegalStateException("construtor de VillagerProfession não encontrado");
            }
            ctor.setAccessible(true);
            return (VillagerProfession) ctor.newInstance(id.getPath(), poi, poi,
                    ImmutableSet.<Item>of(), ImmutableSet.<Block>of(), SoundEvents.ENTITY_VILLAGER_WORK_MASON);
        } catch (Throwable t) {
            ModConfig.LOG.error("Não foi possível registrar a profissão Construtor", t);
            return null;
        }
    }
}
