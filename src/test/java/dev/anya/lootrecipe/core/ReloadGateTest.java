package dev.anya.lootrecipe.core;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReloadGateTest {
    @Test void competingReloadCannotRunUntilActualGenerationCompletes(){
        ReloadGate gate=new ReloadGate();CompletableFuture<Void> nativeReload=new CompletableFuture<>();
        CompletableFuture<Void> first=gate.run(()->nativeReload);
        AtomicBoolean competingRan=new AtomicBoolean();
        CompletableFuture<Void> second=gate.run(()->{competingRan.set(true);return CompletableFuture.completedFuture(null);});
        assertTrue(gate.active());assertFalse(competingRan.get());assertThrows(CompletionException.class,second::join);
        nativeReload.complete(null);first.join();assertFalse(gate.active());
        gate.run(()->{competingRan.set(true);return CompletableFuture.completedFuture(null);}).join();
        assertTrue(competingRan.get());assertFalse(gate.active());
    }
    @Test void nestedCallDuringNativeTaskPumpingIsRejected(){
        ReloadGate gate=new ReloadGate();AtomicBoolean nestedRan=new AtomicBoolean();
        gate.run(()->{
            assertTrue(gate.active());
            assertThrows(CompletionException.class,()->gate.run(()->{
                nestedRan.set(true);return CompletableFuture.completedFuture(null);
            }).join());
            return CompletableFuture.completedFuture(null);
        }).join();
        assertFalse(nestedRan.get());assertFalse(gate.active());
    }
    @Test void bothFailurePathsReleaseTheGateAndPreserveTheFailure(){
        ReloadGate gate=new ReloadGate();IllegalStateException failure=new IllegalStateException("fixture failure");
        assertSame(failure,assertThrows(IllegalStateException.class,()->gate.run(()->{throw failure;})));
        assertFalse(gate.active());
        CompletableFuture<Void> nativeReload=new CompletableFuture<>();CompletableFuture<Void> result=gate.run(()->nativeReload);
        nativeReload.completeExceptionally(failure);
        assertSame(failure,assertThrows(CompletionException.class,result::join).getCause());assertFalse(gate.active());
        gate.run(()->CompletableFuture.completedFuture(null)).join();
    }
    @Test void cancellingAnObserversFutureDoesNotUnlockAnUnfinishedReload(){
        ReloadGate gate=new ReloadGate();CompletableFuture<Void> nativeReload=new CompletableFuture<>();
        CompletableFuture<Void> result=gate.run(()->nativeReload);assertTrue(result.cancel(false));
        assertTrue(gate.active());assertFalse(nativeReload.isDone());
        assertThrows(CompletionException.class,()->gate.run(()->CompletableFuture.completedFuture(null)).join());
        nativeReload.complete(null);assertFalse(gate.active());
        gate.run(()->CompletableFuture.completedFuture(null)).join();
    }
    @Test void separateServerInstancesDoNotShareTheGate(){
        ReloadGate first=new ReloadGate(),second=new ReloadGate();CompletableFuture<Void> pending=new CompletableFuture<>();
        first.run(()->pending);second.run(()->CompletableFuture.completedFuture(null)).join();
        assertTrue(first.active());assertFalse(second.active());pending.complete(null);assertFalse(first.active());
    }
}
