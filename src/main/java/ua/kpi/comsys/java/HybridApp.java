package ua.kpi.comsys.java;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import ua.kpi.comsys.polyglot.java.JavaServerLogRepository;
import ua.kpi.comsys.polyglot.java.LogAnalysisReport;
import ua.kpi.comsys.polyglot.kotlin.RepositoryExtensionsKt;
import ua.kpi.comsys.polyglot.kotlin.ServerTelemetryProcessor;

/**
 * Java-клієнт, що демонструє двосторонню інтероперабельність Java 25 та Kotlin.
 */
public class HybridApp {

    public static void main(String[] args) {
        System.out.println("=== Java 25 - Kotlin Polyglot Interop Application ===");

        // 1. Java-репозиторій
        var repo = new JavaServerLogRepository();

        // 2. Kotlin extension-функція викликається як статичний метод класу *Kt
        String badge = RepositoryExtensionsKt.clusterBadge(repo);
        System.out.println("Extension Result: " + badge);
        System.out.println("Known servers: " + RepositoryExtensionsKt.serverCount(repo));

        // 3. Kotlin-сервіс: фабрика @JvmStatic, без звернення до .Companion
        try (var service = ServerTelemetryProcessor.create(repo)) {
            // 4. Асинхронний фасад з аргументами за замовчуванням (@JvmOverloads): чанки 0..5
            CompletableFuture<LogAnalysisReport> future = service.analyzeLogsAsync("srv-eu-01");
            var result = future.join();
            System.out.println("Processed result; " + result);

            // Явний діапазон чанків - інше перевантаження того самого методу
            System.out.println("Chunks 1..2;     " + service.analyzeLogsAsync("srv-us-01", 1, 2).join());

            // Checked-виняток з Kotlin (@Throws) обробляється звичайним catch
            service.analyzeLogsAsync("srv-unknown");
        } catch (IOException e) {
            System.out.println("Expected IOException: " + e.getMessage());
        }
    }
}
