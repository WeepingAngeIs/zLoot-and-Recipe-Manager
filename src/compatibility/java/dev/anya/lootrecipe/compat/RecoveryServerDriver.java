package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Abrupt stop of this disposable server only, during a real client-triggered restore. */
public final class RecoveryServerDriver {
    private MinecraftServer server;
    private boolean ready,insideTick,completed,restored;
    private volatile boolean armed,held,expired;
    private volatile long heldAt;
    private final AtomicBoolean assigned=new AtomicBoolean(),halted=new AtomicBoolean();
    private final CompletableFuture<Void> gate=new CompletableFuture<>();
    private final JsonArray checks=new JsonArray(),observations=new JsonArray();
    private final Map<String,String> inventories=new TreeMap<>();
    private final Set<String> processed=new HashSet<>();
    private JsonObject startup,disabledCheckpoint;
    private int ticks;
    private final long began=System.nanoTime();
    private final ScheduledExecutorService watcher=Executors.newSingleThreadScheduledExecutor(task->{
        Thread t=new Thread(task,"LRM disposable recovery boundary");t.setDaemon(true);return t;
    });
    public RecoveryServerDriver(){
        require(KIND.equals("server")&&Set.of("recovery-interrupt","recovery-restart").contains(PHASE),"Wrong recovery phase");
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::listener);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            watcher.shutdownNow();
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-"+PHASE+".json",d);}
            catch(Exception failure){System.err.println("LRM_RECOVERY_STOP_REPORT_FAILED "+failure);}
        });
        watcher.scheduleAtFixedRate(this::watchBoundary,50,50,TimeUnit.MILLISECONDS);
    }
    private Path directory(){return FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager");}
    private JsonObject object(Path p)throws Exception{
        require(Files.isRegularFile(p)&&!Files.isSymbolicLink(p)&&Files.size(p)<2_097_152,"Invalid generated fixture document");
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }
    private void check(boolean ok,String message){require(ok,message);checks.add(message);}
    private String inventory(ServerPlayer p)throws Exception{
        return hash(p.getInventory().save(new ListTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private void login(PlayerEvent.PlayerLoggedInEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        try{
            require(p.getGameProfile().getName().equals("LRMCompatAdmin"),"Unexpected synthetic profile");
            server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));
            server.getCommands().sendCommands(p);
            String digest=inventory(p);inventories.put(p.getGameProfile().getName(),digest);
            if(PHASE.equals("recovery-restart")){
                String old=read("disabled-checkpoint.json").getAsJsonObject("inventories").get("LRMCompatAdmin").getAsString();
                check(old.equals(digest),"Inventory unchanged after abrupt server stop and fresh process");
            }
        }catch(Exception failure){fail(failure);}
    }
    private void inventories()throws Exception{
        for(ServerPlayer p:server.getPlayerList().getPlayers())
            check(inventories.get(p.getGameProfile().getName()).equals(inventory(p)),"Synthetic inventory remains unchanged");
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null||insideTick)return;
        insideTick=true;
        try{
            if(Files.exists(path("stop-server-"+PHASE+".json"))){
                gate.completeExceptionally(new IllegalStateException("Fixture cleanup"));server.halt(false);return;
            }
            if(completed)return;
            require(System.nanoTime()-began<900_000_000_000L,"Recovery fixture exceeded fifteen minutes");
            if(!ready){
                if(++ticks<20)return;
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,server);
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
                server.overworld().setDayTime(6000);server.overworld().setWeatherParameters(6000,0,false,false);
                startup=snapshot(PHASE.equals("recovery-restart"));
                if(PHASE.equals("recovery-restart"))verifyRecovery(startup);
                ready=true;JsonObject d=metadata();d.addProperty("ready",true);d.add("startup",startup);write("server-ready-"+PHASE+".json",d);
                report(null);
            }
            try(var files=Files.list(ROOT)){
                for(Path p:files.filter(x->x.getFileName().toString().startsWith("request-"+PHASE+"-")&&x.toString().endsWith(".json")).sorted().toList()){
                    if(processed.add(p.getFileName().toString()))handle(read(p.getFileName().toString()));
                }
            }
        }catch(Exception failure){fail(failure);}finally{insideTick=false;}
    }
    private void handle(JsonObject command)throws Exception{
        String id=command.get("id").getAsString(),op=command.get("operation").getAsString();
        JsonObject reply=metadata();reply.addProperty("ok",true);
        inventories();
        switch(op){
            case "recovery_verify_disabled" -> {
                require(PHASE.equals("recovery-interrupt"),"Wrong checkpoint phase");
                JsonObject state=snapshot(true);
                compareUnrelated(startup,state);
                disabledCheckpoint=state.deepCopy();disabledCheckpoint.add("inventories",GSON.toJsonTree(inventories));
                write("disabled-checkpoint.json",disabledCheckpoint);observations.add(state);reply.add("state",state);
            }
            case "recovery_arm" -> {
                require(PHASE.equals("recovery-interrupt")&&disabledCheckpoint!=null&&!armed,"Interruption was not prepared");
                snapshot(true);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"save-all flush");
                armed=true;reply.addProperty("armed",true);
            }
            case "recovery_verify_recovered" -> {
                require(PHASE.equals("recovery-restart"),"Wrong recovered phase");
                JsonObject state=snapshot(true);verifyRecovery(state);observations.add(state);reply.add("state",state);
            }
            case "recovery_verify_restored" -> {
                require(PHASE.equals("recovery-restart"),"Wrong restoration phase");
                JsonObject state=snapshot(false);compareUnrelated(startup,state);
                JsonObject original=read("server-recovery-interrupt.json").getAsJsonObject("startup");
                check(state.getAsJsonObject("actualLoot").equals(original.getAsJsonObject("actualLoot")),"Reviewed retry restores original actual loot after recovery");
                restored=true;observations.add(state);reply.add("state",state);
            }
            case "recovery_finish" -> {
                require(PHASE.equals("recovery-restart")&&restored,"Recovery and restoration retry not completed");
                snapshot(false);completed=true;report(null);
            }
            default -> throw new IllegalArgumentException("Unknown recovery operation");
        }
        write("response-"+id+".json",reply);report(null);
    }
    private void listener(AddReloadListenerEvent event){
        if(!PHASE.equals("recovery-interrupt")||!armed||!assigned.compareAndSet(false,true))return;
        event.addListener(new PreparableReloadListener(){
            @Override public CompletableFuture<Void> reload(PreparationBarrier barrier,
                    net.minecraft.server.packs.resources.ResourceManager resources,
                    net.minecraft.util.profiling.ProfilerFiller preparationProfiler,
                    net.minecraft.util.profiling.ProfilerFiller reloadProfiler,
                    java.util.concurrent.Executor preparationExecutor,java.util.concurrent.Executor reloadExecutor){
                return barrier.wait(Boolean.TRUE).thenCompose(ignored->{
                    try{
                        // Only file inspection here: Minecraft object reads stay on the server thread.
                        JsonObject journal=object(directory().resolve("pending.json"));
                        JsonObject candidate=object(directory().resolve("rules.json"));
                        JsonArray previous=journal.getAsJsonObject("previous").getAsJsonArray("rules");
                        require(journal.get("phase").getAsString().equals("prepared"),"Journal is not prepared");
                        require(previous.size()==1&&candidate.getAsJsonArray("rules").isEmpty(),"Expected a selective disable followed by a reviewed restoration");
                        Rule rule=Rule.fromJson(previous.get(0).getAsJsonObject());
                        require(rule.domain().equals("loot_table")&&rule.source().equals(TABLE)&&rule.path().equals(ENTRY)&&rule.action().equals("disable"),"Unexpected previous rule");
                        require(RuleEngine.hash(journal.get("previous")).equals(journal.get("previousHash").getAsString())
                                &&RuleEngine.hash(candidate).equals(journal.get("candidateHash").getAsString()),"Journal/candidate hashes disagree");
                        String backup=journal.get("backupId").getAsString();
                        require(backup.matches("[0-9a-f-]{36}"),"Unexpected generated backup id");
                        String backupSha=hash(Files.readAllBytes(directory().resolve("backups").resolve(backup+".json")));
                        require(backupSha.equals(disabledCheckpoint.get("diskRulesSha256").getAsString()),"Backup does not preserve prior selectively disabled state");
                        JsonObject d=metadata();d.addProperty("preparedBoundaryVerified",true);d.addProperty("journalPhase","prepared");
                        d.addProperty("backupId",backup);d.addProperty("backupSha256",backupSha);
                        d.addProperty("previousHash",journal.get("previousHash").getAsString());d.addProperty("candidateHash",journal.get("candidateHash").getAsString());
                        d.addProperty("pendingSha256",hash(Files.readAllBytes(directory().resolve("pending.json"))));
                        d.addProperty("candidateDiskSha256",hash(Files.readAllBytes(directory().resolve("rules.json"))));
                        d.addProperty("candidateRuleCount",0);d.addProperty("previousRuleCount",1);
                        d.addProperty("method","Fixture-only bounded preparation listener holds the real client-triggered restoration before commit; no rule file is fabricated");
                        write("prepared-boundary.json",d);heldAt=System.nanoTime();held=true;return gate;
                    }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
                });
            }
        });
    }
    private void watchBoundary(){
        if(!held||expired||halted.get())return;
        try{
            if(System.nanoTime()-heldAt>25_000_000_000L){
                expired=true;JsonObject d=metadata();d.addProperty("timedOut",true);write("recovery-hold-timeout.json",d);
                gate.completeExceptionally(new IllegalStateException("Fixture interruption hold timed out"));return;
            }
            if(!Files.exists(path("force-fixture-halt.json")))return;
            JsonObject request=read("force-fixture-halt.json"),client=read("interruption-ready.json");
            require(request.get("runId").getAsString().equals(System.getenv("GITHUB_RUN_ID"))
                    &&request.get("sourceCommit").getAsString().equals(System.getenv("GITHUB_SHA")),"Wrong halt request");
            require(client.get("originalCaptureComplete").getAsBoolean()&&client.get("successReported").getAsBoolean()==false,"Client observation missing before interruption");
            JsonObject before=read("prepared-boundary.json");
            require(before.get("pendingSha256").getAsString().equals(hash(Files.readAllBytes(directory().resolve("pending.json"))))
                    &&before.get("candidateDiskSha256").getAsString().equals(hash(Files.readAllBytes(directory().resolve("rules.json")))),"Prepared state changed before halt");
            if(!halted.compareAndSet(false,true))return;
            JsonObject d=metadata();d.addProperty("intentionalAbnormalExit",true);d.addProperty("exitCode",73);
            d.addProperty("normalShutdownRequested",false);d.addProperty("pendingFutureIncomplete",!gate.isDone());
            d.addProperty("fixtureHoldTimedOut",false);d.addProperty("originalCaptureComplete",true);
            write("forced-halt.json",d);
            Runtime.getRuntime().halt(73);
        }catch(Exception failure){
            expired=true;gate.completeExceptionally(failure);
            try{JsonObject d=metadata();d.addProperty("failure",failure.toString());write("recovery-boundary-failure.json",d);}catch(Exception ignored){}
        }
    }
    private void verifyRecovery(JsonObject state)throws Exception{
        JsonObject before=read("disabled-checkpoint.json"),boundary=read("prepared-boundary.json");
        check(state.get("diskRulesSha256").equals(before.get("diskRulesSha256")),"Startup recovery restores byte-identical selectively disabled rules");
        check(state.get("rulesHash").equals(before.get("rulesHash")),"Startup recovery restores previous rule semantics");
        check(!Files.exists(directory().resolve("pending.json")),"Startup recovery removes the prepared journal");
        check(hash(Files.readAllBytes(directory().resolve("backups").resolve(boundary.get("backupId").getAsString()+".json")))
                .equals(boundary.get("backupSha256").getAsString()),"Original non-empty backup remains unchanged");
        compareUnrelated(before,state);
        JsonObject recovered=null;
        for(String line:Files.readAllLines(directory().resolve("audit.jsonl"))){
            JsonObject e=JsonParser.parseString(line).getAsJsonObject();
            if(e.get("event").getAsString().equals("rollback")&&e.get("actor").getAsString().equals("startup-recovery")
                    &&e.get("transaction").getAsString().equals(boundary.get("backupId").getAsString())){
                recovered=new JsonObject();for(String key:List.of("event","actor","transaction"))recovered.add(key,e.get(key));
            }
        }
        check(recovered!=null,"Audit records actual startup recovery of the interrupted transaction");
        state.add("recoveryAudit",recovered);
    }
    private void compareUnrelated(JsonObject old,JsonObject next){
        check(old.get("recipes").equals(next.get("recipes")),"Both unrelated recipes retain exact loaded results and original hashes");
        check(old.get("unrelatedLootCodecHash").equals(next.get("unrelatedLootCodecHash")),"Unrelated table codec unchanged");
        check(old.get("siblingEntryHash").equals(next.get("siblingEntryHash")),"Same-pool sibling entry unchanged");
        check(old.getAsJsonObject("actualLoot").get("unrelated").equals(next.getAsJsonObject("actualLoot").get("unrelated")),"Unrelated actual loot unchanged");
    }
    private JsonObject snapshot(boolean disabled)throws Exception{
        var service=ManagerService.get();var rules=service.rules();JsonObject d=metadata();
        check(rules.size()==(disabled?1:0),"Expected exact selective rule count");
        if(disabled){
            Rule r=rules.getFirst();
            check(r.domain().equals("loot_table")&&r.source().equals(TABLE)&&r.path().equals(ENTRY)&&r.action().equals("disable"),"Only selected table/pool/entry is disabled");
        }
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        JsonObject loaded=LootTable.DIRECT_CODEC.encodeStart(ops,table(TABLE)).getOrThrow().getAsJsonObject();
        var entries=loaded.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries");
        var first=entries.get(0).getAsJsonObject();
        int weight=first.has("weight")?first.get("weight").getAsInt():1;
        check(weight==(disabled?0:3),"Actual loaded selected entry has expected weight");
        if(disabled)check(!first.has("quality")||first.get("quality").getAsInt()==0,"Positive luck cannot revive disabled entry");
        d.addProperty("siblingEntryHash",RuleEngine.hash(entries.get(1)));
        d.addProperty("unrelatedLootCodecHash",RuleEngine.hash(LootTable.DIRECT_CODEC.encodeStart(ops,table(ID+":unrelated")).getOrThrow()));
        JsonObject actual=new JsonObject();var selected=loot(TABLE);var unrelated=loot(ID+":unrelated");
        if(disabled)check(selected.equals(Map.of("minecraft:emerald",192)),"Actual selected loot yields only preserved sibling, with no removed item");
        else check(selected.values().stream().mapToInt(Integer::intValue).sum()==192&&selected.keySet().equals(Set.of("minecraft:diamond","minecraft:emerald")),"Original selected loot is available");
        check(unrelated.equals(Map.of("minecraft:diamond",64)),"Other source of the same item remains available");
        actual.add("selected",GSON.toJsonTree(selected));actual.add("unrelated",GSON.toJsonTree(unrelated));d.add("actualLoot",actual);
        JsonArray recipes=new JsonArray();recipes.add(craft(Items.ECHO_SHARD,Items.DIAMOND,1,RECIPE));
        recipes.add(craft(Items.IRON_INGOT,Items.IRON_NUGGET,9,null));d.add("recipes",recipes);
        var lock=ManagerService.class.getDeclaredField("lockedReason");lock.setAccessible(true);
        check(((String)lock.get(service)).isBlank()&&!service.busy(),"Editor is unlocked after settled operation");
        check(!Files.exists(directory().resolve("pending.json")),"No pending journal remains in settled state");
        inventories();d.addProperty("selectedWeight",weight);d.addProperty("ruleCount",rules.size());
        d.addProperty("rulesHash",RuleEngine.hash(GSON.toJsonTree(rules)));
        d.addProperty("diskRulesSha256",Files.exists(directory().resolve("rules.json"))?hash(Files.readAllBytes(directory().resolve("rules.json"))):"absent");
        d.addProperty("serverRevision",service.version());d.addProperty("consistent",true);
        return d;
    }
    private JsonObject craft(Item ingredient,Item expected,int count,String id){
        var input=CraftingInput.of(1,1,List.of(new ItemStack(ingredient)));
        var found=server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,server.overworld());
        check(found.isPresent(),"Unrelated actual crafting recipe remains loaded");
        var holder=found.orElseThrow();var result=holder.value().assemble(input,server.registryAccess());
        check(result.is(expected)&&result.getCount()==count,"Unrelated actual crafting output/count unchanged");
        if(id!=null)check(holder.id().equals(ResourceLocation.parse(id)),"Original fixture recipe identity preserved");
        else check(holder.id().getNamespace().equals("minecraft"),"Second unaffected recipe is vanilla");
        JsonObject d=new JsonObject();d.addProperty("id",holder.id().toString());
        d.addProperty("output",BuiltInRegistries.ITEM.getKey(result.getItem()).toString());d.addProperty("count",count);
        d.addProperty("originalHash",RuleEngine.hash(ManagerService.get().catalog().original("recipe",holder.id().toString())));
        return d;
    }
    private LootTable table(String id){return server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));}
    private Map<String,Integer> loot(String id){
        var params=new LootParams.Builder(server.overworld()).withParameter(LootContextParams.ORIGIN,Vec3.ZERO).create(LootContextParamSets.CHEST);
        Map<String,Integer> out=new TreeMap<>();
        for(int i=1;i<=64;i++){
            long seed=i+0x9e3779b97f4a7c15L;seed=(seed^(seed>>>30))*0xbf58476d1ce4e5b9L;seed=(seed^(seed>>>27))*0x94d049bb133111ebL;seed^=seed>>>31;
            for(ItemStack stack:table(id).getRandomItems(params,seed))out.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getCount(),Integer::sum);
        }
        return out;
    }
    private void report(Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",completed&&failure==null);d.addProperty("complete",completed&&failure==null);
        d.add("checks",checks);d.add("startup",startup);d.add("observations",observations);d.add("inventories",GSON.toJsonTree(inventories));
        d.addProperty("fixtureScope","Only original public compatibility inputs; no private data or production rule-file fabrication");
        d.addProperty("lootSampling","64 fixed mixed seeds; actual counts, not odds estimates");
        if(failure!=null)d.addProperty("failure",failure.toString());write("server-"+PHASE+".json",d);
    }
    private void fail(Throwable failure){
        if(completed)return;completed=true;gate.completeExceptionally(failure);
        System.err.println("LRM_RECOVERY_FIXTURE_FAILURE "+failure);
        try{report(failure);}catch(Exception ignored){}
    }
}
