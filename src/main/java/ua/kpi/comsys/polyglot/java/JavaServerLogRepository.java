package ua.kpi.comsys.polyglot.java;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;

/**
 * Блокуючий репозиторій "сирих" логів серверів кластера.
 *
 * <p>Кожне звернення імітує мережеве/дискове I/O затримкою 150-250 мс.
 * Для невідомого сервера або чанка повертається {@code null}.
 */
public class JavaServerLogRepository {

    public static final String CLUSTER_REGION = "EU-WEST-COMSYS";
    public static final long DEFAULT_MIN_DELAY_MS = 150;
    public static final long DEFAULT_MAX_DELAY_MS = 250;

    /** Кількість чанків, що зберігаються для кожного стандартного сервера (індекси 0..4). */
    public static final int CHUNKS_PER_SERVER = 5;

    private static final String[] LEVELS = {"INFO", "INFO", "INFO", "DEBUG", "WARN", "ERROR"};
    private static final String[] MESSAGES = {
        "request handled in 12ms",
        "cache miss for session",
        "connection pool exhausted",
        "disk usage above threshold",
        "retrying upstream call",
        "health check passed",
    };

    private final Map<String, List<String>> chunksByServer;
    private final long minDelayMs;
    private final long maxDelayMs;

    /** Репозиторій зі стандартними серверами srv-eu-01, srv-eu-02, srv-us-01. */
    public JavaServerLogRepository() {
        this(generateDefaultLogs(), DEFAULT_MIN_DELAY_MS, DEFAULT_MAX_DELAY_MS);
    }

    /**
     * @param chunksByServer чанки логів для кожного сервера (індекс у списку = індекс чанка)
     * @param minDelayMs     мінімальна імітована затримка
     * @param maxDelayMs     максимальна імітована затримка
     */
    public JavaServerLogRepository(Map<String, List<String>> chunksByServer, long minDelayMs, long maxDelayMs) {
        if (minDelayMs < 0 || maxDelayMs < minDelayMs) {
            throw new IllegalArgumentException("Invalid delay range");
        }
        Map<String, List<String>> copy = new LinkedHashMap<>();
        chunksByServer.forEach((server, chunks) -> copy.put(server, List.copyOf(chunks)));
        this.chunksByServer = Map.copyOf(copy);
        this.minDelayMs = minDelayMs;
        this.maxDelayMs = maxDelayMs;
    }

    /**
     * Повертає сирий текст чанка логів.
     *
     * @return текст чанка або {@code null}, якщо сервер чи чанк невідомі
     */
    public @Nullable String fetchLogChunk(String serverId, int chunkIndex) {
        simulateIoDelay();
        List<String> chunks = chunksByServer.get(serverId);
        if (chunks == null || chunkIndex < 0 || chunkIndex >= chunks.size()) {
            return null;
        }
        return chunks.get(chunkIndex);
    }

    public String getClusterRegion() {
        return CLUSTER_REGION;
    }

    /** Чи обслуговує кластер такий сервер (без затримки - дані з локального реєстру). */
    public boolean isKnownServer(String serverId) {
        return chunksByServer.containsKey(serverId);
    }

    public Set<String> knownServers() {
        return chunksByServer.keySet();
    }

    private void simulateIoDelay() {
        long delay = minDelayMs == maxDelayMs
                ? minDelayMs
                : ThreadLocalRandom.current().nextLong(minDelayMs, maxDelayMs + 1);
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading log chunk", e);
        }
    }

    /** Детерміновано генерує логи (seed залежить від сервера), щоб результати були відтворюваними. */
    private static Map<String, List<String>> generateDefaultLogs() {
        Map<String, List<String>> logs = new LinkedHashMap<>();
        for (String server : List.of("srv-eu-01", "srv-eu-02", "srv-us-01")) {
            Random random = new Random(server.hashCode());
            List<String> chunks = new ArrayList<>();
            for (int chunk = 0; chunk < CHUNKS_PER_SERVER; chunk++) {
                StringBuilder text = new StringBuilder();
                for (int line = 0; line < 20; line++) {
                    text.append(String.format("2026-12-01T10:%02d:%02dZ %s [%s] %s%n",
                            chunk * 10 + line / 6, (line * 7) % 60,
                            LEVELS[random.nextInt(LEVELS.length)], server,
                            MESSAGES[random.nextInt(MESSAGES.length)]));
                }
                chunks.add(text.toString());
            }
            logs.put(server, chunks);
        }
        return logs;
    }
}
