package dev.villageexpansion.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Configuração simples em config/villageexpansion.properties (criada com os valores padrão). */
public final class ModConfig {
    private ModConfig() {
    }

    public static final Logger LOG = LoggerFactory.getLogger("villageexpansion");

    /** Texto de diagnóstico acima da cabeça do construtor. */
    public static boolean debug = true;
    /** Logging detalhado (decisões, receitas, travamentos). */
    public static boolean verbose = false;
    public static int searchRadius = 40;
    public static int scanColumnsPerTick = 12;
    public static int recipeIndexBatch = 400;
    public static float mineReach = 4.5f;
    public static float buildReach = 6.5f;
    public static float mineSpeedMultiplier = 1.0f;
    public static int placeIntervalTicks = 4;
    public static int craftTicksPerRecipe = 10;
    public static int smeltTicksPerItem = 60;
    public static int stockCapacity = 2304;
    public static float walkSpeed = 0.6f;
    public static int navTimeoutTicks = 300;
    public static boolean allowElevatedTeleport = true;
    public static int maxVillageRadius = 80;

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("villageexpansion.properties");
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                p.load(r);
            } catch (IOException e) {
                LOG.warn("Não foi possível ler {}: {}", file, e.toString());
            }
        }
        debug = bool(p, "debug", debug);
        verbose = bool(p, "verbose", verbose);
        searchRadius = clamp(num(p, "searchRadius", searchRadius), 8, 64);
        scanColumnsPerTick = clamp(num(p, "scanColumnsPerTick", scanColumnsPerTick), 1, 128);
        recipeIndexBatch = clamp(num(p, "recipeIndexBatch", recipeIndexBatch), 10, 5000);
        mineReach = (float) clamp(num(p, "mineReach", mineReach), 2, 6);
        buildReach = (float) clamp(num(p, "buildReach", buildReach), 3, 9);
        mineSpeedMultiplier = (float) Math.max(0.1, Double.parseDouble(p.getProperty("mineSpeedMultiplier", String.valueOf(mineSpeedMultiplier))));
        placeIntervalTicks = clamp(num(p, "placeIntervalTicks", placeIntervalTicks), 1, 40);
        craftTicksPerRecipe = clamp(num(p, "craftTicksPerRecipe", craftTicksPerRecipe), 1, 200);
        smeltTicksPerItem = clamp(num(p, "smeltTicksPerItem", smeltTicksPerItem), 1, 400);
        stockCapacity = clamp(num(p, "stockCapacity", stockCapacity), 64, 100000);
        navTimeoutTicks = clamp(num(p, "navTimeoutTicks", navTimeoutTicks), 60, 2400);
        allowElevatedTeleport = bool(p, "allowElevatedTeleport", allowElevatedTeleport);
        maxVillageRadius = clamp(num(p, "maxVillageRadius", maxVillageRadius), 24, 160);
        save(file);
    }

    private static void save(Path file) {
        Properties p = new Properties();
        p.setProperty("debug", String.valueOf(debug));
        p.setProperty("verbose", String.valueOf(verbose));
        p.setProperty("searchRadius", String.valueOf(searchRadius));
        p.setProperty("scanColumnsPerTick", String.valueOf(scanColumnsPerTick));
        p.setProperty("recipeIndexBatch", String.valueOf(recipeIndexBatch));
        p.setProperty("mineReach", String.valueOf(mineReach));
        p.setProperty("buildReach", String.valueOf(buildReach));
        p.setProperty("mineSpeedMultiplier", String.valueOf(mineSpeedMultiplier));
        p.setProperty("placeIntervalTicks", String.valueOf(placeIntervalTicks));
        p.setProperty("craftTicksPerRecipe", String.valueOf(craftTicksPerRecipe));
        p.setProperty("smeltTicksPerItem", String.valueOf(smeltTicksPerItem));
        p.setProperty("stockCapacity", String.valueOf(stockCapacity));
        p.setProperty("navTimeoutTicks", String.valueOf(navTimeoutTicks));
        p.setProperty("allowElevatedTeleport", String.valueOf(allowElevatedTeleport));
        p.setProperty("maxVillageRadius", String.valueOf(maxVillageRadius));
        try (Writer w = Files.newBufferedWriter(file)) {
            p.store(w, "Village Expansion");
        } catch (IOException e) {
            LOG.warn("Não foi possível gravar {}: {}", file, e.toString());
        }
    }

    private static boolean bool(Properties p, String k, boolean d) {
        return Boolean.parseBoolean(p.getProperty(k, String.valueOf(d)));
    }

    private static int num(Properties p, String k, double d) {
        try {
            return (int) Math.round(Double.parseDouble(p.getProperty(k, String.valueOf(d))));
        } catch (NumberFormatException e) {
            return (int) Math.round(d);
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
