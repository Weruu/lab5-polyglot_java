package ua.kpi.comsys.polyglot.java;

import java.util.Objects;

/**
 * Запит на аналіз діапазону чанків логів сервера (включно з обома межами).
 *
 * @param serverId   ідентифікатор сервера
 * @param startChunk індекс першого чанка, {@code >= 0}
 * @param endChunk   індекс останнього чанка, {@code >= startChunk}
 */
public record LogChunkRequest(String serverId, int startChunk, int endChunk) {

    public LogChunkRequest {
        Objects.requireNonNull(serverId, "Server ID required");
        if (startChunk < 0 || endChunk < startChunk) {
            throw new IllegalArgumentException("Invalid chunk boundaries");
        }
    }
}
