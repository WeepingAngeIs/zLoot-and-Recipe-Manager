package dev.anya.lootrecipe.gametest;

import java.util.concurrent.locks.LockSupport;

/** Monotonic 20 TPS cap for the explicitly enabled, disposable GameTest server. */
public final class GameTestPacing {
    public static final long TICK_PERIOD_NANOS = 50_000_000L;
    private static final boolean ENABLED = Boolean.getBoolean("loot_recipe_manager.gameTestPacing");
    private static long lastCompletionNanos;
    private static long waitCalls;
    private static long totalWaitNanos;

    private GameTestPacing() {}

    public static boolean enabled() { return ENABLED; }
    public static long waitCalls() { return waitCalls; }
    public static long totalWaitNanos() { return totalWaitNanos; }

    public static void awaitNextTick() {
        if (!ENABLED) return;
        long began = System.nanoTime();
        long deadline = (lastCompletionNanos == 0L ? began : lastCompletionNanos) + TICK_PERIOD_NANOS;
        long remaining;
        while ((remaining = deadline - System.nanoTime()) > 0L) {
            if (Thread.currentThread().isInterrupted()) return;
            LockSupport.parkNanos(GameTestPacing.class, remaining);
        }
        lastCompletionNanos = System.nanoTime();
        totalWaitNanos += Math.max(0L, lastCompletionNanos - began);
        waitCalls++;
    }
}
