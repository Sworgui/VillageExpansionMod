package dev.villageexpansion.world;

import dev.villageexpansion.core.MinePlan;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;

/**
 * A mina compartilhada de uma vila. Só a lista de trechos e o progresso (colunas escavadas) são salvos;
 * a geometria de cada coluna vem de {@link MinePlan}. Vários construtores trabalham na mesma mina,
 * cada um reservando um trecho por vez; novos corredores são acrescentados em vez de criar outra mina.
 */
public final class MineRecord {
    public enum Status { ACTIVE, ABANDONED }

    public static final class SegData {
        public MinePlan.Kind kind = MinePlan.Kind.RAMP;
        public int x;
        public int y;
        public int z;
        public int dir;
        public int len;
        public int done;
        /** Trecho de onde este parte (-1 = a superfície) e a coluna do pai onde se liga. */
        public int parent = -1;
        public int attach;
        /** Nível a que o trecho pertence. */
        public int level;
        /** Colunas cujos elementos (suportes, tochas, baús, acabamento) já foram colocados. */
        public int fdone;
        /** Trecho descartado (a rampa foi desviada por água): não escavar nem contar. */
        public boolean dead;

        public MinePlan.Seg seg() {
            return new MinePlan.Seg(kind, x, y, z, dir, len);
        }

        NbtCompound toNbt() {
            NbtCompound n = new NbtCompound();
            n.putInt("k", kind.ordinal());
            n.putInt("x", x);
            n.putInt("y", y);
            n.putInt("z", z);
            n.putInt("d", dir);
            n.putInt("l", len);
            n.putInt("done", done);
            n.putInt("p", parent);
            n.putInt("a", attach);
            n.putInt("lv", level);
            n.putInt("fd", fdone);
            n.putBoolean("dead", dead);
            return n;
        }

        static SegData fromNbt(NbtCompound n) {
            SegData s = new SegData();
            MinePlan.Kind[] ks = MinePlan.Kind.values();
            s.kind = ks[Math.max(0, Math.min(ks.length - 1, n.getInt("k")))];
            s.x = n.getInt("x");
            s.y = n.getInt("y");
            s.z = n.getInt("z");
            s.dir = n.getInt("d") & 3;
            s.len = n.getInt("l");
            s.done = n.getInt("done");
            s.parent = n.getInt("p");
            s.attach = n.getInt("a");
            s.level = n.getInt("lv");
            s.fdone = n.getInt("fd");
            s.dead = n.getBoolean("dead");
            return s;
        }
    }

    /** Um nível: um patamar-central (hub) e os corredores que saem dele. */
    public static final class Level {
        public int hubSeg;
        public int hubX;
        public int hubY;
        public int hubZ;
        public int hubDir;
        public final List<Integer> corridors = new ArrayList<>();

        NbtCompound toNbt() {
            NbtCompound n = new NbtCompound();
            n.putInt("hs", hubSeg);
            n.putInt("hx", hubX);
            n.putInt("hy", hubY);
            n.putInt("hz", hubZ);
            n.putInt("hd", hubDir);
            int[] arr = new int[corridors.size()];
            for (int i = 0; i < arr.length; i++) {
                arr[i] = corridors.get(i);
            }
            n.putIntArray("corr", arr);
            return n;
        }

        static Level fromNbt(NbtCompound n) {
            Level l = new Level();
            l.hubSeg = n.getInt("hs");
            l.hubX = n.getInt("hx");
            l.hubY = n.getInt("hy");
            l.hubZ = n.getInt("hz");
            l.hubDir = n.getInt("hd") & 3;
            for (int v : n.getIntArray("corr")) {
                l.corridors.add(v);
            }
            return l;
        }
    }

    public final UUID id;
    public UUID villageId;
    public BlockPos entrance = BlockPos.ORIGIN;
    public Status status = Status.ACTIVE;
    /** A boca da mina já ganhou o acabamento (postes, viga e tochas). */
    public boolean entranceDone;
    public final List<SegData> segs = new ArrayList<>();
    public final List<Level> levels = new ArrayList<>();

    public MineRecord(UUID id) {
        this.id = id;
    }

    public MinePlan.Seg seg(int i) {
        return segs.get(i).seg();
    }

    public int done(int i) {
        return segs.get(i).done;
    }

    public void setDone(int i, int done) {
        segs.get(i).done = done;
    }

    /** Acrescenta um único trecho e devolve o seu índice. */
    public int addSeg(MinePlan.Seg s, int parent, int attach) {
        return addSeg(s, parent, attach, levels.size());
    }

    public int addSeg(MinePlan.Seg s, int parent, int attach, int level) {
        SegData d = new SegData();
        d.level = level;
        d.kind = s.kind();
        d.x = s.x();
        d.y = s.y();
        d.z = s.z();
        d.dir = s.dir();
        d.len = s.len();
        d.parent = parent;
        d.attach = attach;
        segs.add(d);
        return segs.size() - 1;
    }

    /** Acrescenta uma sequência rampa/patamar encadeada; devolve o índice do último trecho (o hub). */
    public int append(List<MinePlan.Seg> list, int firstParent, int firstAttach, int level) {
        int parent = firstParent;
        int attach = firstAttach;
        int last = -1;
        for (MinePlan.Seg s : list) {
            last = addSeg(s, parent, attach, level);
            attach = s.kind() == MinePlan.Kind.RAMP ? s.len() - 1 : 1;
            parent = last;
        }
        return last;
    }

    public Level deepest() {
        return levels.isEmpty() ? null : levels.get(levels.size() - 1);
    }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putUuid("id", id);
        if (villageId != null) {
            n.putUuid("village", villageId);
        }
        n.putLong("entrance", entrance.asLong());
        n.putString("status", status.name());
        n.putBoolean("entranceDone", entranceDone);
        NbtList sl = new NbtList();
        for (SegData s : segs) {
            sl.add(s.toNbt());
        }
        n.put("segs", sl);
        NbtList ll = new NbtList();
        for (Level l : levels) {
            ll.add(l.toNbt());
        }
        n.put("levels", ll);
        return n;
    }

    public static MineRecord fromNbt(NbtCompound n) {
        MineRecord m = new MineRecord(n.getUuid("id"));
        if (n.contains("village")) {
            m.villageId = n.getUuid("village");
        }
        m.entrance = BlockPos.fromLong(n.getLong("entrance"));
        m.entranceDone = n.getBoolean("entranceDone");
        try {
            m.status = Status.valueOf(n.getString("status"));
        } catch (IllegalArgumentException e) {
            m.status = Status.ACTIVE;
        }
        NbtList sl = n.getList("segs", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < sl.size(); i++) {
            m.segs.add(SegData.fromNbt(sl.getCompound(i)));
        }
        NbtList ll = n.getList("levels", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < ll.size(); i++) {
            m.levels.add(Level.fromNbt(ll.getCompound(i)));
        }
        return m;
    }
}
