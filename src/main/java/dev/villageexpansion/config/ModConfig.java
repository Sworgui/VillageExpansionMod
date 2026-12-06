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
    /** Raio (em blocos) ao redor do centro da vila: árvores e minérios aqui dentro NÃO são colhidos; casas ficam aqui. */
    public static int villageRadius = 48;
    /** Raio de busca na superfície a partir de onde o construtor está. */
    public static int surfaceSearchRadius = 30;
    /** Raio máximo da varredura de superfície (madeira, areia, lã); só examina chunks carregados. */
    public static int surfaceMaxRadius = 96;
    /** Distância máxima do centro da vila que a busca na superfície pode alcançar. */
    public static int surfaceMaxDistance = 300;
    public static boolean mineEnabled = true;
    /** Distância do centro da vila até a entrada da mina. */
    public static int mineMinDistance = 60;
    public static int mineMaxDistance = 110;
    public static int mineRampRun = 24;
    public static int mineMaxCorridors = 56;
    /** Quantos corredores novos uma única ida à mina pode abrir (a casa vem antes de continuar a mina). */
    public static int mineCorridorsPerTrip = 2;
    /** Subir as ferramentas para ferro quando houver ferro de sobra (picareta, pá e machado). */
    public static boolean ironTools = true;
    /** Nunca coletar blocos de construções de jogador (registro + vizinhança fabricada). */
    public static boolean protectPlayerBuilds = true;
    /** Raio em volta do bloco onde a presença de algo fabricado já indica construção. */
    public static int builtScanRadius = 3;
    /** Reparar obras concluídas que perderam blocos (creeper, raide, o próprio jogador). */
    public static boolean repairBuildings = true;
    /** Construtores por Mesa do Construtor. */
    public static int buildersPerTable = 3;
    /** Parar obra ao ar livre à noite e na chuva forte. */
    public static boolean workHours = true;
    /** Tocar o sino quando uma casa fica pronta. */
    public static boolean ringBellOnFinish = true;
    /** Se o caminho dentro da mina travar, teletransporta o construtor até o próximo ponto da rota. */
    public static boolean mineTeleportFallback = true;
    /** Caminhos (dirt path / smooth sandstone) ligando as obras ao sino. */
    public static boolean pathsEnabled = true;
    /** Construir também prédios de profissão (açougue, biblioteca, ferreiro...). */
    public static boolean jobHouses = true;
    /** Distância mínima entre uma obra nova e qualquer construção da vila (casas, sino, mina, cascalheira). */
    public static int minBuildingGap = 10;
    /** Desnível máximo do terreno (em blocos) que uma obra encomendada aceita antes de recusar o lugar. */
    public static int maxLevelDiff = 3;
    /** Usar pilar de terra para subir e descer (em vez de teletransporte) ao alcançar alto. */
    public static boolean pillarEnabled = true;
    /** Quebrar blocos naturais que atrapalham o caminho quando ele não consegue passar. */
    public static boolean pathDigging = true;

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
        villageRadius = clamp(num(p, "villageRadius", villageRadius), 24, 128);
        surfaceSearchRadius = clamp(num(p, "surfaceSearchRadius", surfaceSearchRadius), 12, 48);
        surfaceMaxRadius = clamp(num(p, "surfaceMaxRadius", surfaceMaxRadius), 32, 192);
        surfaceMaxDistance = clamp(num(p, "surfaceMaxDistance", surfaceMaxDistance), 60, 1000);
        mineEnabled = bool(p, "mineEnabled", mineEnabled);
        mineMinDistance = clamp(num(p, "mineMinDistance", mineMinDistance), 32, 200);
        mineMaxDistance = clamp(num(p, "mineMaxDistance", mineMaxDistance), mineMinDistance + 10, 300);
        mineRampRun = clamp(num(p, "mineRampRun", mineRampRun), 8, 48);
        mineMaxCorridors = clamp(num(p, "mineMaxCorridors", mineMaxCorridors), 2, 400);
        mineCorridorsPerTrip = clamp(num(p, "mineCorridorsPerTrip", mineCorridorsPerTrip), 1, 20);
        ironTools = bool(p, "ironTools", ironTools);
        protectPlayerBuilds = bool(p, "protectPlayerBuilds", protectPlayerBuilds);
        builtScanRadius = clamp(num(p, "builtScanRadius", builtScanRadius), 0, 8);
        repairBuildings = bool(p, "repairBuildings", repairBuildings);
        buildersPerTable = clamp(num(p, "buildersPerTable", buildersPerTable), 1, 8);
        workHours = bool(p, "workHours", workHours);
        ringBellOnFinish = bool(p, "ringBellOnFinish", ringBellOnFinish);
        mineTeleportFallback = bool(p, "mineTeleportFallback", mineTeleportFallback);
        pathsEnabled = bool(p, "pathsEnabled", pathsEnabled);
        jobHouses = bool(p, "jobHouses", jobHouses);
        minBuildingGap = clamp(num(p, "minBuildingGap", minBuildingGap), 2, 48);
        maxLevelDiff = clamp(num(p, "maxLevelDiff", maxLevelDiff), 0, 10);
        pillarEnabled = bool(p, "pillarEnabled", pillarEnabled);
        pathDigging = bool(p, "pathDigging", pathDigging);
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
        p.setProperty("villageRadius", String.valueOf(villageRadius));
        p.setProperty("surfaceSearchRadius", String.valueOf(surfaceSearchRadius));
        p.setProperty("surfaceMaxRadius", String.valueOf(surfaceMaxRadius));
        p.setProperty("surfaceMaxDistance", String.valueOf(surfaceMaxDistance));
        p.setProperty("mineEnabled", String.valueOf(mineEnabled));
        p.setProperty("mineMinDistance", String.valueOf(mineMinDistance));
        p.setProperty("mineMaxDistance", String.valueOf(mineMaxDistance));
        p.setProperty("mineRampRun", String.valueOf(mineRampRun));
        p.setProperty("mineMaxCorridors", String.valueOf(mineMaxCorridors));
        p.setProperty("mineCorridorsPerTrip", String.valueOf(mineCorridorsPerTrip));
        p.setProperty("ironTools", String.valueOf(ironTools));
        p.setProperty("protectPlayerBuilds", String.valueOf(protectPlayerBuilds));
        p.setProperty("builtScanRadius", String.valueOf(builtScanRadius));
        p.setProperty("repairBuildings", String.valueOf(repairBuildings));
        p.setProperty("buildersPerTable", String.valueOf(buildersPerTable));
        p.setProperty("workHours", String.valueOf(workHours));
        p.setProperty("ringBellOnFinish", String.valueOf(ringBellOnFinish));
        p.setProperty("mineTeleportFallback", String.valueOf(mineTeleportFallback));
        p.setProperty("pathsEnabled", String.valueOf(pathsEnabled));
        p.setProperty("jobHouses", String.valueOf(jobHouses));
        p.setProperty("minBuildingGap", String.valueOf(minBuildingGap));
        p.setProperty("maxLevelDiff", String.valueOf(maxLevelDiff));
        p.setProperty("pillarEnabled", String.valueOf(pillarEnabled));
        p.setProperty("pathDigging", String.valueOf(pathDigging));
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
