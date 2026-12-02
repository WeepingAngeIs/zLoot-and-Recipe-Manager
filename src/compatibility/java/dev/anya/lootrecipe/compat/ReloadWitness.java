package dev.anya.lootrecipe.compat;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-only observation of real MinecraftServer reload calls; no return value is replaced. */
public final class ReloadWitness {
    public static final AtomicInteger STARTED=new AtomicInteger();
    public static final AtomicInteger ACTIVE=new AtomicInteger();
    public static final AtomicInteger FINISHED=new AtomicInteger();
    public static volatile CompletableFuture<Void> LAST;
    private ReloadWitness(){}
    public static void starting(){if(CompatFiles.KIND.equals("server")){STARTED.incrementAndGet();ACTIVE.incrementAndGet();}}
    public static void returned(CompletableFuture<Void> f){if(CompatFiles.KIND.equals("server")){LAST=f;f.whenComplete((v,e)->{ACTIVE.decrementAndGet();FINISHED.incrementAndGet();});}}
}
