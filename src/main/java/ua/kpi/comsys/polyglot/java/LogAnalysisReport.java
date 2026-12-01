package ua.kpi.comsys.polyglot.java;

/**
 * Результат аналізу логів сервера.
 *
 * @param serverId      ідентифікатор сервера
 * @param totalErrors   кількість записів рівня ERROR
 * @param totalWarnings кількість записів рівня WARN
 * @param durationMs    тривалість аналізу в мілісекундах
 */
public record LogAnalysisReport(String serverId, int totalErrors, int totalWarnings, long durationMs) {
}
