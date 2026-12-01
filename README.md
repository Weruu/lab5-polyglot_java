# Лабораторна робота №5 — Kotlin модуль та асинхронний ABI-інтероп

**Дисципліна:** Технології розробки на платформі Java  
**Університет:** КПІ ім. Ігоря Сікорського  
**Студент:** Мальцева Софія, група ІП-41

## Опис проєкту

Двошаровий мультимовний модуль **Java 25 + Kotlin**: аналітика розподілених логів вузлів кластера.

| Шар | Мова | Що робить |
|---|---|---|
| `ua.kpi.comsys.polyglot.java` | Java | record-моделі `LogChunkRequest`, `LogAnalysisReport` та блокуючий `JavaServerLogRepository` (затримка 150–250 мс, для невідомих даних повертає `null`) |
| `ua.kpi.comsys.polyglot.kotlin` | Kotlin | `ServerTelemetryProcessor` паралельно читає чанки логів корутинами на віртуальних потоках і рахує записи `ERROR` / `WARN`; extension-функції для Java-репозиторію |
| `ua.kpi.comsys.java` | Java | клієнт `HybridApp`, який викликає Kotlin-код через Java-friendly ABI |

### Null-safety на межі мов (JSpecify)

- Пакети Java позначено `@NullMarked` (`package-info.java`): усі типи за замовчуванням non-null.
- `JavaServerLogRepository.fetchLogChunk` повертає `@Nullable String`, тому Kotlin бачить тип `String?`.
- Kotlin обробляє `null` оператором Елвіса: `repository.fetchLogChunk(id, index) ?: ""`.
- Компілятору Kotlin передано `-Xjspecify-annotations=strict`. Якщо прибрати `?: ""`, збірка падає з помилкою  
  `Initializer type mismatch: expected 'String', actual 'String?'`.

### Корутини на віртуальних потоках

```kotlin
private val LoomDispatcher = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()

suspend fun analyzeServerLogs(request: LogChunkRequest) = coroutineScope {
    (request.startChunk()..request.endChunk())
        .map { index -> async(LoomDispatcher) { /* читання та підрахунок чанка */ } }
        .awaitAll()
    // ...
}
```

Кожен чанк читається у власній корутині на окремому віртуальному потоці, тож блокуючий `Thread.sleep`
у Java-репозиторії не займає потоки ОС. 6 чанків по 150–250 мс обробляються за ~250 мс, а не за ~1.2 с.

### Java-friendly ABI

| Засіб | Навіщо | Як виглядає з Java |
|---|---|---|
| `@JvmOverloads` на `analyzeLogsAsync(serverId, startChunk = 0, endChunk = 5)` | значення за замовчуванням | `analyzeLogsAsync("srv-eu-01")`, `(..., 1)`, `(..., 1, 2)` |
| `@Throws(IOException::class)` | checked-виняток у сигнатурі байткоду | `try { ... } catch (IOException e)` |
| `@JvmStatic` у `companion object` | фабрика без `.Companion` | `ServerTelemetryProcessor.create(repo)` |
| extension-функція у `RepositoryExtensions.kt` | розширення Java-класу | `RepositoryExtensionsKt.clusterBadge(repo)` |
| `@JvmName` на геттері extension-властивості | зручне ім'я методу | `RepositoryExtensionsKt.serverCount(repo)` замість `getServerCount` |

Фасад повертає `CompletableFuture<LogAnalysisReport>` (міст `kotlinx.coroutines.future.future`).
Невідомий сервер → `IOException`, некоректні межі чанків → `IllegalArgumentException`.
Сервіс володіє диспатчером, тому реалізує `AutoCloseable`.

## Розрахунок варіанта

`V = N mod 3`, де `N = 13`.

`V = 13 mod 3 = 1` (13 = 3 · 4 + 1) → **Варіант 1: Аналітика розподілених логів та телеметрії вузлів**.

## Збірка Gradle

- плагіни `java`, `application`, `kotlin("jvm")` (через Version Catalog);
- JDK Toolchain 25 для Java та Kotlin, `jvmTarget = JVM_25`;
- залежності: `org.jspecify:jspecify`, `kotlinx-coroutines-core`, `kotlinx-coroutines-jdk8`;
- `mainClass = ua.kpi.comsys.java.HybridApp`.

Версії зібрано в `gradle/libs.versions.toml`.

## Запуск

Потрібно: **JDK 25**. Gradle встановлювати не потрібно — використовується Gradle Wrapper.

```bash
./gradlew test      # тести
./gradlew build     # повна збірка
./gradlew run       # запуск HybridApp
```

Windows (PowerShell):

```powershell
.\gradlew.bat test
.\gradlew.bat build
.\gradlew.bat run
```

Звіт про тести: `build/reports/tests/test/index.html`.

Приклад виводу `run`:

```
=== Java 25 - Kotlin Polyglot Interop Application ===
Extension Result: === CLUSTER: EU-WEST-COMSYS ===
Known servers: 3
Processed result; LogAnalysisReport[serverId=srv-eu-01, totalErrors=15, totalWarnings=17, durationMs=251]
Chunks 1..2;     LogAnalysisReport[serverId=srv-us-01, totalErrors=7, totalWarnings=6, durationMs=248]
Expected IOException: Server 'srv-unknown' is unreachable in cluster EU-WEST-COMSYS
```

## Тести

- `ServerTelemetryProcessorTest` (Kotlin): підрахунок `ERROR`/`WARN`, заміна `null`-чанків порожнім рядком,
  паралельність (10 чанків по 200 мс < 800 мс) і перевірка, що всі читання йдуть на віртуальних потоках,
  фасад із дефолтними аргументами, `IOException` та `IllegalArgumentException`.
- `JavaInteropTest` (Java): виклик extension-функцій через `RepositoryExtensionsKt`, фабрика `@JvmStatic`,
  усі перевантаження `@JvmOverloads`, checked `IOException`, валідація record, запуск `HybridApp`.
  Якщо прибрати ABI-анотації, цей клас не скомпілюється.

## Верифікація байткоду (javap)

```bash
./gradlew build
javap -v build/classes/kotlin/main/ua/kpi/comsys/polyglot/kotlin/*.class | grep "major version"
```

Результат для всіх класів: `major version: 69` (байткод Java 25).

## Структура

```
.
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/
│   ├── libs.versions.toml               # Version Catalog
│   └── wrapper/
├── gradlew, gradlew.bat
└── src/
    ├── main/java/ua/kpi/comsys/
    │   ├── polyglot/java/
    │   │   ├── package-info.java        # @NullMarked
    │   │   ├── LogChunkRequest.java
    │   │   ├── LogAnalysisReport.java
    │   │   └── JavaServerLogRepository.java
    │   └── java/
    │       ├── package-info.java
    │       └── HybridApp.java
    ├── main/kotlin/ua/kpi/comsys/polyglot/kotlin/
    │   ├── RepositoryExtensions.kt
    │   └── ServerTelemetryProcessor.kt
    ├── test/kotlin/ua/kpi/comsys/polyglot/kotlin/ServerTelemetryProcessorTest.kt
    └── test/java/ua/kpi/comsys/java/JavaInteropTest.java
```
