package dev.anya.lootrecipe.core;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** One resource generation at a time for one server; no queued surprise reload. */
public final class ReloadGate {
    private final AtomicBoolean active=new AtomicBoolean();

    public boolean active(){return active.get();}

    public CompletableFuture<Void> run(Supplier<CompletableFuture<Void>> operation){
        if(!active.compareAndSet(false,true))return CompletableFuture.failedFuture(
                new IllegalStateException("Server resources are already reloading; wait for completion before retrying."));
        CompletableFuture<Void> result=new CompletableFuture<>();
        try{
            CompletableFuture<Void> nativeReload=Objects.requireNonNull(operation.get());
            // The caller may cancel its result without cancelling the native reload.
            // Keep the gate until that actual operation has finished either way.
            nativeReload.whenComplete((unused,failure)->{
                active.set(false);
                if(failure==null)result.complete(null);else result.completeExceptionally(failure);
            });
        }catch(RuntimeException|Error failure){active.set(false);throw failure;}
        return result;
    }
}
