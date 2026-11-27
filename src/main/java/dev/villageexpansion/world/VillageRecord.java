package dev.villageexpansion.world;

import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;

/** Uma vila criada/expandida por construtores. Só é "finalizada" quando o Sino existe. */
public final class VillageRecord {
    public final UUID id;
    public BlockPos center;
    public String style = "plains";
    public boolean hasBell;

    public VillageRecord(UUID id, BlockPos center) {
        this.id = id;
        this.center = center;
    }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putUuid("id", id);
        n.putLong("center", center.asLong());
        n.putString("style", style);
        n.putBoolean("bell", hasBell);
        return n;
    }

    public static VillageRecord fromNbt(NbtCompound n) {
        VillageRecord v = new VillageRecord(n.getUuid("id"), BlockPos.fromLong(n.getLong("center")));
        v.style = n.getString("style");
        v.hasBell = n.getBoolean("bell");
        return v;
    }
}
