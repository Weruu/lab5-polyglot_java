package ua.kpi.comsys.polyglot.kotlin

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.future.future
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository
import ua.kpi.comsys.polyglot.java.LogAnalysisReport
import ua.kpi.comsys.polyglot.java.LogChunkRequest

/**
 * Kotlin-сервіс аналітики логів: паралельно читає чанки з Java-репозиторію
 * корутинами, що виконуються на віртуальних потоках Java 25.
 *
 * Сервіс володіє диспатчером, тому реалізує [AutoCloseable] (у Java - try-with-resources).
 */
class ServerTelemetryProcessor(
    private val repository: JavaServerLogRepository,
) : AutoCloseable {

    // Диспатчер корутин поверх віртуальних потоків: кожна корутина-задача
    // отримує власний віртуальний потік, блокуючий Thread.sleep у репозиторії не займає потік ОС
    private val LoomDispatcher: ExecutorCoroutineDispatcher =
        Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()

    // Скоуп для асинхронного фасаду; SupervisorJob - падіння одного запиту не скасовує інші
    private val facadeScope = CoroutineScope(SupervisorJob() + LoomDispatcher)

    /**
     * Паралельно читає чанки `startChunk..endChunk` і рахує записи ERROR та WARN.
     * Відсутні чанки (`null` з Java-репозиторію) вважаються порожніми.
     */
    suspend fun analyzeServerLogs(request: LogChunkRequest): LogAnalysisReport = coroutineScope {
        val startTime = System.currentTimeMillis()

        val countsPerChunk: List<Pair<Int, Int>> = (request.startChunk()..request.endChunk())
            .map { index ->
                async(LoomDispatcher) {
                    // fetchLogChunk позначено @Nullable -> тип String?; без ?: код не скомпілюється
                    val chunk: String = repository.fetchLogChunk(request.serverId(), index) ?: ""
                    Pair(countOccurrences(chunk, "ERROR"), countOccurrences(chunk, "WARN"))
                }
            }
            .awaitAll()

        val totalErrors = countsPerChunk.sumOf { it.first }
        val totalWarnings = countsPerChunk.sumOf { it.second }

        LogAnalysisReport(
            request.serverId(),
            totalErrors,
            totalWarnings,
            System.currentTimeMillis() - startTime,
        )
    }

    /**
     * Java-friendly асинхронний фасад над [analyzeServerLogs].
     *
     * - `@JvmOverloads` генерує перевантаження `(serverId)`, `(serverId, startChunk)`
     *   та `(serverId, startChunk, endChunk)` - значення за замовчуванням доступні з Java;
     * - `@Throws(IOException::class)` додає `throws IOException` у сигнатуру байткоду,
     *   тож Java-компілятор вимагає обробити checked-виняток.
     *
     * @throws IOException якщо сервер недоступний (невідомий кластеру)
     * @throws IllegalArgumentException якщо межі чанків некоректні
     */
    @JvmOverloads
    @Throws(IOException::class)
    fun analyzeLogsAsync(
        serverId: String,
        startChunk: Int = DEFAULT_START_CHUNK,
        endChunk: Int = DEFAULT_END_CHUNK,
    ): CompletableFuture<LogAnalysisReport> {
        if (!repository.isKnownServer(serverId)) {
            throw IOException("Server '$serverId' is unreachable in cluster ${repository.getClusterRegion()}")
        }
        val request = LogChunkRequest(serverId, startChunk, endChunk)
        return facadeScope.future { analyzeServerLogs(request) }
    }

    override fun close() {
        facadeScope.cancel()
        LoomDispatcher.close()
    }

    private fun countOccurrences(text: String, word: String): Int =
        text.split("\\s+".toRegex()).count {
            it.equals(word, ignoreCase = true)
        }

    companion object {
        const val DEFAULT_START_CHUNK = 0
        const val DEFAULT_END_CHUNK = 5

        /**
         * Фабричний метод. Завдяки `@JvmStatic` з Java викликається як
         * `ServerTelemetryProcessor.create(repo)`, без `.Companion`.
         */
        @JvmStatic
        fun create(repository: JavaServerLogRepository): ServerTelemetryProcessor =
            ServerTelemetryProcessor(repository)
    }
}
