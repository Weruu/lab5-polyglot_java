package ua.kpi.comsys.polyglot.kotlin

import ua.kpi.comsys.polyglot.java.JavaServerLogRepository

/**
 * Extension-функція для Java-класу репозиторію.
 *
 * З Java викликається як статичний метод згенерованого класу:
 * `RepositoryExtensionsKt.clusterBadge(repo)`.
 */
fun JavaServerLogRepository.clusterBadge(): String = "=== CLUSTER: ${getClusterRegion()} ==="

/**
 * Extension-властивість: кількість серверів, відомих репозиторію.
 *
 * Без `@JvmName` Java бачила б геттер `getServerCount(repo)`;
 * з анотацією - `RepositoryExtensionsKt.serverCount(repo)`.
 */
val JavaServerLogRepository.serverCount: Int
    @JvmName("serverCount")
    get() = knownServers().size
