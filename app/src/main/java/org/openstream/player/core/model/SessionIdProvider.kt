package org.openstream.player.core.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

enum class DeviceIdStrategy {
    PER_SESSION_UUID,
    ROTATE_ON_RETRY,
    PERSISTENT_RANDOM
}

interface SessionIdProvider {
    val strategy: StateFlow<DeviceIdStrategy>
    fun currentSessionId(): String
    fun rotateSessionId(): String
    fun getDeviceId(): String = currentSessionId()
    fun rotateDeviceId(): String = rotateSessionId()
    fun setStrategy(strategy: DeviceIdStrategy)
    fun sessionPoolSnapshot(): List<String> = listOf(currentSessionId())
    fun lastReportedLimit(): Int? = null
    fun recordLimit(limit: Int?) {}
}

class DefaultSessionIdProvider(
    initialStrategy: DeviceIdStrategy = DeviceIdStrategy.PER_SESSION_UUID,
    private val persistedIdReader: () -> String? = { null },
    private val persistedIdWriter: (String) -> Unit = {},
    private val strategyWriter: (DeviceIdStrategy) -> Unit = {},
    private val poolSize: Int = DEFAULT_POOL_SIZE
) : SessionIdProvider {

    private val _strategy = MutableStateFlow(initialStrategy)
    override val strategy: StateFlow<DeviceIdStrategy> = _strategy.asStateFlow()

    private val poolLock = Any()
    private val sessionPool = ArrayDeque<String>()
    private val exhaustedIds = HashSet<String>()
    private val currentSessionRef = AtomicReference<String?>(null)
    private val lastLimitRef = AtomicReference<Int?>(null)

    override fun currentSessionId(): String {
        val current = currentSessionRef.get()
        if (!current.isNullOrBlank()) return current

        synchronized(poolLock) {
            currentSessionRef.get()?.takeIf { it.isNotBlank() }?.let { return it }
            val resolved = when (_strategy.value) {
                DeviceIdStrategy.PERSISTENT_RANDOM -> {
                    persistedIdReader()?.takeIf { it.isNotBlank() } ?: nextFreshUuidLocked().also {
                        persistedIdWriter(it)
                    }
                }
                DeviceIdStrategy.PER_SESSION_UUID,
                DeviceIdStrategy.ROTATE_ON_RETRY -> nextFreshUuidLocked()
            }
            currentSessionRef.set(resolved)
            ensurePoolLocked()
            return resolved
        }
    }

    override fun rotateSessionId(): String {
        synchronized(poolLock) {
            currentSessionRef.get()?.takeIf { it.isNotBlank() }?.let { exhaustedIds.add(it) }
            val fresh = nextFreshUuidLocked()
            currentSessionRef.set(fresh)
            if (_strategy.value == DeviceIdStrategy.PERSISTENT_RANDOM) {
                persistedIdWriter(fresh)
            }
            ensurePoolLocked()
            return fresh
        }
    }

    override fun setStrategy(strategy: DeviceIdStrategy) {
        _strategy.value = strategy
        strategyWriter(strategy)
        if (strategy != DeviceIdStrategy.PERSISTENT_RANDOM) {
            rotateSessionId()
        }
    }

    override fun sessionPoolSnapshot(): List<String> = synchronized(poolLock) {
        ensurePoolLocked()
        buildList {
            currentSessionRef.get()?.takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(sessionPool)
        }
    }

    override fun lastReportedLimit(): Int? = lastLimitRef.get()

    override fun recordLimit(limit: Int?) {
        if (limit != null) {
            lastLimitRef.set(limit)
        }
    }

    private fun nextFreshUuidLocked(): String {
        ensurePoolLocked()
        return if (sessionPool.isNotEmpty()) {
            sessionPool.removeFirst()
        } else {
            generateUniqueUuidLocked()
        }
    }

    private fun ensurePoolLocked() {
        val targetSize = poolSize.coerceAtLeast(1)
        while (sessionPool.size < targetSize) {
            sessionPool.addLast(generateUniqueUuidLocked())
        }
    }

    private fun generateUniqueUuidLocked(): String {
        var candidate = UUID.randomUUID().toString()
        while (exhaustedIds.contains(candidate) ||
            sessionPool.contains(candidate) ||
            candidate == currentSessionRef.get()
        ) {
            candidate = UUID.randomUUID().toString()
        }
        return candidate
    }

    companion object {
        const val DEFAULT_POOL_SIZE = 8
    }
}
