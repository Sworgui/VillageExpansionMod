package dev.villageexpansion.ai;

import dev.villageexpansion.config.ModConfig;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/**
 * Segue uma lista de pontos, um de cada vez (distâncias curtas: o pathfinding vanilla é confiável nelas).
 * Se um ponto não for alcançado dentro do limite de tempo, teletransporta até ele (se a configuração permitir),
 * porque dentro de uma mina travar o construtor é pior do que dar um "pulo".
 */
final class Walker {
    enum Status { RUNNING, ARRIVED, FAILED }

    private final List<BlockPos> pts;
    private final boolean tp;
    private int i;
    private long since = -1;
    private int teleports;
    private int dug;

    Walker(List<BlockPos> pts, boolean allowTeleport) {
        this.pts = pts;
        this.tp = allowTeleport && ModConfig.mineTeleportFallback;
    }

    int index() {
        return i;
    }

    int size() {
        return pts.size();
    }

    BlockPos last() {
        return pts.isEmpty() ? null : pts.get(pts.size() - 1);
    }

    Status tick(BuilderController c, long now, double close) {
        if (i >= pts.size()) {
            return Status.ARRIVED;
        }
        if (since < 0) {
            since = now;
        }
        BlockPos p = pts.get(i);
        c.nav.go(p, close, now);
        if (c.nav.arrived(c.v)) {
            i++;
            since = now;
            c.progress();
            if (i >= pts.size()) {
                c.nav.clear();
                return Status.ARRIVED;
            }
            return Status.RUNNING;
        }
        if (now - since > ModConfig.navTimeoutTicks) {
            // primeiro tenta abrir caminho quebrando o que está na frente
            if (dug < 12 && PathClear.step(c, p, now)) {
                dug++;
                since = now - ModConfig.navTimeoutTicks / 2;
                return Status.RUNNING;
            }
            if (!tp || teleports >= 6) {
                return Status.FAILED;
            }
            if (!c.world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                return Status.FAILED;
            }
            teleports++;
            c.v.getNavigation().stop();
            c.v.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, c.v.getYaw(), 0.0f);
            c.progress();
            ModConfig.LOG.info("[{}] caminho travado; teletransporte para {}", c.v.getUuid().toString().substring(0, 8), p);
            since = now;
        }
        return Status.RUNNING;
    }
}
