package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.ServerReloads;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Only public original fixture packs; no manager rule or inventory writes. */
public final class StackServerDriver {
    private static final String PREFIX="file/lrm-stack-";
    private static final List<String> STAGES=List.of("upper-wins","unchanged-reload","lower-wins","conditional-top","restored-upper");
    private static final String TAG=ID+":stack_members";
    private final long began=System.nanoTime();
    private final JsonArray checks=new JsonArray(),states=new JsonArray();
    private final Set<String> processed=new HashSet<>();
    private final Map<String,String> inventories=new TreeMap<>();
    private MinecraftServer server;
    private boolean ready,insideTick,completed,initialStarted;
    private int tick;
    private JsonObject baseline,inputManifest;
    private Pending pending;
    private static final class Pending {
        final String stage,responseId;
        final int reloadBefore;
        final long began=System.nanoTime();
        CompletableFuture<Void> future;
        Pending(String stage,String responseId){this.stage=stage;this.responseId=responseId;reloadBefore=ReloadWitness.STARTED.get();}
    }
    public StackServerDriver(){
        require(PHASE.equals("stack")&&KIND.equals("server"),"Wrong stack fixture phase");
        try{inputManifest=read("stack-inputs.json");}catch(Exception e){throw new IllegalStateException(e);}
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-stack.json",d);}
            catch(Exception failure){System.err.println("LRM_STACK_STOP_REPORT_FAILED "+failure);}
        });
    }
    private void check(boolean value,String message){require(value,message);checks.add(message);}
    private void login(PlayerEvent.PlayerLoggedInEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        try{
            require(p.getGameProfile().getName().equals("LRMCompatAdmin"),"Unexpected disposable profile");
            server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));
            server.getCommands().sendCommands(p);
            inventories.put(p.getGameProfile().getName(),inventory(p));
            check(p.hasPermissions(2),"Fixture operator has permission level 2");
        }catch(Exception failure){fail(failure);}
    }
    private String inventory(ServerPlayer p)throws Exception{
        return hash(p.getInventory().save(new ListTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private void inventories()throws Exception{
        for(ServerPlayer p:server.getPlayerList().getPlayers())
            check(Objects.equals(inventories.get(p.getGameProfile().getName()),inventory(p)),"Synthetic inventory unchanged during stack transition");
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null||insideTick)return;
        insideTick=true;
        try{
            if(Files.exists(path("stop-server-stack.json"))){server.halt(false);return;}
            if(completed)return;
            require(System.nanoTime()-began<900_000_000_000L,"Stack fixture exceeded fifteen minutes");
            tick++;
            if(!initialStarted){
                if(tick<20)return;
                initialStarted=true;
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,server);
                server.overworld().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false,server);
                server.overworld().setDayTime(6000);
                server.overworld().setWeatherParameters(6000,0,false,false);
                transition("upper-wins",null);
            }
            if(pending!=null){settle();return;}
            if(!ready)return;
            try(var files=Files.list(ROOT)){
                for(Path file:files.filter(p->p.getFileName().toString().startsWith("request-stack-")&&p.toString().endsWith(".json")).sorted().toList()){
                    if(!processed.add(file.getFileName().toString()))continue;
                    handle(read(file.getFileName().toString()));
                    if(pending!=null)break;
                }
            }
        }catch(Exception failure){fail(failure);}finally{insideTick=false;}
    }
    private void handle(JsonObject request)throws Exception{
        String id=request.get("id").getAsString(),op=request.get("operation").getAsString();
        inventories();
        if(op.equals("stack_transition")){
            String stage=request.get("stage").getAsString();
            check(states.size()<STAGES.size()&&STAGES.get(states.size()).equals(stage),"Stack stages executed in declared order: "+stage);
            transition(stage,id);
        }else if(op.equals("stack_finish")){
            check(states.size()==STAGES.size(),"All five effective-stack comparisons completed");
            check(ManagerService.get().rules().isEmpty(),"No manager overrides created by precedence fixture");
            check(read("client-stack-observations.json").getAsJsonArray("states").size()==5,"All five states observed by the real connected client");
            completed=true;report(null);reply(id,null);
        }else throw new IllegalArgumentException("Unknown stack control: "+op);
    }
    private List<String> layers(String stage){
        return switch(stage){
            case "upper-wins","unchanged-reload","restored-upper" -> List.of("lower","upper");
            case "lower-wins" -> List.of("upper","lower");
            case "conditional-top" -> List.of("lower","upper","conditional");
            default -> throw new IllegalArgumentException("Unknown stage");
        };
    }
    private String winner(String stage){var order=layers(stage);return order.get(order.size()-1);}
    private void transition(String stage,String responseId)throws Exception{
        check(pending==null&&!ServerReloads.active(server)&&!ManagerService.get().busy(),"Previous reload fully settled before "+stage);
        check(ManagerService.get().rules().isEmpty(),"Original stack compared with empty manager rules");
        Pending p=new Pending(stage,responseId);pending=p;
        if(stage.equals("unchanged-reload")){
            // Exercise the ordinary command with no pack-order edit.
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"reload");
            require(ReloadWitness.STARTED.get()==p.reloadBefore+1&&ReloadWitness.LAST!=null,"Ordinary /reload did not invoke exactly one native generation");
            p.future=ReloadWitness.LAST;
        }else{
            server.getPackRepository().reload();
            var desired=new ArrayList<String>(server.getPackRepository().getSelectedIds());
            desired.removeIf(id->id.startsWith(PREFIX));
            for(String layer:layers(stage)){
                String id=PREFIX+layer;
                require(server.getPackRepository().getAvailableIds().contains(id),"Missing approved original pack "+id);
                desired.add(id);
            }
            // Same native future used by vanilla pack selection; never bypass the production reload guard.
            p.future=server.reloadResources(desired);
        }
    }
    private void settle()throws Exception{
        Pending p=pending;
        require(System.nanoTime()-p.began<90_000_000_000L,"Safe reload did not settle");
        if(p.future==null||!p.future.isDone()||ReloadWitness.ACTIVE.get()!=0||ServerReloads.active(server)||ManagerService.get().busy())return;
        p.future.join();
        check(ReloadWitness.STARTED.get()==p.reloadBefore+1,"Exactly one successful native reload for "+p.stage);
        JsonObject state=snapshot(p.stage);
        state.addProperty("nativeReloadCalls",ReloadWitness.STARTED.get()-p.reloadBefore);
        state.addProperty("reloadCompletedSuccessfully",true);
        if(baseline==null)baseline=state.deepCopy();
        if(p.stage.equals("unchanged-reload")||p.stage.equals("restored-upper")){
            check(state.get("effectiveDigest").equals(baseline.get("effectiveDigest")),"Effective recipes, loot, tags and original sources equal baseline: "+p.stage);
            check(state.get("actualBehavior").equals(baseline.get("actualBehavior")),"Actual crafting and deterministic loot equal baseline: "+p.stage);
        }
        states.add(state);
        write("stack-state-"+p.stage+".json",state);
        pending=null;
        if(!ready){
            ready=true;JsonObject d=metadata();d.addProperty("ready",true);d.add("startup",state);write("server-ready-stack.json",d);
        }else reply(p.responseId,state);
        report(null);
    }
    private JsonObject snapshot(String stage)throws Exception{
        var service=ManagerService.get();var catalog=service.catalog();
        String win=winner(stage);boolean conditional=win.equals("conditional");
        JsonObject d=metadata(),effective=new JsonObject(),behavior=new JsonObject(),resources=new JsonObject();
        d.addProperty("stage",stage);d.addProperty("winner",PREFIX+win);
        d.add("selectedPacksLowToHigh",GSON.toJsonTree(server.getPackRepository().getSelectedIds()));
        var selected=server.getPackRepository().getSelectedIds().stream().filter(id->id.startsWith(PREFIX)).toList();
        check(selected.equals(layers(stage).stream().map(x->PREFIX+x).toList()),"Selected fixture precedence matches requested order");
        for(String domain:List.of("recipe","loot_table")){
            String logical=domain.equals("recipe")?RECIPE:TABLE;
            String rel=domain+"/"+(domain.equals("recipe")?"diamond":"selected")+".json";
            ResourceLocation resourceId=ResourceLocation.fromNamespaceAndPath(ID,rel);
            var resource=server.getResourceManager().getResource(resourceId).orElseThrow();
            byte[] bytes;try(var input=resource.open()){bytes=input.readAllBytes();}
            JsonElement json=JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
            String rawHash=hash(bytes),canonicalHash=RuleEngine.hash(json);
            JsonObject expected=inputManifest.getAsJsonObject("packs").getAsJsonObject(win).getAsJsonObject("data/"+ID+"/"+rel);
            check(rawHash.equals(expected.get("sha256").getAsString()),"Effective raw bytes match approved "+win+" "+domain+" input");
            check(resource.sourcePackId().equals(PREFIX+win),"Engine selects expected winning source pack for "+domain);
            check(catalog.sourcePack(domain,logical).equals(resource.sourcePackId()),"Catalog provenance agrees with actual resource manager: "+domain);
            check(RuleEngine.hash(catalog.original(domain,logical)).equals(canonicalHash),"Catalog original JSON agrees with winning resource bytes: "+domain);
            JsonArray stack=new JsonArray();
            var actualLayers=new ArrayList<String>();
            for(var layer:server.getResourceManager().getResourceStack(resourceId)){
                JsonObject record=new JsonObject();record.addProperty("sourcePack",layer.sourcePackId());
                try(var input=layer.open()){record.addProperty("sha256",hash(input.readAllBytes()));}
                stack.add(record);
                if(layer.sourcePackId().startsWith(PREFIX))actualLayers.add(layer.sourcePackId());
            }
            check(actualLayers.equals(selected),"Resource stack order agrees with enabled fixture precedence: "+domain);
            JsonObject record=new JsonObject();record.addProperty("sourcePack",resource.sourcePackId());
            record.addProperty("rawSha256",rawHash);record.addProperty("canonicalSha256",canonicalHash);record.add("layersLowToHigh",stack);
            resources.add(domain,record);
        }
        var tag=new TreeSet<>(catalog.tagItems(TAG));
        Set<String> expectedTags=conditional?Set.of("minecraft:gold_ingot"):Set.of("minecraft:diamond","minecraft:emerald","minecraft:iron_ingot");
        check(tag.equals(new TreeSet<>(expectedTags)),"Runtime tag membership respects merge/replace: "+stage);
        JsonArray tagLayers=new JsonArray();
        for(var layer:server.getResourceManager().getResourceStack(ResourceLocation.fromNamespaceAndPath(ID,"tags/item/stack_members.json"))){
            JsonObject record=new JsonObject();record.addProperty("sourcePack",layer.sourcePackId());
            try(var input=layer.open()){record.addProperty("sha256",hash(input.readAllBytes()));}tagLayers.add(record);
        }
        effective.add("resources",resources);effective.add("tagMembers",GSON.toJsonTree(tag));effective.add("tagLayersLowToHigh",tagLayers);
        var recipe=server.getRecipeManager().byKey(ResourceLocation.parse(RECIPE));
        check(recipe.isPresent()!=conditional,"Upper false condition removes recipe without falling through to lower version");
        CraftingInput input=CraftingInput.of(1,1,List.of(new ItemStack(Items.ECHO_SHARD)));
        var match=server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,server.overworld());
        String output="absent";int outputCount=0;
        if(!conditional){
            check(match.isPresent()&&match.get().id().equals(ResourceLocation.parse(RECIPE)),"Actual crafting selects the winning fixture recipe");
            ItemStack result=match.orElseThrow().value().assemble(input,server.registryAccess());
            output=BuiltInRegistries.ITEM.getKey(result.getItem()).toString();outputCount=result.getCount();
            check(output.equals(win.equals("lower")?"minecraft:diamond":"minecraft:emerald")&&outputCount==(win.equals("lower")?1:2),"Actual assembled output/count follow precedence");
        }else check(match.isEmpty(),"No lower-priority recipe resurrected by safe reload");
        behavior.addProperty("recipePresent",recipe.isPresent());behavior.addProperty("craftingOutput",output);behavior.addProperty("craftingCount",outputCount);
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        JsonObject loaded=LootTable.DIRECT_CODEC.encodeStart(ops,table(TABLE)).getOrThrow().getAsJsonObject();
        LootTable decodedWinner=LootTable.DIRECT_CODEC.parse(ops,catalog.original("loot_table",TABLE)).getOrThrow();
        JsonElement expectedCodec=LootTable.DIRECT_CODEC.encodeStart(ops,decodedWinner).getOrThrow();
        check(RuleEngine.hash(loaded).equals(RuleEngine.hash(expectedCodec)),"Actual loaded loot codec preserves the entire winning resource");
        JsonObject first=loaded.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        int actualWeight=first.has("weight")?first.get("weight").getAsInt():1;
        check(actualWeight==(win.equals("upper")?1:3),"Loaded loot entry weight follows winning table");
        effective.add("loadedLootCodec",loaded);
        Map<String,Integer> direct=loot(TABLE),nested=loot(ID+":stack_nested"),tagged=loot(ID+":stack_tagged"),unrelated=loot(ID+":unrelated");
        if(stage.equals("lower-wins")&&baseline!=null)
            check(!GSON.toJsonTree(direct).equals(baseline.getAsJsonObject("actualBehavior").get("directLoot")),"Reversed weights change actual deterministic loot, not only the screen");
        check(sum(unrelated)==64&&unrelated.equals(Map.of("minecraft:diamond",64)),"Unrelated original source unchanged");
        if(conditional)check(direct.isEmpty()&&nested.isEmpty(),"False pool condition preserved through direct and nested generation");
        else{
            check(sum(direct)==192&&sum(nested)==192,"Actual direct and nested loot preserve all three rolls");
            check(direct.keySet().equals(Set.of("minecraft:diamond","minecraft:emerald")),"Actual direct loot contains only winning table entries");
            check(nested.keySet().equals(Set.of("minecraft:diamond","minecraft:emerald")),"Nested table resolves the current winning child");
        }
        check(sum(tagged)==64&&tagged.keySet().equals(expectedTags),"Actual expanded-tag loot matches merged/replaced membership");
        behavior.add("directLoot",GSON.toJsonTree(direct));behavior.add("nestedLoot",GSON.toJsonTree(nested));
        behavior.add("taggedLoot",GSON.toJsonTree(tagged));behavior.add("unrelatedLoot",GSON.toJsonTree(unrelated));
        for(String item:expectedTags)check(catalog.sources(item).stream().anyMatch(s->s.id().equals(ID+":stack_tagged")),"Catalog discovers the effective tag member "+item);
        if(conditional)check(catalog.sources("minecraft:diamond").stream().noneMatch(s->s.id().equals(ID+":stack_tagged")),"Catalog does not retain superseded tag members");
        Path config=FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager");
        check(service.rules().isEmpty()&&!Files.exists(config.resolve("pending.json")),"Stack reloads leave no manager rules or pending transaction");
        var locked=ManagerService.class.getDeclaredField("lockedReason");locked.setAccessible(true);
        check(((String)locked.get(service)).isBlank()&&!service.busy(),"Editor remains available after safe reload");
        inventories();
        d.add("effective",effective);d.addProperty("effectiveDigest",RuleEngine.hash(effective));d.add("actualBehavior",behavior);
        d.addProperty("ruleCount",0);d.addProperty("serverRevision",service.version());d.addProperty("consistent",true);
        d.addProperty("samplingMethod","64 fixed SplitMix64-mixed seeds; compare actual generated items/counts, never infer probability");
        return d;
    }
    private LootTable table(String id){return server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));}
    private int sum(Map<String,Integer> counts){return counts.values().stream().mapToInt(Integer::intValue).sum();}
    private Map<String,Integer> loot(String id){
        var params=new LootParams.Builder(server.overworld()).withParameter(LootContextParams.ORIGIN,Vec3.ZERO).create(LootContextParamSets.CHEST);
        Map<String,Integer> counts=new TreeMap<>();
        for(int i=1;i<=64;i++){
            long seed=i+0x9e3779b97f4a7c15L;seed=(seed^(seed>>>30))*0xbf58476d1ce4e5b9L;seed=(seed^(seed>>>27))*0x94d049bb133111ebL;seed^=seed>>>31;
            for(ItemStack stack:table(id).getRandomItems(params,seed))counts.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getCount(),Integer::sum);
        }
        return counts;
    }
    private void reply(String id,JsonObject state)throws Exception{
        JsonObject d=metadata();d.addProperty("ok",true);if(state!=null)d.add("state",state);write("response-"+id+".json",d);
    }
    private void report(Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",completed&&failure==null);d.addProperty("complete",completed&&failure==null);
        d.add("checks",checks);d.add("states",states);d.add("inventories",GSON.toJsonTree(inventories));
        d.addProperty("scope","Original public fixture layers only; no private/full-pack equivalence claimed");
        d.addProperty("managerRulesWritten",false);d.addProperty("inventoryWrites",false);
        if(failure!=null)d.addProperty("failure",failure.toString());
        write("server-stack.json",d);
    }
    private void fail(Throwable failure){
        if(completed)return;completed=true;System.err.println("LRM_STACK_FIXTURE_FAILURE "+failure);
        try{
            report(failure);
            if(pending!=null&&pending.responseId!=null){JsonObject d=metadata();d.addProperty("ok",false);d.addProperty("failure",failure.toString());write("response-"+pending.responseId+".json",d);}
        }catch(Exception e){failure.addSuppressed(e);}
    }
}
