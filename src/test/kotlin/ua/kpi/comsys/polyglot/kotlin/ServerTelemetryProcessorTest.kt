package ua.kpi.comsys.polyglot.kotlin

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Timeout
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository
import ua.kpi.comsys.polyglot.java.LogChunkRequest

@Timeout(10)
class ServerTelemetryProcessorTest {

    /** Репозиторій з контрольованими даними, що фіксує потоки та одночасність викликів. */
    private class RecordingRepository(
        chunks: Map<String, List<String>>,
        delayMs: Long,
    ) : JavaServerLogRepository(chunks, delayMs, delayMs) {
        val threads = ConcurrentLinkedQueue<Thread>()
        private val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()

        override fun fetchLogChunk(serverId: String, chunkIndex: Int): String? {
            threads += Thread.currentThread()
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
            try {
                return super.fetchLogChunk(serverId, chunkIndex)
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    private val chunks = mapOf(
        "srv-test" to listOf(
            "10:00 ERROR db down\n10:01 WARN slow query\n10:02 INFO ok",
            "10:03 error lowercase\n10:04 ERROR again",
            "10:05 WARN disk\n10:06 WARN memory\n10:07 DEBUG trace",
        ),
    )

    private val repository = RecordingRepository(chunks, delayMs = 200)
    private val processor = ServerTelemetryProcessor(repository)

    @AfterTest
    fun tearDown() = processor.close()

    @Test
    @DisplayName("Рахує ERROR та WARN у всіх чанках (без урахування регістру)")
    fun countsLevels() = runBlocking {
        val report = processor.analyzeServerLogs(LogChunkRequest("srv-test", 0, 2))

        assertEquals("srv-test", report.serverId())
        assertEquals(3, report.totalErrors())
        assertEquals(3, report.totalWarnings())
    }

    @Test
    @DisplayName("Відсутні чанки (null з Java) замінюються порожнім рядком")
    fun treatsMissingChunksAsEmpty() = runBlocking {
        // чанки 3..7 не існують -> репозиторій повертає null
        val report = processor.analyzeServerLogs(LogChunkRequest("srv-test", 2, 7))

        assertEquals(0, report.totalErrors())
        assertEquals(2, report.totalWarnings())
        assertEquals(6, repository.threads.size)
    }

    @Test
    @DisplayName("Чанки читаються паралельно на віртуальних потоках")
    fun readsChunksInParallelOnVirtualThreads() = runBlocking {
        val report = processor.analyzeServerLogs(LogChunkRequest("srv-test", 0, 9))

        // 10 чанків по 200 мс послідовно = 2 с; паралельно - трохи більше 200 мс
        assertTrue(report.durationMs() < 800, "duration ${report.durationMs()} ms")
        assertTrue(repository.maxInFlight.get() >= 5, "maxInFlight ${repository.maxInFlight.get()}")
        assertTrue(repository.threads.all { it.isVirtual }, "all reads must run on virtual threads")
    }

    @Test
    @DisplayName("Асинхронний фасад з аргументами за замовчуванням повертає CompletableFuture")
    fun asyncFacadeWithDefaults() {
        val report = processor.analyzeLogsAsync("srv-test").join()

        assertEquals(3, report.totalErrors())
        assertEquals(3, report.totalWarnings())
        // за замовчуванням 0..5 -> 6 звернень до репозиторію
        assertEquals(6, repository.threads.size)
    }

    @Test
    @DisplayName("Невідомий сервер -> IOException")
    fun unknownServerThrowsIOException() {
        val error = assertFailsWith<IOException> { processor.analyzeLogsAsync("srv-missing") }
        assertTrue(error.message!!.contains("srv-missing"))
    }

    @Test
    @DisplayName("Некоректні межі чанків -> IllegalArgumentException")
    fun invalidBoundaries() {
        assertFailsWith<IllegalArgumentException> { processor.analyzeLogsAsync("srv-test", 3, 1) }
        assertFailsWith<IllegalArgumentException> { processor.analyzeLogsAsync("srv-test", -1, 1) }
    }

    @Test
    @DisplayName("Extension-функції для Java-репозиторію")
    fun extensions() {
        val defaultRepository = JavaServerLogRepository()
        assertEquals("=== CLUSTER: EU-WEST-COMSYS ===", defaultRepository.clusterBadge())
        assertEquals(3, defaultRepository.serverCount)
    }
}
