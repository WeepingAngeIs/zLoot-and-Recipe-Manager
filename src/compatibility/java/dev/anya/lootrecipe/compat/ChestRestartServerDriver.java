package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Saves one native edit, then observes the same unopened chests in a new server JVM. */
public final class ChestRestartServerDriver {
    private static final boolean RESTART=PHASE.equals("chest-restart");
    private static final String CONTROL=ID+":unrelated";
    private static final long SEED=42L;
    private record Case(String id,String source,BlockPos pos){}
    private static final List<Case> CASES=List.of(
        new Case("restart-selected",TABLE,new BlockPos(-3,64,3)),
        new Case("restart-control",CONTROL,new BlockPos(3,64,3)));
    private MinecraftServer server;
    private boolean ready,completed,prepared;
    private int ticks,ordinal,placements;
    private Case active;
    private final long began=System.nanoTime();
    private final Set<String> processed=new HashSet<>();
    private final Map<String,JsonObject> retained=new LinkedHashMap<>();
    private final JsonArray checks=new JsonArray(),states=new JsonArray(),unopened=new JsonArray(),opens=new JsonArray();
    private JsonObject startup,checkpoint;
    private String initialInventory,actorId;

    public ChestRestartServerDriver(){
        require(Set.of("chest-save","chest-restart").contains(PHASE),"Wrong normal chest restart phase");
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::login);NeoForge.EVENT_BUS.addListener(this::opened);NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-"+PHASE+".json",d);}
            catch(Exception failure){System.err.println("LRM_CHEST_RESTART_STOP_REPORT_FAILED "+failure);}
        });
    }
    private void check(boolean b,String s){require(b,s);checks.add(s);}
    private ServerPlayer actor(){var p=server.getPlayerList().getPlayerByName("LRMCompatAdmin");require(p!=null,"Synthetic actor disconnected");return p;}
    private void login(PlayerEvent.PlayerLoggedInEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        try{
            check(p.getGameProfile().getName().equals("LRMCompatAdmin"),"Only the fixed synthetic profile joined");
            server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));server.getCommands().sendCommands(p);
            check(p.hasPermissions(2)&&p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"Level-2 operator joins in ordinary Survival");
            actorId=p.getUUID().toString();initialInventory=inventory(p);
            check(p.getInventory().isEmpty()&&p.getLuck()==0,"Empty synthetic inventory and zero player luck");
            if(RESTART){
                check(actorId.equals(checkpoint.get("actorId").getAsString()),"Same saved synthetic player identity after normal restart");
                check(initialInventory.equals(checkpoint.get("inventorySha256").getAsString()),"Saved empty inventory persists across normal restart");
            }
        }catch(Exception failure){fail(failure);}
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null)return;
        if(Files.exists(path("stop-server-"+PHASE+".json"))){server.halt(false);return;}
        if(completed)return;
        try{
            require(System.nanoTime()-began<900_000_000_000L,"Normal restart fixture exceeded fifteen minutes");
            if(!ready){
                if(++ticks<20)return;
                ManagerService.get().catalog();
                if(!RESTART)placeFreshContainers();
                else{
                    checkpoint=read("chest-restart-checkpoint.json");
                    check(!PROCESS_SESSION.equals(checkpoint.get("processSession").getAsString()),"New dedicated-server JVM loads the saved checkpoint");
                    check(server.overworld().getBlockState(new BlockPos(0,63,0)).is(Blocks.STONE_BRICKS),"Original platform remains in the reopened save");
                }
                startup=state(RESTART);
                if(RESTART)compareSaved(startup);
                for(Case c:CASES)witness(c,RESTART?"reopened-save":"initial-placement");
                if(RESTART)check(unopenedPair().equals(checkpoint.getAsJsonArray("unopenedChests")),"Both saved containers remain unopened with identical table/seed NBT after restart");
                ready=true;JsonObject d=metadata();d.addProperty("ready",true);d.add("startup",startup);write("server-ready-"+PHASE+".json",d);report(false,null);
            }
            try(var stream=Files.list(ROOT)){
                for(Path p:stream.filter(x->x.getFileName().toString().startsWith("request-"+PHASE+"-")&&x.toString().endsWith(".json")).sorted().toList()){
                    String name=p.getFileName().toString();if(processed.add(name))handle(read(name));
                }
            }
        }catch(Exception failure){fail(failure);}
    }
    private void placeFreshContainers()throws Exception{
        check(ManagerService.get().rules().isEmpty(),"Fresh save starts without manager overrides");
        var level=server.overworld();level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);level.setDayTime(6000);level.setWeatherParameters(6000,0,false,false);
        for(int x=-6;x<=6;x++)for(int z=-3;z<=7;z++)level.setBlockAndUpdate(new BlockPos(x,63,z),Blocks.STONE_BRICKS.defaultBlockState());
        for(Case c:CASES){
            check(level.isEmptyBlock(c.pos),"Original fixture chest position is air: "+c.id);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"setblock "+c.pos.getX()+" "+c.pos.getY()+" "+c.pos.getZ()+" minecraft:chest[facing=north]{LootTable:\""+c.source+"\",LootTableSeed:"+SEED+"L} replace");
            placements++;
        }
    }
    private void handle(JsonObject command)throws Exception{
        String id=command.get("id").getAsString(),op=command.get("operation").getAsString();require(id.matches(PHASE+"-[0-9]+"),"Wrong phase signal");
        JsonObject reply=metadata();reply.addProperty("ok",true);var p=actor();
        check(initialInventory.equals(inventory(p))&&p.containerMenu.getCarried().isEmpty(),"Manager and chest operations preserve empty inventory/cursor");
        switch(op){
            case "restart_prepare" ->{
                check(!prepared,"One player preparation per process");prepared=true;
                p.connection.teleport(0.5,64,0.5,0,10);p.fallDistance=0;
            }
            case "restart_snapshot" ->{
                check(prepared,"Actor prepared before editor observation");JsonObject s=state(true);
                if(RESTART)compareSaved(s);else{
                    compareUnrelated(startup,s);
                    checkpoint=metadata();checkpoint.add("savedState",s.deepCopy());checkpoint.addProperty("actorId",actorId);
                    checkpoint.addProperty("inventorySha256",initialInventory);checkpoint.add("unopenedChests",unopenedPair());
                    write("chest-restart-checkpoint.json",checkpoint);
                    for(Case c:CASES)witness(c,"before-normal-stop");
                }
                JsonObject row=metadata();row.addProperty("stage",command.get("stage").getAsString());row.add("state",s);states.add(row);
                reply.add("state",s);reply.addProperty("inventorySha256",initialInventory);report(false,null);
            }
            case "chest_approach" ->{
                check(RESTART&&prepared&&active==null&&ordinal<2,"Only post-restart first opens are allowed");
                Case c=CASES.get(ordinal);check(command.get("stage").getAsString().equals(c.id),"Ordered post-restart native open: "+c.id);
                compareSaved(state(true));check(p.containerMenu==p.inventoryMenu,"Previous native chest menu is closed");
                active=c;witness(c,"immediately-before-native-open");reply.add("unopened",rawWitness(c));
                p.connection.teleport(c.pos.getX()+0.5,64,c.pos.getZ()-2.5,0,20);p.fallDistance=0;report(false,null);
            }
            case "chest_observe" ->{
                check(RESTART&&active!=null&&command.get("stage").getAsString().equals(active.id),"Observation matches reopened-save target");
                check(opens.size()==ordinal+1&&p.containerMenu instanceof ChestMenu&&p.containerMenu.getSlot(0).container==chest(active),"Actual first-open event and menu identify the expected saved chest");
                JsonObject s=resolved(active);JsonArray slots=new JsonArray();for(int i=0;i<27;i++)slots.add(stack(p.containerMenu.getSlot(i).getItem()));
                check(s.get("slots").equals(slots),"Server native menu and block contents agree");
                var counts=s.getAsJsonObject("counts");boolean selected=active.source.equals(TABLE);
                check(counts.get("minecraft:diamond").getAsInt()==(selected?0:1)&&counts.get("minecraft:emerald").getAsInt()==(selected?3:0),"Saved override and unaffected positive control govern actual chest contents");
                var prior=read("approved-chest-reference.json").getAsJsonObject(selected?"selected":"control");
                check(s.get("slots").equals(prior.get("slots")),"All 27 slots match prior exact beta.3 native evidence for the same table, seed and rule");
                s.addProperty("inventorySha256",inventory(p));s.add("carried",stack(p.containerMenu.getCarried()));
                s.add("serverState",state(true));compareSaved(s.getAsJsonObject("serverState"));
                JsonObject row=metadata();row.addProperty("stage",active.id);row.add("state",s);states.add(row);reply.add("state",s);
                retained.put(active.id,s.deepCopy());ordinal++;active=null;report(false,null);
            }
            case "restart_finish" ->{
                check(checkpoint!=null&&p.containerMenu==p.inventoryMenu,"Checkpoint exists and client closed its native screen");
                compareSaved(state(true));
                if(RESTART){
                    check(ordinal==2&&opens.size()==2&&placements==0,"Exactly two post-restart opens; no containers recreated");
                    for(Case c:CASES)check(resolved(c).get("slots").equals(retained.get(c.id).get("slots")),"Opened contents retained without item transfer: "+c.id);
                }else check(opens.isEmpty()&&placements==2&&unopenedPair().equals(checkpoint.getAsJsonArray("unopenedChests")),"Both fresh chests remain unopened before normal shutdown");
                completed=true;report(true,null);
            }
            default ->throw new IllegalArgumentException("Unsupported normal chest restart operation");
        }
        write("response-"+id+".json",reply);
    }
    private void opened(PlayerContainerEvent.Open event){
        if(!(event.getEntity() instanceof ServerPlayer))return;
        try{
            check(RESTART&&active!=null&&!completed&&opens.size()==ordinal,"Container first use occurs only after the normal restart");
            check(event.getContainer() instanceof ChestMenu&&event.getContainer().getSlot(0).container==chest(active),"Native open event points to the saved chest block entity");
            check(!raw(active).contains("LootTable"),"Native first open consumed the persisted unresolved loot table");
            JsonObject d=metadata();d.addProperty("stage",active.id);d.addProperty("eventClass",event.getClass().getName());d.addProperty("menuClass",event.getContainer().getClass().getName());
            d.addProperty("lootTableConsumed",true);d.add("position",position(active.pos));opens.add(d);
        }catch(Exception failure){fail(failure);}
    }
    private JsonObject state(boolean disabled)throws Exception{
        var service=ManagerService.get();check(service.rules().size()==(disabled?1:0),"Exact expected override count");
        JsonArray rules=new JsonArray();for(var r:service.rules()){
            check(r.domain().equals("loot_table")&&r.source().equals(TABLE)&&r.path().equals(ENTRY)&&r.action().equals("disable"),"Only the requested selected diamond source is overridden");rules.add(r.toJson());
        }
        Path path=rulesPath();String disk="absent";
        if(Files.exists(path)){
            check(JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("rules").equals(rules),"Persisted and loaded manager rules agree");disk=hash(Files.readAllBytes(path));
        }else check(!disabled,"Disabled source requires a saved rule file");
        var locked=ManagerService.class.getDeclaredField("lockedReason");locked.setAccessible(true);String lock=(String)locked.get(service);
        check(!service.busy()&&lock.isBlank()&&!Files.exists(path.resolveSibling("pending.json")),"Editor is available after a settled reload/startup without a pending journal");
        JsonObject selected=loadedTable(TABLE),control=loadedTable(CONTROL);
        JsonObject entry=selected.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        int weight=entry.has("weight")?entry.get("weight").getAsInt():1,quality=entry.has("quality")?entry.get("quality").getAsInt():0;
        check(weight==(disabled?0:3)&&quality==0,"Actual loaded selected entry has the expected effective weight and quality");
        Set<String> recipes=new TreeSet<>();server.getRecipeManager().getRecipes().forEach(r->recipes.add(r.id().toString()));
        JsonObject d=new JsonObject();d.add("rules",rules);d.addProperty("diskRulesSha256",disk);d.addProperty("rulesHash",RuleEngine.hash(rules));
        d.addProperty("ruleCount",rules.size());d.addProperty("serverRevision",service.version());d.addProperty("selectedWeight",weight);d.addProperty("selectedQuality",quality);
        d.addProperty("selectedLoadedTableSha256",RuleEngine.hash(selected));d.addProperty("controlLoadedTableSha256",RuleEngine.hash(control));
        d.addProperty("originalLootResourcesSha256",originalHash("loot_table"));d.addProperty("originalRecipeResourcesSha256",originalHash("recipe"));d.addProperty("loadedRecipeIdsSha256",RuleEngine.hash(GSON.toJsonTree(recipes)));
        d.addProperty("editorLockedReason",lock);d.addProperty("pendingJournal",false);return d;
    }
    private JsonObject loadedTable(String id){
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        var table=server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));
        return LootTable.DIRECT_CODEC.encodeStart(ops,table).getOrThrow().getAsJsonObject();
    }
    private void compareUnrelated(JsonObject a,JsonObject b){
        for(String key:List.of("controlLoadedTableSha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256"))check(a.get(key).equals(b.get(key)),"Unrelated resources preserved: "+key);
    }
    private void compareSaved(JsonObject current){
        JsonObject saved=checkpoint.getAsJsonObject("savedState");compareUnrelated(saved,current);
        for(String key:List.of("rules","diskRulesSha256","rulesHash","ruleCount","selectedWeight","selectedQuality","selectedLoadedTableSha256","editorLockedReason","pendingJournal"))
            check(saved.get(key).equals(current.get(key)),"Saved effective source state persists: "+key);
    }
    private Path rulesPath(){return FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager/rules.json");}
    private String originalHash(String domain){return RuleEngine.hash(GSON.toJsonTree(new TreeMap<>(ManagerService.get().catalog().originals(domain))));}
    private ChestBlockEntity chest(Case c){var be=server.overworld().getBlockEntity(c.pos);require(be instanceof ChestBlockEntity,"Saved ordinary single chest is missing");return (ChestBlockEntity)be;}
    // Read only saved NBT while unresolved; inventory access would itself unpack loot.
    private CompoundTag raw(Case c){return chest(c).saveWithoutMetadata(server.registryAccess());}
    private JsonObject rawWitness(Case c)throws Exception{
        var tag=raw(c);check(tag.contains("LootTable")&&tag.getString("LootTable").equals(c.source)&&tag.getLong("LootTableSeed")==SEED&&!tag.contains("Items"),"Fresh persisted chest remains unresolved: "+c.id);
        JsonObject d=new JsonObject();d.addProperty("stage",c.id);d.addProperty("lootTable",tag.getString("LootTable"));d.addProperty("seed",tag.getLong("LootTableSeed"));d.addProperty("hasResolvedItems",false);
        d.addProperty("nbtSha256",hash(tag.toString().getBytes(StandardCharsets.UTF_8)));d.add("position",position(c.pos));return d;
    }
    private JsonArray unopenedPair()throws Exception{JsonArray a=new JsonArray();for(Case c:CASES)a.add(rawWitness(c));return a;}
    private void witness(Case c,String when)throws Exception{JsonObject d=metadata();d.addProperty("stage",c.id);d.addProperty("when",when);d.add("raw",rawWitness(c));unopened.add(d);}
    private JsonObject resolved(Case c){
        check(!raw(c).contains("LootTable"),"Only opened saved containers may have inventory slots inspected");
        JsonArray slots=new JsonArray();Map<String,Integer> counts=new TreeMap<>();counts.put("minecraft:diamond",0);counts.put("minecraft:emerald",0);
        for(int i=0;i<27;i++){
            ItemStack s=chest(c).getItem(i);slots.add(stack(s));if(!s.isEmpty()){
                String key=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();require(counts.containsKey(key),"Unexpected item from approved table");counts.merge(key,s.getCount(),Integer::sum);
            }
        }
        JsonObject d=new JsonObject();d.add("slots",slots);d.add("counts",GSON.toJsonTree(counts));d.addProperty("slotsSha256",RuleEngine.hash(slots));d.addProperty("lootTableConsumed",true);d.addProperty("table",c.source);d.addProperty("seed",SEED);d.add("position",position(c.pos));return d;
    }
    private static String inventory(ServerPlayer p)throws Exception{return hash(p.getInventory().save(new ListTag()).toString().getBytes(StandardCharsets.UTF_8));}
    private static JsonObject stack(ItemStack s){JsonObject d=new JsonObject();d.addProperty("item",s.isEmpty()?"minecraft:air":BuiltInRegistries.ITEM.getKey(s.getItem()).toString());d.addProperty("count",s.getCount());return d;}
    private static JsonArray position(BlockPos p){JsonArray d=new JsonArray();d.add(p.getX());d.add(p.getY());d.add(p.getZ());return d;}
    private void report(boolean passed,Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",passed);d.addProperty("complete",passed);d.add("checks",checks);d.add("startup",startup);d.add("states",states);d.add("unopenedWitnesses",unopened);d.add("containerOpenEvents",opens);
        d.addProperty("containerPlacements",placements);d.addProperty("fixtureInventoryGrants",0);d.addProperty("directLootGenerationCalls",0);d.addProperty("actorId",actorId);d.addProperty("inventorySha256",initialInventory);
        d.addProperty("scope","One native selective disable saved before normal shutdown; same save and fresh JVMs; only two native first opens after restart, no rollback/baseline matrix");
        if(failure!=null)d.addProperty("failure",failure.toString());write("server-"+PHASE+".json",d);
    }
    private void fail(Throwable failure){completed=true;System.err.println("LRM_CHEST_RESTART_FAILURE "+failure);try{report(false,failure);}catch(Exception ignored){}}
}
