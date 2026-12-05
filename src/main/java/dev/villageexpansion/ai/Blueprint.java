package dev.villageexpansion.ai;

import dev.villageexpansion.core.BiomePalette;
import dev.villageexpansion.world.Project;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.RegistryEntryLookup;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Lista ordenada (y, x, z) de blocos a colocar, lida de um template de estrutura (vanilla ou de mod).
 * A ordem não depende da paleta, então a migração de madeira preserva o progresso por índice.
 */
public final class Blueprint {
    public record Entry(BlockPos rel, BlockState state, String item) {
    }

    private static final Map<String, Blueprint> CACHE = new ConcurrentHashMap<>();
    /** Blocos de estação de trabalho: marcam um prédio de profissão (ferreiro, biblioteca, açougue...). */
    static final java.util.Set<Block> WORKSTATIONS = java.util.Set.of(Blocks.COMPOSTER, Blocks.SMOKER,
            Blocks.BARREL, Blocks.BLAST_FURNACE, Blocks.SMITHING_TABLE, Blocks.GRINDSTONE, Blocks.FLETCHING_TABLE,
            Blocks.CARTOGRAPHY_TABLE, Blocks.BREWING_STAND, Blocks.CAULDRON, Blocks.LECTERN, Blocks.LOOM,
            Blocks.STONECUTTER);
    private static final List<String> COLORS = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime",
            "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    public final String templateId;
    public final List<Entry> entries;
    public final int sizeX;
    public final int sizeY;
    public final int sizeZ;
    public final int beds;
    /** Índice onde começa o acabamento (tochas, camas, portas, mobília): antes disso é estrutura. */
    public final int trimStart;
    /** O template tem estação de trabalho (casa de profissão) e não só camas. */
    public final boolean jobSite;
    /** Posição relativa da metade de baixo da porta mais baixa (para ligar o caminho), ou null. */
    public final BlockPos doorRel;
    private final int[] parent;
    private final int[] dependent;

    private Blueprint(String templateId, List<Entry> entries, int sx, int sy, int sz) {
        this.templateId = templateId;
        this.entries = entries;
        this.sizeX = sx;
        this.sizeY = sy;
        this.sizeZ = sz;
        int b = 0;
        for (Entry e : entries) {
            if (e.state().contains(Properties.BED_PART) && e.state().get(Properties.BED_PART) == BedPart.FOOT) {
                b++;
            }
        }
        this.beds = b;
        boolean job = false;
        BlockPos door = null;
        for (Entry e : entries) {
            if (WORKSTATIONS.contains(e.state().getBlock())) {
                job = true;
            }
            boolean lowerDoor = e.state().getBlock() instanceof net.minecraft.block.DoorBlock
                    && e.state().contains(Properties.DOUBLE_BLOCK_HALF)
                    && e.state().get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
            if (lowerDoor && (door == null || e.rel().getY() < door.getY())) {
                door = e.rel();
            }
        }
        this.jobSite = job;
        this.doorRel = door;
        int ts = entries.size();
        for (int i = 0; i < entries.size(); i++) {
            if (isTrim(entries.get(i).state())) {
                ts = i;
                break;
            }
        }
        this.trimStart = ts;
        int n = entries.size();
        this.parent = new int[n];
        this.dependent = new int[n];
        java.util.Arrays.fill(parent, -1);
        java.util.Arrays.fill(dependent, -1);
        Map<Long, Integer> byPos = new HashMap<>();
        for (int i = 0; i < n; i++) {
            byPos.put(entries.get(i).rel().asLong(), i);
        }
        for (int i = 0; i < n; i++) {
            BlockState st = entries.get(i).state();
            BlockPos rel = entries.get(i).rel();
            if (st.contains(Properties.DOUBLE_BLOCK_HALF) && st.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
                Integer lo = byPos.get(rel.down().asLong());
                if (lo != null && entries.get(lo).state().contains(Properties.DOUBLE_BLOCK_HALF)
                        && entries.get(lo).state().get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) {
                    parent[i] = lo;
                    dependent[lo] = i;
                }
            } else if (st.contains(Properties.BED_PART) && st.get(Properties.BED_PART) == BedPart.HEAD
                    && st.contains(Properties.HORIZONTAL_FACING)) {
                Direction f = st.get(Properties.HORIZONTAL_FACING);
                Integer foot = byPos.get(rel.offset(f.getOpposite()).asLong());
                if (foot != null) {
                    parent[i] = foot;
                    dependent[foot] = i;
                }
            }
        }
    }

    /** Índice do bloco "principal" (metade de baixo da porta, pé da cama) ou -1. */
    public int parentOf(int i) {
        return parent[i];
    }

    /** Índice da metade dependente (metade de cima da porta, cabeceira) ou -1. */
    public int dependentOf(int i) {
        return dependent[i];
    }

    public int size() {
        return entries.size();
    }

    public static void clearCache() {
        CACHE.clear();
    }

    public static Blueprint forProject(ServerWorld world, Project p) {
        if (p.kind == Project.Kind.BELL) {
            return bell();
        }
        return load(world, p.templateId, p.rotation, p.wood);
    }

    /** Quantos itens `item` ainda faltam colocar neste projeto. */
    public int remainingNeed(Project p, String item) {
        int n = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (!p.done.get(i) && !p.skipped.get(i) && item.equals(entries.get(i).item())) {
                n++;
            }
        }
        return n;
    }

    public static Blueprint bell() {
        return CACHE.computeIfAbsent("bell", k -> {
            List<Entry> l = new ArrayList<>();
            BlockState base = Blocks.COBBLESTONE.getDefaultState();
            BlockState bell = Blocks.BELL.getDefaultState();
            l.add(new Entry(new BlockPos(0, 0, 0), base, itemId(base)));
            l.add(new Entry(new BlockPos(0, 1, 0), bell, itemId(bell)));
            return new Blueprint("villageexpansion:bell", l, 1, 2, 1);
        });
    }

    /** Retorna null se o template não existir ou não puder ser lido. */
    public static Blueprint load(ServerWorld world, String templateId, int rotation, String wood) {
        String key = templateId + "|" + (rotation & 3) + "|" + wood;
        Blueprint cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Identifier id = Identifier.tryParse(templateId);
        if (id == null) {
            return null;
        }
        Optional<StructureTemplate> tpl = world.getStructureTemplateManager().getTemplate(id);
        if (tpl.isEmpty()) {
            return null;
        }
        try {
            Blueprint bp = parse(templateId, tpl.get(), rotation, wood);
            if (bp != null) {
                CACHE.put(key, bp);
            }
            return bp;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Blueprint parse(String templateId, StructureTemplate tpl, int rotation, String wood) {
        NbtCompound nbt = tpl.writeNbt(new NbtCompound());
        NbtList paletteNbt;
        if (nbt.contains("palette")) {
            paletteNbt = nbt.getList("palette", NbtElement.COMPOUND_TYPE);
        } else {
            paletteNbt = nbt.getList("palettes", NbtElement.LIST_TYPE).getList(0);
        }
        RegistryEntryLookup<Block> lookup = Registries.BLOCK.getReadOnlyWrapper();
        List<BlockState> palette = new ArrayList<>();
        for (int i = 0; i < paletteNbt.size(); i++) {
            palette.add(NbtHelper.toBlockState(lookup, paletteNbt.getCompound(i)));
        }
        BlockRotation rot = BlockRotation.values()[rotation & 3];
        NbtList blocks = nbt.getList("blocks", NbtElement.COMPOUND_TYPE);
        List<BlockPos> poss = new ArrayList<>();
        List<BlockState> states = new ArrayList<>();
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        for (int i = 0; i < blocks.size(); i++) {
            NbtCompound b = blocks.getCompound(i);
            BlockState st = palette.get(b.getInt("state"));
            if (st.isOf(Blocks.JIGSAW) || st.isOf(Blocks.STRUCTURE_VOID) || st.isOf(Blocks.STRUCTURE_BLOCK)) {
                continue;
            }
            NbtList pos = b.getList("pos", NbtElement.INT_TYPE);
            BlockPos r = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2)).rotate(rot);
            poss.add(r);
            states.add(adapt(st.rotate(rot), wood));
            minX = Math.min(minX, r.getX());
            minY = Math.min(minY, r.getY());
            minZ = Math.min(minZ, r.getZ());
        }
        if (poss.isEmpty()) {
            return null;
        }
        List<Entry> list = new ArrayList<>();
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        for (int i = 0; i < poss.size(); i++) {
            BlockPos r = new BlockPos(poss.get(i).getX() - minX, poss.get(i).getY() - minY, poss.get(i).getZ() - minZ);
            maxX = Math.max(maxX, r.getX());
            maxY = Math.max(maxY, r.getY());
            maxZ = Math.max(maxZ, r.getZ());
            list.add(new Entry(r, states.get(i), itemId(states.get(i))));
        }
        // Primeiro a estrutura inteira (de baixo para cima), só depois o acabamento: tocha, cama, porta e
        // mobília. Assim uma obra que pare por falta de material fica com as paredes de pé, e não com tochas
        // e móveis soltos no ar.
        Comparator<Entry> byLayer = Comparator.<Entry>comparingInt(e -> e.rel().getY())
                .thenComparingInt(e -> e.rel().getX()).thenComparingInt(e -> e.rel().getZ());
        List<Entry> structure = new ArrayList<>();
        List<Entry> trim = new ArrayList<>();
        for (Entry e : list) {
            (isTrim(e.state()) ? trim : structure).add(e);
        }
        structure.sort(byLayer);
        trim.sort(byLayer);
        list.clear();
        list.addAll(structure);
        list.addAll(trim);
        return new Blueprint(templateId, List.copyOf(list), maxX + 1, maxY + 1, maxZ + 1);
    }

    /**
     * Acabamento: o que vai por último, depois de a casa estar de pé. São as peças que dependem de uma parede,
     * de um piso ou do interior pronto — tochas, placas, camas, portas, alçapões, tapetes, vasos, trilhos,
     * mobília e estações de trabalho.
     */
    static boolean isTrim(BlockState s) {
        Block b = s.getBlock();
        if (WORKSTATIONS.contains(b) || b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST
                || b == Blocks.CRAFTING_TABLE || b == Blocks.FURNACE || b == Blocks.BELL
                || b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.SOUL_TORCH
                || b == Blocks.SOUL_WALL_TORCH || b == Blocks.LANTERN || b == Blocks.SOUL_LANTERN
                || b == Blocks.LADDER || b == Blocks.VINE || b == Blocks.CAMPFIRE || b == Blocks.FLOWER_POT) {
            return true;
        }
        return s.isIn(BlockTags.BEDS) || s.isIn(BlockTags.DOORS) || s.isIn(BlockTags.TRAPDOORS)
                || s.isIn(BlockTags.SIGNS) || s.isIn(BlockTags.WALL_SIGNS) || s.isIn(BlockTags.BUTTONS)
                || s.isIn(BlockTags.PRESSURE_PLATES) || s.isIn(BlockTags.WOOL_CARPETS)
                || s.isIn(BlockTags.FLOWER_POTS) || s.isIn(BlockTags.RAILS) || s.isIn(BlockTags.SAPLINGS)
                || s.isIn(BlockTags.SMALL_FLOWERS) || s.isIn(BlockTags.CANDLES);
    }

    /**
     * Versão da ordem de construção. Mudou a ordem? Obras em andamento recalculam o que já está pronto
     * olhando o mundo, em vez de embaralhar o progresso salvo.
     */
    public static final int ORDER_VERSION = 2;

    /** Troca madeira pelo bioma e simplifica cores (cama/tapete/lã -> branco, que um pastor/ovelha fornece). */
    static BlockState adapt(BlockState st, String wood) {
        Identifier id = Registries.BLOCK.getId(st.getBlock());
        String path = id.getPath();
        String target = null;
        for (String color : COLORS) {
            if (path.startsWith(color + "_")) {
                String rest = path.substring(color.length() + 1);
                if (rest.equals("bed") || rest.equals("carpet") || rest.equals("wool")) {
                    target = "minecraft:white_" + rest;
                }
                break;
            }
        }
        String migrated = BiomePalette.migrate(id.toString(), wood);
        if (!migrated.equals(id.toString())) {
            target = migrated;
        }
        if (target != null && !target.equals(id.toString())) {
            Identifier tid = Identifier.tryParse(target);
            if (tid != null && Registries.BLOCK.containsId(tid)) {
                return copyProps(st, Registries.BLOCK.get(tid));
            }
        }
        return st;
    }

    /** O mesmo bloco com outro material (red_sandstone_stairs -> sandstone_stairs), mantendo as propriedades. */
    public static BlockState swap(BlockState st, String itemId) {
        Identifier id = Identifier.tryParse(itemId);
        if (id == null || !Registries.BLOCK.containsId(id)) {
            return st;
        }
        Block b = Registries.BLOCK.get(id);
        return b == st.getBlock() ? st : copyProps(st, b);
    }

    private static BlockState copyProps(BlockState from, Block to) {
        BlockState s = to.getDefaultState();
        for (Property<?> p : from.getProperties()) {
            s = copyOne(from, s, p);
        }
        return s;
    }

    private static <T extends Comparable<T>> BlockState copyOne(BlockState from, BlockState to, Property<T> p) {
        return to.contains(p) ? to.with(p, from.get(p)) : to;
    }

    /** Item consumido ao colocar o bloco; null = custo zero (ar, metade superior, cabeceira, fluidos). */
    static String itemId(BlockState st) {
        if (st.isAir()) {
            return null;
        }
        if (st.contains(Properties.DOUBLE_BLOCK_HALF) && st.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return null;
        }
        if (st.contains(Properties.BED_PART) && st.get(Properties.BED_PART) == BedPart.HEAD) {
            return null;
        }
        if (st.getBlock() instanceof FluidBlock) {
            return null;
        }
        Item it = st.getBlock().asItem();
        if (it == Items.AIR) {
            return null;
        }
        return Registries.ITEM.getId(it).toString();
    }
}
