package org.openstream.player.data.network

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

data class CacheEntry<V>(
    val value: V,
    val storedAt: Long = System.currentTimeMillis()
) {
    fun isExpired(ttlMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - storedAt >= ttlMs
}

/**
 * Thread-safe TTL cache with in-flight request coalescing via [CompletableDeferred].
 */
class SimpleCache<K : Any, V>(
    private val ttlMs: Long = DEFAULT_TTL_MS
) {
    private val entries = ConcurrentHashMap<K, CacheEntry<V>>()
    private val inflight = ConcurrentHashMap<K, CompletableDeferred<V>>()

    fun cachedAgeMs(key: K): Long? {
        val entry = entries[key] ?: return null
        val now = System.currentTimeMillis()
        if (entry.isExpired(ttlMs, now)) return null
        return now - entry.storedAt
    }

    fun getIfValid(key: K, keep: (V) -> Boolean = { true }): V? {
        val entry = entries[key] ?: return null
        if (entry.isExpired(ttlMs)) return null
        return entry.value.takeIf(keep)
    }

    suspend fun getOrPut(
        key: K,
        keep: (V) -> Boolean = { true },
        loader: suspend () -> V
    ): V {
        getIfValid(key, keep)?.let { return it }

        val newDeferred = CompletableDeferred<V>()
        val existingDeferred = inflight.putIfAbsent(key, newDeferred)
        if (existingDeferred != null) {
            return existingDeferred.await()
        }

        return try {
            val loaded = loader()
            if (keep(loaded)) {
                entries[key] = CacheEntry(loaded, System.currentTimeMillis())
            }
            newDeferred.complete(loaded)
            loaded
        } catch (t: Throwable) {
            newDeferred.completeExceptionally(t)
            throw t
        } finally {
            inflight.remove(key, newDeferred)
        }
    }

    fun put(key: K, value: V) {
        entries[key] = CacheEntry(value, System.currentTimeMillis())
    }

    fun invalidate(key: K) {
        entries.remove(key)
    }

    fun clear() {
        entries.clear()
    }

    companion object {
        const val DEFAULT_TTL_MS = 86_400_000L
    }
}
