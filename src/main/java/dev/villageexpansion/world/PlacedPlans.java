package dev.villageexpansion.world;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;

/**
 * Qual obra cada Plano de Obra no chão representa. Fica fora do bloco de propósito: assim o bloco não precisa
 * de BlockEntity e a obra continua existindo mesmo se o chunk do plano descarregar.
 *
 * <p>Quem tira o plano daqui antes de quebrar o bloco é o próprio mod (obra concluída, ou a construção
 * passando por cima daquela célula). Então um bloco quebrado que <em>ainda</em> está nesta lista só pode ter
 * sido quebrado por alguém — e é isso que cancela a obra.
 */
public final class PlacedPlans extends PersistentState {
    private static final String NAME = "villageexpansion_plans";

    private final Map<Long, UUID> byPos = new HashMap<>();

    public static PlacedPlans get(ServerWorld w) {
        return w.getPersistentStateManager().getOrCreate(
                new PersistentState.Type<>(PlacedPlans::new, PlacedPlans::fromNbt, null), NAME);
    }

    public void put(BlockPos pos, UUID projectId) {
        byPos.put(pos.asLong(), projectId);
        markDirty();
    }

    /** @return a obra que estava marcada ali, ou null. */
    public UUID remove(BlockPos pos) {
        UUID gone = byPos.remove(pos.asLong());
        if (gone != null) {
            markDirty();
        }
        return gone;
    }

    public UUID at(BlockPos pos) {
        return byPos.get(pos.asLong());
    }

    /** Onde está o plano de uma obra, ou null se não houver (obra que a vila decidiu sozinha). */
    public BlockPos posOf(UUID projectId) {
        for (Map.Entry<Long, UUID> e : byPos.entrySet()) {
            if (e.getValue().equals(projectId)) {
                return BlockPos.fromLong(e.getKey());
            }
        }
        return null;
    }

    public static PlacedPlans fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        PlacedPlans s = new PlacedPlans();
        NbtList list = nbt.getList("plans", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound c = list.getCompound(i);
            if (c.containsUuid("id")) {
                s.byPos.put(c.getLong("pos"), c.getUuid("id"));
            }
        }
        return s;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList list = new NbtList();
        for (Map.Entry<Long, UUID> e : byPos.entrySet()) {
            NbtCompound c = new NbtCompound();
            c.putLong("pos", e.getKey());
            c.putUuid("id", e.getValue());
            list.add(c);
        }
        nbt.put("plans", list);
        return nbt;
    }
}
