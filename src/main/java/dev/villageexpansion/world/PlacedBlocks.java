package dev.villageexpansion.world;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;

/**
 * Blocos colocados por jogadores. É o que separa "pedra do mundo" de "parede de alguém": o construtor nunca
 * coleta um bloco que um jogador pôs ali, por mais natural que o bloco pareça.
 *
 * <p>Guardado por chunk, para a busca ser barata e o arquivo não virar uma lista gigante.
 */
public final class PlacedBlocks extends PersistentState {
    private static final String NAME = "villageexpansion_placed";
    /** Teto por chunk: além disso o chunk inteiro passa a ser tratado como construído. */
    private static final int PER_CHUNK_CAP = 4096;

    private final Map<Long, Set<Long>> byChunk = new HashMap<>();
    private final Set<Long> fullChunks = new HashSet<>();

    public static PlacedBlocks get(ServerWorld w) {
        return w.getPersistentStateManager().getOrCreate(
                new PersistentState.Type<>(PlacedBlocks::new, PlacedBlocks::fromNbt, null), NAME);
    }

    private static long chunkKey(BlockPos p) {
        return ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4);
    }

    public void add(BlockPos p) {
        long ck = chunkKey(p);
        if (fullChunks.contains(ck)) {
            return;
        }
        Set<Long> set = byChunk.computeIfAbsent(ck, k -> new HashSet<>());
        if (set.size() >= PER_CHUNK_CAP) {
            byChunk.remove(ck);
            fullChunks.add(ck);
        } else {
            set.add(p.asLong());
        }
        markDirty();
    }

    public void remove(BlockPos p) {
        Set<Long> set = byChunk.get(chunkKey(p));
        if (set != null && set.remove(p.asLong())) {
            markDirty();
        }
    }

    public boolean isPlayerPlaced(BlockPos p) {
        long ck = chunkKey(p);
        if (fullChunks.contains(ck)) {
            return true;
        }
        Set<Long> set = byChunk.get(ck);
        return set != null && set.contains(p.asLong());
    }

    /** Algum bloco de jogador num raio de {@code r} (em blocos) — vizinhança de construção. */
    public boolean anyNear(BlockPos p, int r) {
        for (int cx = (p.getX() - r) >> 4; cx <= (p.getX() + r) >> 4; cx++) {
            for (int cz = (p.getZ() - r) >> 4; cz <= (p.getZ() + r) >> 4; cz++) {
                long ck = ChunkPos.toLong(cx, cz);
                if (fullChunks.contains(ck)) {
                    return true;
                }
                Set<Long> set = byChunk.get(ck);
                if (set == null) {
                    continue;
                }
                for (long l : set) {
                    BlockPos q = BlockPos.fromLong(l);
                    if (Math.abs(q.getX() - p.getX()) <= r && Math.abs(q.getY() - p.getY()) <= r
                            && Math.abs(q.getZ() - p.getZ()) <= r) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtCompound chunks = new NbtCompound();
        for (Map.Entry<Long, Set<Long>> e : byChunk.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;
            }
            long[] arr = new long[e.getValue().size()];
            int i = 0;
            for (long l : e.getValue()) {
                arr[i++] = l;
            }
            chunks.putLongArray(Long.toString(e.getKey()), arr);
        }
        nbt.put("chunks", chunks);
        long[] full = new long[fullChunks.size()];
        int i = 0;
        for (long l : fullChunks) {
            full[i++] = l;
        }
        nbt.putLongArray("full", full);
        return nbt;
    }

    public static PlacedBlocks fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        PlacedBlocks s = new PlacedBlocks();
        NbtCompound chunks = nbt.getCompound("chunks");
        for (String k : chunks.getKeys()) {
            Set<Long> set = new HashSet<>();
            for (long l : chunks.getLongArray(k)) {
                set.add(l);
            }
            try {
                s.byChunk.put(Long.parseLong(k), set);
            } catch (NumberFormatException ignored) {
                // chave corrompida: ignora esse chunk
            }
        }
        for (long l : nbt.getLongArray("full")) {
            s.fullChunks.add(l);
        }
        return s;
    }
}
