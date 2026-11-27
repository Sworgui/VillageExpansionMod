package dev.villageexpansion.ai;

import java.util.Optional;
import net.minecraft.entity.ai.brain.Brain;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.ai.brain.WalkTarget;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Navegação cooperativa com o Brain vanilla: o destino é escrito na memória WALK_TARGET (o MoveToTargetTask
 * vanilla faz o pathfinding persistente) e só é reescrito quando muda. Com WALK_TARGET sempre presente,
 * as tarefas vanilla de passeio aleatório (que exigem a memória ausente) não disputam o movimento.
 */
final class Nav {
    private BlockPos dest;
    private double close = 1.5;
    private long since;
    private BlockPos holdPos;

    void go(BlockPos p, double closeEnough, long now) {
        if (dest == null || !dest.equals(p)) {
            dest = p.toImmutable();
            since = now;
        }
        close = closeEnough;
    }

    void clear() {
        dest = null;
    }

    BlockPos dest() {
        return dest;
    }

    long elapsed(long now) {
        return dest == null ? 0 : now - since;
    }

    boolean arrived(VillagerEntity v) {
        if (dest == null) {
            return true;
        }
        Vec3d c = Vec3d.ofBottomCenter(dest);
        return c.squaredDistanceTo(v.getPos()) <= close * close && Math.abs(v.getY() - dest.getY()) <= 1.6;
    }

    /** Chamado a cada tick pelo controlador (depois do tick das entidades). */
    void drive(VillagerEntity v, float speed) {
        Brain<VillagerEntity> brain = v.getBrain();
        BlockPos want;
        if (dest != null) {
            want = dest;
            holdPos = null;
        } else {
            if (holdPos == null || holdPos.getSquaredDistance(v.getBlockPos()) > 9) {
                holdPos = v.getBlockPos();
            }
            want = holdPos;
        }
        Optional<WalkTarget> cur = brain.getOptionalMemory(MemoryModuleType.WALK_TARGET);
        if (cur.isEmpty() || !cur.get().getLookTarget().getBlockPos().equals(want)) {
            brain.remember(MemoryModuleType.WALK_TARGET, new WalkTarget(want, speed, 1));
        }
    }

    void release() {
        dest = null;
        holdPos = null;
    }
}
