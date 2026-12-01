package ua.kpi.comsys.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository;
import ua.kpi.comsys.polyglot.java.LogAnalysisReport;
import ua.kpi.comsys.polyglot.java.LogChunkRequest;
import ua.kpi.comsys.polyglot.kotlin.RepositoryExtensionsKt;
import ua.kpi.comsys.polyglot.kotlin.ServerTelemetryProcessor;

/**
 * Перевірка Kotlin ABI з боку Java: якщо анотації @JvmStatic/@JvmOverloads/@Throws
 * зникнуть, цей клас просто не скомпілюється.
 */
@Timeout(10)
class JavaInteropTest {

    private final JavaServerLogRepository repo = new JavaServerLogRepository(
            Map.of("srv-a", List.of("ERROR x WARN", "WARN y", "ERROR z")), 0, 0);

    @Test
    @DisplayName("Extension-функції викликаються як статичні методи RepositoryExtensionsKt")
    void extensionAsStaticMethod() {
        assertEquals("=== CLUSTER: EU-WEST-COMSYS ===", RepositoryExtensionsKt.clusterBadge(repo));
        assertEquals(1, RepositoryExtensionsKt.serverCount(repo));
    }

    @Test
    @DisplayName("@JvmStatic фабрика та всі перевантаження @JvmOverloads")
    void overloadsAndStaticFactory() throws IOException {
        try (ServerTelemetryProcessor service = ServerTelemetryProcessor.create(repo)) {
            CompletableFuture<LogAnalysisReport> defaults = service.analyzeLogsAsync("srv-a");
            CompletableFuture<LogAnalysisReport> fromChunk = service.analyzeLogsAsync("srv-a", 1);
            CompletableFuture<LogAnalysisReport> range = service.analyzeLogsAsync("srv-a", 0, 0);

            assertEquals(new Counts(2, 2), Counts.of(defaults.join()));
            assertEquals(new Counts(1, 1), Counts.of(fromChunk.join()));
            assertEquals(new Counts(1, 1), Counts.of(range.join()));
        }
    }

    @Test
    @DisplayName("@Throws(IOException) - checked-виняток у Java")
    void checkedIOException() {
        try (ServerTelemetryProcessor service = ServerTelemetryProcessor.create(repo)) {
            assertThrows(IOException.class, () -> service.analyzeLogsAsync("srv-unknown"));
        }
    }

    @Test
    @DisplayName("Репозиторій повертає null для невідомих сервера або чанка")
    void repositoryReturnsNullForUnknownData() {
        assertNotNull(repo.fetchLogChunk("srv-a", 0));
        assertNull(repo.fetchLogChunk("srv-a", 3));
        assertNull(repo.fetchLogChunk("srv-b", 0));
    }

    @Test
    @DisplayName("Компактний конструктор record валідує межі чанків")
    void recordValidation() {
        assertThrows(NullPointerException.class, () -> new LogChunkRequest(nullString(), 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogChunkRequest("srv-a", -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogChunkRequest("srv-a", 2, 1));
        assertEquals(2, new LogChunkRequest("srv-a", 2, 2).endChunk());
    }

    @Test
    @DisplayName("HybridApp запускається без помилок")
    void hybridAppRuns() {
        HybridApp.main(new String[0]);
    }

    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    private static String nullString() {
        return null; // навмисне порушення контракту @NullMarked для перевірки валідації
    }

    private record Counts(int errors, int warnings) {
        static Counts of(LogAnalysisReport report) {
            return new Counts(report.totalErrors(), report.totalWarnings());
        }
    }
}
