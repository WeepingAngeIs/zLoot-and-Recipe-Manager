package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import dev.anya.lootrecipe.net.ManagerNetwork;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.registries.Registries;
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

/** This fixture never changes manager rules directly. Edits arrive from real TCP clients. */
public final class DedicatedServerDriver {
    private volatile MinecraftServer server;
    private boolean ready;
    private int tick;
    private final long began=System.nanoTime();
    private final JsonArray checks=new JsonArray(), logins=new JsonArray(), cases=new JsonArray();
    private final Map<String,String> inventories=new TreeMap<>();
    private final Set<String> processed=new HashSet<>();
    private volatile ReloadCase currentCase;
    private final AtomicBoolean pumpQueued=new AtomicBoolean();
    private final ScheduledExecutorService automation=Executors.newSingleThreadScheduledExecutor(task->{
        Thread thread=new Thread(task,"LRM hosted fixture signals");thread.setDaemon(true);return thread;
    });
    private JsonObject startup;
    private boolean completed;
    private final JsonArray panelStates=new JsonArray();
    private int panelReloadStart=-1;
    private JsonObject panelBeforeReload;
    private static final class ReloadCase {
        final String id,order,beforeRules,beforeDisk;
        final int startCount;
        final CompletableFuture<Void> gate=new CompletableFuture<>();
        final AtomicBoolean assigned=new AtomicBoolean();
        volatile boolean held;
        boolean externalStarted,externalIssued,managerObserved,clientFinished,released;
        volatile boolean timedOut;
        long externalAt;
        int settledAt=-1;
        String replyId,clientMode;
        ReloadCase(String id,String order,String rules,String disk){
            this.id=id;this.order=order;beforeRules=rules;beforeDisk=disk;startCount=ReloadWitness.STARTED.get();
        }
    }
    public DedicatedServerDriver(){
        // A restarted server shares only this fixture's persisted rules/world. Old
        // control requests are historical evidence, not commands to replay.
        try(var files=Files.list(ROOT)){
            files.map(p->p.getFileName().toString()).filter(n->n.startsWith("request-")&&n.endsWith(".json")).forEach(processed::add);
        }catch(Exception failure){throw new IllegalStateException("Cannot identify prior fixture controls",failure);}
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::reloadListener);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            automation.shutdownNow();
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-"+PHASE+".json",d);}
            catch(Exception failure){System.err.println("LRM_COMPAT_STOP_REPORT_FAILED "+failure);}
        });
        // reloadResources can pump server tasks while waiting inside one tick.
        // File controls must therefore enqueue server tasks independently of ticks.
        // All Minecraft reads and changes still execute on the server thread.
        automation.scheduleAtFixedRate(()->{
            MinecraftServer target=server;
            if(target!=null&&pumpQueued.compareAndSet(false,true))target.execute(()->{
                pumpQueued.set(false);observeControls();
            });
        },50,50,TimeUnit.MILLISECONDS);
    }
    private void check(boolean value,String message){require(value,message);checks.add(message);}
    private void login(PlayerEvent.PlayerLoggedInEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        try{
            String name=p.getGameProfile().getName();
            require(Set.of("LRMCompatAdmin","LRMCompatBare").contains(name),"Unexpected player in disposable fixture");
            operator(p,name.equals("LRMCompatAdmin"));
            String inventory=inventory(p);
            String previous=inventories.putIfAbsent(name,inventory);
            if(previous!=null)check(previous.equals(inventory),"Inventory unchanged on normal reconnect: "+name);
            if(PHASE.equals("restart")&&name.equals("LRMCompatAdmin")){
                JsonObject before=read("server-first.json").getAsJsonObject("inventories");
                check(before.get(name).getAsString().equals(inventory),"Inventory persisted unchanged across server process restart");
            }
            JsonObject d=new JsonObject();d.addProperty("actor",name);d.addProperty("ordinal",logins.size()+1);
            d.addProperty("uuid",p.getUUID().toString());d.addProperty("operatorLevel2",p.hasPermissions(2));
            d.addProperty("hasManagerResponseChannel",p.connection.hasChannel(ManagerNetwork.Response.TYPE));
            d.addProperty("networkTransport","real dedicated-server connection over loopback TCP");
            logins.add(d);
            if(name.equals("LRMCompatBare"))check(!p.connection.hasChannel(ManagerNetwork.Response.TYPE),"No-addon client negotiated without the manager channel");
        }catch(Exception failure){fail(failure);}
    }
    private void operator(ServerPlayer p,boolean enabled){
        if(enabled)server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));
        else server.getPlayerList().deop(p.getGameProfile());
        server.getCommands().sendCommands(p);
    }
    private void reloadListener(AddReloadListenerEvent event){
        ReloadCase c=currentCase;
        if(c==null||!c.assigned.compareAndSet(false,true))return;
        event.addListener(new PreparableReloadListener(){
            @Override public CompletableFuture<Void> reload(PreparationBarrier barrier,
                    net.minecraft.server.packs.resources.ResourceManager resources,
                    net.minecraft.util.profiling.ProfilerFiller preparationProfiler,
                    net.minecraft.util.profiling.ProfilerFiller reloadProfiler,
                    java.util.concurrent.Executor preparationExecutor,java.util.concurrent.Executor reloadExecutor){
                return barrier.wait(Boolean.TRUE).thenCompose(ignored->{
                    try{
                        c.held=true;
                        JsonObject d=metadata();d.addProperty("case",c.id);d.addProperty("resourcePreparationComplete",true);
                        d.addProperty("scope","Fixture-only delayed reload listener; actual vanilla reload and production rule transforms");
                        write("reload-held-"+c.id+".json",d);
                    }catch(Exception e){return CompletableFuture.failedFuture(e);}
                    return c.gate;
                });
            }
        });
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null)return;
        if(completed)return;
        try{
            tick++;
            require(System.nanoTime()-began<1_200_000_000_000L,"Dedicated fixture exceeded twenty minutes");
            if(!ready){
                if(tick<20)return;
                ManagerService.get().catalog();
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,server);
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
                server.overworld().setDayTime(6000);
                server.overworld().setWeatherParameters(6000,0,false,false);
                startup=snapshot();
                if(PHASE.equals("first")||PHASE.equals("panel"))check(ManagerService.get().rules().isEmpty(),"Fresh generated fixture starts with no manager overrides");
                else{
                    JsonObject before=read("server-first.json").getAsJsonObject("finalState");
                    check(before.get("diskRulesSha256").getAsString().equals(startup.get("diskRulesSha256").getAsString()),"Rule file preserved byte-for-byte across full server JVM restart");
                    check(before.get("rulesHash").getAsString().equals(startup.get("rulesHash").getAsString()),"Persisted rule snapshot loaded by the new server JVM");
                    check(startup.get("consistent").getAsBoolean(),"Actual loaded loot and recipes match persisted rules immediately after restart");
                }
                ready=true;JsonObject d=metadata();d.add("startup",startup);d.addProperty("ready",true);
                write("server-ready-"+PHASE+".json",d);
            }
        }catch(Exception failure){fail(failure);}
    }
    private void observeControls(){
        if(server==null)return;
        if(Files.exists(path("stop-server-"+PHASE+".json"))){
            if(currentCase!=null)currentCase.gate.complete(null);
            server.halt(false);return;
        }
        if(!ready||completed)return;
        try{
            try(var stream=Files.list(ROOT)){
                for(Path p:stream.filter(x->x.getFileName().toString().startsWith("request-")&&x.toString().endsWith(".json")).sorted().toList()){
                    String name=p.getFileName().toString();if(!processed.add(name))continue;
                    handle(read(name));
                }
            }
            progressReloadCase();
            progressPanelReload();
        }catch(Exception failure){fail(failure);}
    }
    private void handle(JsonObject command)throws Exception{
        String id=command.get("id").getAsString(),op=command.get("operation").getAsString();
        require(id.matches("[a-z0-9-]+"),"Invalid command id");
        JsonObject reply=metadata();reply.addProperty("ok",true);
        switch(op){
            case "panel_prepare_world" ->{
                require(PHASE.equals("panel"),"World landmarks are restricted to the new UI fixture");
                panelWorld();inventoryChecks();
                panelState("baseline",snapshot());
            }
            case "panel_verify_weight" ->{
                require(PHASE.equals("panel"),"Wrong panel phase");
                JsonObject s=snapshot();
                check(s.get("consistent").getAsBoolean()&&s.get("selectedWeight").getAsInt()==2
                        &&s.get("recipeLoaded").getAsBoolean(),"Native weight apply preserves actual recipe and unrelated loot");
                inventoryChecks();panelState("weight-applied",s);reply.add("state",s);
            }
            case "panel_arm_reload" ->{
                require(PHASE.equals("panel")&&panelReloadStart<0&&ReloadWitness.ACTIVE.get()==0,"Panel reload cannot overlap other work");
                panelBeforeReload=snapshot();check(panelBeforeReload.get("consistent").getAsBoolean(),"Settled state before native reload command");
                panelReloadStart=ReloadWitness.STARTED.get();
            }
            case "verify_disabled" ->{
                JsonObject s=snapshot();
                check(s.get("consistent").getAsBoolean()&&s.get("selectedWeight").getAsInt()==0&&!s.get("recipeLoaded").getAsBoolean(),"Dedicated server enforces both selected-source and recipe disables");
                check(s.get("selectedDiamondCount").getAsInt()==0&&s.get("unrelatedDiamondCount").getAsInt()==1,"Actual loot removes only selected source, preserving unrelated source");
                check(s.get("selectedEmeraldCount").getAsInt()==384,"Selected pool keeps three rolls across 128 deterministic samples");
                inventoryChecks();reply.add("state",s);
                if(PHASE.equals("panel"))panelState("source-and-recipe-disabled",s);
                if(!Files.exists(path("original-backup.json"))){
                    // The first backup is sent by the client from the actual applied-view response.
                    require(command.has("backup"),"Missing original UI-issued backup");
                    JsonObject b=new JsonObject();b.addProperty("backup",command.get("backup").getAsString());write("original-backup.json",b);
                }
            }
            case "verify_restored" ->{
                JsonObject s=snapshot();check(s.get("consistent").getAsBoolean()&&ManagerService.get().rules().isEmpty(),"Rollback restored original complete rule snapshot");
                check(s.get("recipeLoaded").getAsBoolean()&&s.get("selectedWeight").getAsInt()==3&&s.get("selectedDiamondCount").getAsInt()>0,"Actual crafting and loot restored after restart rollback");
                inventoryChecks();reply.add("state",s);
                if(PHASE.equals("panel")){
                    check(s.get("selectedDiamondCount").equals(startup.get("selectedDiamondCount"))
                            &&s.get("selectedEmeraldCount").equals(startup.get("selectedEmeraldCount")),"Native backup rollback restores exact original loot sample");
                    panelState("backup-restored",s);
                }
            }
            case "revoke_admin","restore_admin","grant_bare","revoke_bare" ->{
                String name=op.contains("bare")?"LRMCompatBare":"LRMCompatAdmin";
                ServerPlayer p=server.getPlayerList().getPlayerByName(name);require(p!=null,"Fixture actor not connected");
                operator(p,op.equals("restore_admin")||op.equals("grant_bare"));
                check(p.hasPermissions(2)==(op.equals("restore_admin")||op.equals("grant_bare")),"Real connected actor permission changed as requested: "+op);
            }
            case "arm_external_first","arm_manager_first" ->{
                require(currentCase==null,"A reload case is already active");
                String caseId=op.equals("arm_external_first")?"external-first":"manager-first";
                currentCase=new ReloadCase(caseId,caseId,rulesHash(),diskHash());
                ReloadCase armed=currentCase;
                automation.schedule(()->{
                    if(!armed.gate.isDone()){armed.timedOut=true;armed.gate.complete(null);}
                },25,TimeUnit.SECONDS);
                if(caseId.equals("external-first"))externalReload(currentCase);
                reply.addProperty("case",caseId);
            }
            case "concurrency_finish" ->{
                require(currentCase!=null,"No armed concurrency case");
                ReloadCase c=currentCase;c.clientFinished=true;c.replyId=id;c.clientMode=command.get("mode").getAsString();
                return;
            }
            case "finish_phase" ->{
                inventoryChecks();JsonObject s=snapshot();check(s.get("consistent").getAsBoolean(),"Final saved and loaded rule state agrees");
                if(PHASE.equals("first"))check(s.get("selectedWeight").getAsInt()==0&&!s.get("recipeLoaded").getAsBoolean(),"Rules deliberately left disabled for the new JVM to verify");
                else check(ManagerService.get().rules().isEmpty(),"All fixture edits rolled back before final shutdown");
                report(null,s);completed=true;
            }
            default ->throw new IllegalArgumentException("Unsupported fixture operation");
        }
        write("response-"+id+".json",reply);
    }
    private void externalReload(ReloadCase c){
        c.externalStarted=true;
        // Return the control acknowledgment before invoking a potentially blocking
        // vanilla reload. The command itself runs as an ordinary server task.
        automation.execute(()->server.execute(()->{
            try{
                c.externalIssued=true;c.externalAt=System.nanoTime();
                if(c.order.equals("manager-first"))check(ManagerService.get().busy(),"External reload issued while actual manager transaction is pending");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"reload");
            }catch(Exception failure){c.gate.complete(null);fail(failure);}
        }));
    }
    private void panelWorld(){
        var level=server.overworld();
        var B=net.minecraft.world.level.block.Blocks.SMOOTH_STONE;
        for(int x=-18;x<=18;x++)for(int z=-10;z<=25;z++){
            var block=(Math.floorMod(x,4)==0||Math.floorMod(z,4)==0)
                    ?net.minecraft.world.level.block.Blocks.STONE_BRICKS:B;
            level.setBlockAndUpdate(new net.minecraft.core.BlockPos(x,63,z),block.defaultBlockState());
        }
        for(int side:List.of(-1,1)){
            for(int z:List.of(8,14,20))for(int y=64;y<=69;y++)
                level.setBlockAndUpdate(new net.minecraft.core.BlockPos(side*9,y,z),net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState());
            for(int z=8;z<=20;z++)for(int y=64;y<=66;y++)
                level.setBlockAndUpdate(new net.minecraft.core.BlockPos(side*10,y,z),
                        (z%3==0?net.minecraft.world.level.block.Blocks.CYAN_CONCRETE:net.minecraft.world.level.block.Blocks.MOSSY_STONE_BRICKS).defaultBlockState());
            for(int z=8;z<=20;z++)for(int x=side>0?8:-11;x<=(side>0?11:-8);x++)
                level.setBlockAndUpdate(new net.minecraft.core.BlockPos(x,70,z),net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
        }
        for(int x=-10;x<=10;x++)for(int y=64;y<=67;y++)
            level.setBlockAndUpdate(new net.minecraft.core.BlockPos(x,y,22),
                    (x%4==0?net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK:net.minecraft.world.level.block.Blocks.BRICKS).defaultBlockState());
        ServerPlayer p=server.getPlayerList().getPlayerByName("LRMCompatAdmin");require(p!=null,"Panel actor missing");
        p.setYRot(0);p.setXRot(10);p.teleportTo(0.5,64,0.5);
        check(p.hasPermissions(2),"Native panel actor remains an ordinary level-2 operator");
    }
    private void panelState(String name,JsonObject state)throws Exception{
        JsonObject record=metadata();record.addProperty("stage",name);record.add("state",state.deepCopy());panelStates.add(record);
        JsonObject d=metadata();d.add("states",panelStates);d.addProperty("scope","Original disposable native-panel fixture; actual server loot/crafting and persisted rules");
        write("panel-server-states.json",d);
    }
    private void progressPanelReload()throws Exception{
        if(!PHASE.equals("panel")||panelReloadStart<0||ReloadWitness.STARTED.get()<=panelReloadStart
                ||ReloadWitness.ACTIVE.get()!=0||ManagerService.get().busy())return;
        var f=ReloadWitness.LAST;
        if(f==null||!f.isDone())return;
        check(!f.isCompletedExceptionally()&&!f.isCancelled(),"Native client /reload completed successfully");
        JsonObject state=snapshot();
        check(state.get("consistent").getAsBoolean()&&state.get("rulesHash").equals(panelBeforeReload.get("rulesHash"))
                &&state.get("diskRulesSha256").equals(panelBeforeReload.get("diskRulesSha256")),"Ordinary reload preserves saved and actual restrictions");
        check(ReloadWitness.STARTED.get()-panelReloadStart==1,"One native reload body for the UI refresh check");
        inventoryChecks();panelState("native-reload",state);
        JsonObject d=metadata();d.addProperty("passed",true);d.addProperty("nativeReloadCalls",1);d.add("state",state);
        write("panel-reloaded.json",d);panelReloadStart=-1;
    }
    private void progressReloadCase()throws Exception{
        ReloadCase c=currentCase;if(c==null)return;
        if(ManagerService.get().busy())c.managerObserved=true;
        if(c.held&&c.order.equals("manager-first")&&!c.externalStarted)externalReload(c);
        if(c.held&&!c.released){
            boolean release=c.order.equals("external-first")?c.clientFinished:
                    c.externalIssued&&(ReloadWitness.ACTIVE.get()==1||System.nanoTime()-c.externalAt>2_000_000_000L);
            if(release){c.released=true;c.gate.complete(null);}
        }
        if(c.released&&c.clientFinished&&ReloadWitness.ACTIVE.get()==0&&!ManagerService.get().busy()){
            if(c.settledAt<0)c.settledAt=tick;
            if(tick-c.settledAt<10)return;
            JsonObject s=snapshot(),result=metadata();
            boolean unchanged=rulesHash().equals(c.beforeRules)&&diskHash().equals(c.beforeDisk);
            boolean safe=!c.timedOut&&c.externalIssued&&s.get("consistent").getAsBoolean()&&(c.clientMode.equals("result")||unchanged);
            result.addProperty("case",c.id);result.addProperty("clientMode",c.clientMode);
            result.addProperty("actualReloadCalls",ReloadWitness.STARTED.get()-c.startCount);
            result.addProperty("managerPendingObserved",c.managerObserved);
            result.addProperty("firstReloadPreparationHeld",c.held);
            result.addProperty("externalCommandIssued",c.externalIssued);
            result.addProperty("fixtureGateTimedOut",c.timedOut);
            result.addProperty("unchangedOnRejection",unchanged);
            result.addProperty("passed",safe);result.add("settledState",s);
            result.addProperty("method","Real /reload with a bounded fixture listener delay; actual client applies the reviewed change over TCP; assert saved rules and loaded recipes/loot agree after both futures settle");
            cases.add(result);write("concurrency-"+c.id+".json",result);
            JsonObject response=metadata();response.addProperty("ok",safe);response.add("caseResult",result);
            if(!safe)response.addProperty("error","Concurrent reload left saved rules, loaded resources or editor availability inconsistent");
            write("response-"+c.replyId+".json",response);
            currentCase=null;
            check(safe,"Safe concurrent reload: "+c.order);
        }
    }
    private String inventory(ServerPlayer p)throws Exception{return hash(p.getInventory().save(new ListTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    private void inventoryChecks()throws Exception{
        for(ServerPlayer p:server.getPlayerList().getPlayers())check(inventories.get(p.getGameProfile().getName()).equals(inventory(p)),"Inventory unchanged: "+p.getGameProfile().getName());
    }
    private String rulesHash(){return RuleEngine.hash(GSON.toJsonTree(ManagerService.get().rules()));}
    private Path rulesPath(){return FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager/rules.json");}
    private String diskHash()throws Exception{return Files.exists(rulesPath())?hash(Files.readAllBytes(rulesPath())):"absent";}
    private JsonObject snapshot()throws Exception{
        var service=ManagerService.get();JsonObject d=new JsonObject();
        int expectedWeight=3;boolean expectedRecipe=true;
        for(Rule rule:service.rules()){
            if(rule.source().equals(TABLE)&&rule.path().equals(ENTRY))expectedWeight=rule.action().equals("disable")?0:rule.weight();
            if(rule.source().equals(RECIPE)&&rule.domain().equals("recipe"))expectedRecipe=false;
        }
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        JsonObject table=LootTable.DIRECT_CODEC.encodeStart(ops,table(TABLE)).getOrThrow().getAsJsonObject();
        JsonObject entry=table.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        int weight=entry.has("weight")?entry.get("weight").getAsInt():1;
        boolean recipe=server.getRecipeManager().byKey(ResourceLocation.parse(RECIPE)).isPresent();
        var input=CraftingInput.of(1,1,List.of(new ItemStack(Items.ECHO_SHARD)));
        var match=server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,server.overworld());
        boolean crafts=match.isPresent()&&match.get().id().equals(ResourceLocation.parse(RECIPE))
                &&match.get().value().assemble(input,server.registryAccess()).is(Items.DIAMOND);
        var field=ManagerService.class.getDeclaredField("lockedReason");field.setAccessible(true);String lock=(String)field.get(service);
        d.addProperty("rulesHash",rulesHash());d.addProperty("diskRulesSha256",diskHash());d.addProperty("ruleCount",service.rules().size());
        d.addProperty("serverRevision",service.version());d.addProperty("selectedWeight",weight);d.addProperty("expectedWeight",expectedWeight);
        d.addProperty("recipeLoaded",recipe);d.addProperty("craftingMatches",crafts);d.addProperty("expectedRecipe",expectedRecipe);
        d.addProperty("selectedDiamondCount",count(TABLE,Items.DIAMOND,128));d.addProperty("selectedEmeraldCount",count(TABLE,Items.EMERALD,128));
        d.addProperty("unrelatedDiamondCount",count(ID+":unrelated",Items.DIAMOND,1));
        d.addProperty("editorLockedReason",lock);d.addProperty("pendingJournal",Files.exists(rulesPath().resolveSibling("pending.json")));
        int diamonds=d.get("selectedDiamondCount").getAsInt(),emeralds=d.get("selectedEmeraldCount").getAsInt();
        boolean lootMatches=diamonds+emeralds==384&&emeralds>0&&(expectedWeight==0?diamonds==0:diamonds>0)
                &&d.get("unrelatedDiamondCount").getAsInt()==1;
        d.addProperty("actualLootMatchesExpectedAvailability",lootMatches);
        d.addProperty("consistent",weight==expectedWeight&&recipe==expectedRecipe&&crafts==expectedRecipe&&lootMatches&&lock.isBlank()&&!service.busy()&&!d.get("pendingJournal").getAsBoolean());
        return d;
    }
    private LootTable table(String id){return server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));}
    private int count(String id,Item item,int samples){
        var params=new LootParams.Builder(server.overworld()).withParameter(LootContextParams.ORIGIN,Vec3.ZERO).create(LootContextParamSets.CHEST);
        int result=0;
        for(int i=1;i<=samples;i++){
            long seed=i+0x9e3779b97f4a7c15L;seed=(seed^(seed>>>30))*0xbf58476d1ce4e5b9L;seed=(seed^(seed>>>27))*0x94d049bb133111ebL;seed^=seed>>>31;
            for(ItemStack stack:table(id).getRandomItems(params,seed))if(stack.is(item))result+=stack.getCount();
        }
        return result;
    }
    private void report(Throwable failure,JsonObject state)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",failure==null);d.add("checks",checks);d.add("logins",logins);d.add("concurrentReloadCases",cases);
        d.add("inventories",GSON.toJsonTree(inventories));d.add("startup",startup);if(state!=null)d.add("finalState",state);
        d.addProperty("inventoryRecordScope","SHA-256 only for fixed synthetic CI profiles; no player files exported");
        d.addProperty("lootSampling","128 SplitMix64-mixed sample seeds, three selected-pool rolls; deterministic behavior comparison, not probability estimate");
        if(failure!=null)d.addProperty("failure",failure.toString());
        write("server-"+PHASE+".json",d);
    }
    private void fail(Throwable failure){
        if(completed)return;completed=true;System.err.println("LRM_DEDICATED_FIXTURE_FAILURE "+failure);
        try{report(failure,null);}catch(Exception e){failure.addSuppressed(e);}
        // Keep the failed server alive briefly so the real client can capture its observed state.
    }
}
