package dev.villageexpansion.ai;

import dev.villageexpansion.core.BiomePalette;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

/** Bioma do terreno definitivo -> paleta (madeira + estilo de vila). Biomas de mods usam tags como reserva. */
public final class BiomeResolver {
    private BiomeResolver() {
    }

    public static String biomeId(ServerWorld w, BlockPos pos) {
        RegistryEntry<Biome> e = w.getBiome(pos);
        return e.getKey().map(k -> k.getValue().toString()).orElse("minecraft:plains");
    }

    public static BiomePalette.Entry palette(ServerWorld w, BlockPos pos) {
        RegistryEntry<Biome> e = w.getBiome(pos);
        String id = e.getKey().map(k -> k.getValue().toString()).orElse(null);
        BiomePalette.Entry known = id == null ? null : lookup(id);
        if (known != null) {
            return known;
        }
        if (e.isIn(BiomeTags.IS_TAIGA)) {
            return new BiomePalette.Entry("spruce", "taiga");
        }
        if (e.isIn(BiomeTags.IS_JUNGLE)) {
            return new BiomePalette.Entry("jungle", "plains");
        }
        if (e.isIn(BiomeTags.IS_SAVANNA)) {
            return new BiomePalette.Entry("acacia", "savanna");
        }
        if (e.isIn(BiomeTags.IS_BADLANDS)) {
            return new BiomePalette.Entry(null, "desert");
        }
        return BiomePalette.DEFAULT;
    }

    private static BiomePalette.Entry lookup(String id) {
        BiomePalette.Entry e = BiomePalette.forBiome(id);
        // forBiome devolve DEFAULT para desconhecidos; só é "conhecido" se não for o padrão ou for plains explícito
        if (e == BiomePalette.DEFAULT && !id.equals("minecraft:plains")) {
            return null;
        }
        return e;
    }
}
