package dev.villageexpansion.core;

/** Detecta ausência de progresso: sem movimento e sem mudança na chave de progresso. */
public final class StuckDetector {
    private double lx;
    private double ly;
    private double lz;
    private long lastKey;
    private long lastProgressTick;
    private boolean init;

    public void reset(long now) {
        init = false;
        lastProgressTick = now;
    }

    public void observe(long now, double x, double y, double z, long progressKey) {
        if (!init) {
            init = true;
            lx = x;
            ly = y;
            lz = z;
            lastKey = progressKey;
            lastProgressTick = now;
            return;
        }
        double dx = x - lx;
        double dy = y - ly;
        double dz = z - lz;
        if (dx * dx + dy * dy + dz * dz > 0.0625 || progressKey != lastKey) {
            lx = x;
            ly = y;
            lz = z;
            lastKey = progressKey;
            lastProgressTick = now;
        }
    }

    public long stalledFor(long now) {
        return now - lastProgressTick;
    }

    public boolean isStuck(long now, long limitTicks) {
        return init && stalledFor(now) >= limitTicks;
    }
}
