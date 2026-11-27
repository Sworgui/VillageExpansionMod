package dev.villageexpansion.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Reservas temporárias (lease) com expiração: estações, blocos-alvo, etc. */
public final class LeaseManager<K> {
    private record Lease(UUID owner, long expiresAt) {
    }

    private final Map<K, Lease> leases = new HashMap<>();

    public boolean tryAcquire(K key, UUID owner, long now, long duration) {
        Lease l = leases.get(key);
        if (l != null && l.expiresAt() > now && !l.owner().equals(owner)) {
            return false;
        }
        leases.put(key, new Lease(owner, now + duration));
        return true;
    }

    public boolean renew(K key, UUID owner, long now, long duration) {
        Lease l = leases.get(key);
        if (l == null || !l.owner().equals(owner) || l.expiresAt() <= now) {
            return false;
        }
        leases.put(key, new Lease(owner, now + duration));
        return true;
    }

    public void release(K key, UUID owner) {
        Lease l = leases.get(key);
        if (l != null && l.owner().equals(owner)) {
            leases.remove(key);
        }
    }

    public void releaseAll(UUID owner) {
        leases.values().removeIf(l -> l.owner().equals(owner));
    }

    public boolean isHeldByOther(K key, UUID me, long now) {
        Lease l = leases.get(key);
        return l != null && l.expiresAt() > now && !l.owner().equals(me);
    }

    public Optional<UUID> holder(K key, long now) {
        Lease l = leases.get(key);
        return l != null && l.expiresAt() > now ? Optional.of(l.owner()) : Optional.empty();
    }

    /** Remove leases vencidos (recuperação caso o dono tenha desaparecido). */
    public int purge(long now) {
        int before = leases.size();
        leases.values().removeIf(l -> l.expiresAt() <= now);
        return before - leases.size();
    }

    public int size() {
        return leases.size();
    }
}
