package dev.anya.lootrecipe.gametest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Hard wall-clock boundary for this disposable, packaged hosted fixture only. */
public final class GameTestWatchdog {
    private static final long BUDGET_SECONDS = 180L;
    private static final long BUDGET_NANOS = BUDGET_SECONDS * 1_000_000_000L;
    private static final int ARMED = 1;
    private static final int COMPLETED = 2;
    private static final int TIMED_OUT = 3;
    private static final AtomicInteger STATE = new AtomicInteger();
    private static volatile Thread watchdogThread;

    private GameTestWatchdog() {}

    /** Must be called only after the packaged runtime identity probe succeeds. */
    public static void startIfRequested(Path gameDirectory) {
        if (!"true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"))
                || !"server-gametest".equals(System.getProperty("loot_recipe_manager.runtimeKind"))
                || !Boolean.getBoolean("loot_recipe_manager.packagedVerification")
                || !Boolean.getBoolean("loot_recipe_manager.gameTestPacing")) return;

        final Path directory;
        try {
            directory = gameDirectory.toRealPath();
            if (directory.getFileName() == null || !directory.getFileName().toString().equals("run-gametest")
                    || !Files.isRegularFile(directory.resolve("runtime-identity.json"))) {
                throw new IllegalStateException("Hosted watchdog requires the verified disposable run-gametest directory");
            }
            Files.deleteIfExists(directory.resolve("gametest-timeout.json"));
            Files.deleteIfExists(directory.resolve("gametest-thread-dump.txt"));
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot prepare disposable GameTest watchdog evidence", failure);
        }
        if (!STATE.compareAndSet(0, ARMED)) {
            throw new IllegalStateException("Disposable GameTest watchdog was already started");
        }
        long startedNanos = System.nanoTime();
        Thread thread = new Thread(() -> awaitDeadline(directory, startedNanos), "LootManager-hosted-gametest-watchdog");
        thread.setDaemon(true);
        watchdogThread = thread;
        thread.start();
    }

    /** Call after the engine's success marker, never just after scheduling it. */
    public static void scenarioCompleted() {
        if (STATE.compareAndSet(ARMED, COMPLETED)) {
            Thread thread = watchdogThread;
            if (thread != null) thread.interrupt();
        }
    }

    private static void awaitDeadline(Path directory, long startedNanos) {
        while (STATE.get() == ARMED) {
            long remaining = BUDGET_NANOS - (System.nanoTime() - startedNanos);
            if (remaining <= 0L) break;
            try {
                Thread.sleep(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
            } catch (InterruptedException ignored) {
                // Completion changes STATE before interrupting. An unrelated
                // interrupt cannot silently remove this hosted wall-time limit.
            }
        }
        if (!STATE.compareAndSet(ARMED, TIMED_OUT)) return;

        try {
            long elapsedMillis = (System.nanoTime() - startedNanos) / 1_000_000L;
            Map<Thread, StackTraceElement[]> captured = Thread.getAllStackTraces();
            var threads = new ArrayList<>(captured.entrySet());
            threads.sort(Comparator.<Map.Entry<Thread, StackTraceElement[]>, String>
                    comparing(entry -> entry.getKey().getName()).thenComparingLong(entry -> entry.getKey().threadId()));
            StringBuilder dump = new StringBuilder();
            for (var entry : threads) {
                Thread thread = entry.getKey();
                dump.append('"').append(thread.getName().replace("\r", "\\r").replace("\n", "\\n"))
                        .append("\" id=").append(thread.threadId()).append(" state=").append(thread.getState())
                        .append(" daemon=").append(thread.isDaemon()).append('\n');
                for (StackTraceElement frame : entry.getValue()) dump.append("    at ").append(frame).append('\n');
                dump.append('\n');
            }
            String report = "{\n"
                    + "  \"schemaVersion\": 1,\n"
                    + "  \"status\": \"failed\",\n"
                    + "  \"reason\": \"hosted_fixture_wall_clock_timeout\",\n"
                    + "  \"runtimeKind\": \"server-gametest\",\n"
                    + "  \"budgetSeconds\": " + BUDGET_SECONDS + ",\n"
                    + "  \"elapsedWallMillis\": " + elapsedMillis + ",\n"
                    + "  \"threadCount\": " + captured.size() + ",\n"
                    + "  \"threadDump\": \"gametest-thread-dump.txt\",\n"
                    + "  \"terminationExitCode\": 2\n"
                    + "}\n";
            System.err.println("LOOT_RECIPE_MANAGER_HOSTED_GAMETEST_TIMEOUT elapsedMillis=" + elapsedMillis);
            System.err.print(report);
            System.err.print(dump);
            System.err.flush();
            writeDiagnostic(directory.resolve("gametest-timeout.json"), report);
            writeDiagnostic(directory.resolve("gametest-thread-dump.txt"), dump.toString());
        } catch (Throwable diagnosticFailure) {
            // Print only the failure type, never environment variables or profile data.
            System.err.println("LOOT_RECIPE_MANAGER_WATCHDOG_DIAGNOSTIC_ERROR "
                    + diagnosticFailure.getClass().getName());
            System.err.flush();
        } finally {
            // Shutdown hooks may themselves be stuck. All guards above restrict
            // this hard stop to the explicit disposable packaged hosted fixture.
            Runtime.getRuntime().halt(2);
        }
    }

    private static void writeDiagnostic(Path file, String content) {
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException failure) {
            System.err.println("LOOT_RECIPE_MANAGER_WATCHDOG_WRITE_ERROR " + file.getFileName()
                    + " " + failure.getClass().getName());
            System.err.flush();
        }
    }
}
