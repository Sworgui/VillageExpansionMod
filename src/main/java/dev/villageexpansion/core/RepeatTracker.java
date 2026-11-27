package dev.villageexpansion.core;

import java.util.Objects;

/** Conta repetições consecutivas da mesma chave (mesma receita, mesmo recurso...). */
public final class RepeatTracker {
    private String key;
    private int count;

    public int hit(String k) {
        if (Objects.equals(key, k)) {
            count++;
        } else {
            key = k;
            count = 1;
        }
        return count;
    }

    public void reset() {
        key = null;
        count = 0;
    }
}
