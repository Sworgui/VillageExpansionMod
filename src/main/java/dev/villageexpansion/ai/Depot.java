package dev.villageexpansion.ai;

import dev.villageexpansion.ModContent;
import dev.villageexpansion.config.ModConfig;
import dev.villageexpansion.world.BuilderSavedData;
import dev.villageexpansion.world.Project;
import dev.villageexpansion.world.VillageRecord;
import java.util.Map;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Depósito da vila: um baú encostado numa Mesa do Construtor. É por ele que o jogador participa — o que você
 * deixa ali o construtor usa na obra; o que sobra das obras ele guarda ali.
 *
 * <p>Regra importante: o excedente só é guardado quando <b>não há obra pendente</b>. Sem isso, o baú viraria
 * uma loja: comprar material do construtor e tirar de volta pelo baú.
 */
final class Depot {
    private Depot() {
    }

    /** Baú até 6 blocos de uma Mesa do Construtor da vila, ou null. */
    static BlockPos find(ServerWorld w, VillageRecord vil) {
        BlockPos cached = vil.depot;
        if (cached != null && w.getChunkManager().isChunkLoaded(cached.getX() >> 4, cached.getZ() >> 4)
                && w.getBlockEntity(cached) instanceof Inventory) {
            return cached;
        }
        int r = ModConfig.maxVillageRadius;
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos table : tables(w, vil, r)) {
            for (BlockPos p : BlockPos.iterate(table.add(-6, -3, -6), table.add(6, 3, 6))) {
                if (!(w.getBlockEntity(p) instanceof Inventory)) {
                    continue;
                }
                double d = p.getSquaredDistance(table);
                if (d < bd) {
                    bd = d;
                    best = p.toImmutable();
                }
            }
        }
        vil.depot = best;
        return best;
    }

    private static java.util.List<BlockPos> tables(ServerWorld w, VillageRecord vil, int r) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        BlockPos c = vil.center;
        for (BlockPos p : BlockPos.iterate(c.add(-r, -16, -r), c.add(r, 16, r))) {
            if (w.getBlockState(p).isOf(ModContent.BUILDERS_TABLE)) {
                out.add(p.toImmutable());
                if (out.size() >= 8) {
                    return out;
                }
            }
        }
        return out;
    }

    static int count(ServerWorld w, BlockPos depot, String item) {
        if (depot == null || !(w.getBlockEntity(depot) instanceof Inventory inv)) {
            return 0;
        }
        Item want = itemOf(item);
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.getItem() == want) {
                n += s.getCount();
            }
        }
        return n;
    }

    /** Tira até {@code want} unidades do baú; devolve quantas saíram. */
    static int take(ServerWorld w, BlockPos depot, String item, int want) {
        if (depot == null || want <= 0 || !(w.getBlockEntity(depot) instanceof Inventory inv)) {
            return 0;
        }
        Item it = itemOf(item);
        int got = 0;
        for (int i = 0; i < inv.size() && got < want; i++) {
            ItemStack s = inv.getStack(i);
            if (s.getItem() != it) {
                continue;
            }
            int take = Math.min(s.getCount(), want - got);
            s.decrement(take);
            inv.setStack(i, s.isEmpty() ? ItemStack.EMPTY : s);
            got += take;
        }
        if (got > 0) {
            inv.markDirty();
            if (w.getBlockEntity(depot) instanceof BlockEntity be) {
                be.markDirty();
            }
        }
        return got;
    }

    /** Guarda o que der; devolve quantas unidades entraram. */
    static int put(ServerWorld w, BlockPos depot, String item, int n) {
        if (depot == null || n <= 0 || !(w.getBlockEntity(depot) instanceof Inventory inv)) {
            return 0;
        }
        Item it = itemOf(item);
        int left = n;
        for (int i = 0; i < inv.size() && left > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) {
                int t = Math.min(left, it.getMaxCount());
                inv.setStack(i, new ItemStack(it, t));
                left -= t;
            } else if (s.getItem() == it && s.getCount() < s.getMaxCount()) {
                int t = Math.min(left, s.getMaxCount() - s.getCount());
                s.increment(t);
                left -= t;
            }
        }
        if (left < n) {
            inv.markDirty();
        }
        return n - left;
    }

    /** Há alguma obra por terminar na vila? Enquanto houver, nada de guardar excedente. */
    static boolean anyPending(BuilderSavedData data, VillageRecord vil) {
        for (Project p : data.projectsOf(vil.id)) {
            if (p.active()) {
                return true;
            }
        }
        return false;
    }

    /** Guarda no baú tudo o que passar de {@code keep} unidades de cada item. */
    static int storeSurplus(ServerWorld w, BuilderSavedData data, VillageRecord vil,
                            Map<String, Integer> stock, int keep) {
        if (anyPending(data, vil)) {
            return 0;
        }
        BlockPos depot = find(w, vil);
        if (depot == null) {
            return 0;
        }
        int moved = 0;
        for (Map.Entry<String, Integer> e : new java.util.ArrayList<>(stock.entrySet())) {
            int extra = e.getValue() - keep;
            if (extra <= 0) {
                continue;
            }
            int put = put(w, depot, e.getKey(), extra);
            if (put > 0) {
                moved += put;
                int left = e.getValue() - put;
                if (left <= 0) {
                    stock.remove(e.getKey());
                } else {
                    stock.put(e.getKey(), left);
                }
            }
        }
        return moved;
    }

    private static Item itemOf(String id) {
        Identifier i = Identifier.tryParse(id);
        return i == null ? net.minecraft.item.Items.AIR : Registries.ITEM.get(i);
    }
}
