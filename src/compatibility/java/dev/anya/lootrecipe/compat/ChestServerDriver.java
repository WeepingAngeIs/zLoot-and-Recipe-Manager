package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.ServerReloads;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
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

/** Observes ordinary first opens. Never calls loot generation or reads unopened inventory slots. */
public final class ChestServerDriver {
    private static final long SEED=42L;
    private static final boolean RESTORE=PHASE.equals("nested-restore");
    private static final boolean NESTED=PHASE.equals("nested-chests")||RESTORE;
    private static final String TARGET=NESTED?ID+":stack_nested":TABLE;
    private static final String CONTROL=ID+":unrelated";
    private record Case(String stage,String source,BlockPos pos,boolean disabled){
        String id(){return stage+"-"+(source.equals(TARGET)?"selected":"control");}
    }
    private static final List<Case> CASES=RESTORE?List.of(
        new Case("restored",TARGET,new BlockPos(-3,64,3),false),new Case("restored",CONTROL,new BlockPos(3,64,3),false)):NESTED?List.of(
        new Case("baseline",TARGET,new BlockPos(-3,64,3),false),new Case("baseline",CONTROL,new BlockPos(3,64,3),false),
        new Case("disabled",TARGET,new BlockPos(-3,64,7),true),new Case("disabled",CONTROL,new BlockPos(3,64,7),true)):List.of(
        new Case("baseline",TABLE,new BlockPos(-3,64,3),false),new Case("baseline",CONTROL,new BlockPos(3,64,3),false),
        new Case("disabled",TABLE,new BlockPos(-3,64,7),true),new Case("disabled",CONTROL,new BlockPos(3,64,7),true),
        new Case("restored",TABLE,new BlockPos(-3,64,11),false),new Case("restored",CONTROL,new BlockPos(3,64,11),false));
    private MinecraftServer server;
    private int ticks,ordinal,setups;
    private boolean ready,completed,insideTick;
    private Case active;
    private final long began=System.nanoTime();
    private final Set<String> processed=new HashSet<>();
    private final Map<String,JsonObject> retained=new LinkedHashMap<>();
    private final JsonArray checks=new JsonArray(),unopened=new JsonArray(),opens=new JsonArray(),states=new JsonArray();
    private String initialInventory,originalLoot,originalRecipes,recipeIds;
    private String originalChild,originalControl;
    private int reloadAtBaseline;
    private boolean packSelectionChecked;
    private CompletableFuture<Void> packSelection;
    private JsonObject restoreReference,initialNestedState;

    public ChestServerDriver(){
        require(PHASE.equals("chests")||NESTED,"Chest driver used outside its phase");
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::opened);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-"+PHASE+".json",d);}
            catch(Exception failure){System.err.println("LRM_CHEST_STOP_REPORT_FAILED "+failure);}
        });
    }
    private void check(boolean b,String message){require(b,message);checks.add(message);}
    private ServerPlayer actor(){var p=server.getPlayerList().getPlayerByName("LRMCompatAdmin");require(p!=null,"Synthetic chest actor disconnected");return p;}
    private void login(PlayerEvent.PlayerLoggedInEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        try{
            check(p.getGameProfile().getName().equals("LRMCompatAdmin"),"Only the fixed synthetic actor joined");
            server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));server.getCommands().sendCommands(p);
            check(p.hasPermissions(2)&&p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"Level-2 operator uses ordinary Survival chest opening");
        }catch(Exception failure){fail(failure);}
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null||insideTick)return;
        insideTick=true;
        try{
            if(Files.exists(path("stop-server-"+PHASE+".json"))){server.halt(false);return;}
            if(completed)return;
            require(System.nanoTime()-began<900_000_000_000L,"Chest fixture exceeded fifteen minutes");
            if(!ready){
                if(++ticks<20)return;
                if(NESTED&&!prepareApprovedLowerPack())return;
                var service=ManagerService.get();service.catalog();
                if(RESTORE){
                    restoreReference=read("nested-restore-reference.json");
                    check(restoreReference.get("priorRunId").getAsString().equals("47031865430")
                            &&restoreReference.get("candidateSha256").getAsString().equals(System.getenv("LRM_EXPECTED_SHA256")),"Restore starts from the accepted exact-package synthetic rule and baseline evidence");
                    JsonArray rules=new JsonArray();service.rules().forEach(r->rules.add(r.toJson()));
                    check(rules.equals(restoreReference.getAsJsonObject("disabledSelected").getAsJsonObject("nestedSourceState").get("rules"))&&rules.size()==1,"Only the prior native nested-reference disable was recreated before launch");
                }else check(service.rules().isEmpty(),"Fresh fixture starts without overrides");
                originalLoot=originalHash("loot_table");originalRecipes=originalHash("recipe");recipeIds=recipeIds();
                if(NESTED){
                    check(service.catalog().sourcePack("loot_table",TARGET).equals("file/lrm-stack-lower"),"Nested reference comes from the unchanged approved lower pack");
                    originalChild=RuleEngine.hash(loadedTable(TABLE));originalControl=RuleEngine.hash(loadedTable(CONTROL));
                    reloadAtBaseline=ReloadWitness.STARTED.get();nestedState(RESTORE);
                    if(RESTORE){
                        verifyRules(true);
                        initialNestedState=new JsonObject();initialNestedState.addProperty("serverRevision",service.version());
                        initialNestedState.addProperty("ruleCount",service.rules().size());initialNestedState.add("nestedSourceState",nestedState(true));
                        JsonObject old=restoreReference.getAsJsonObject("disabledSelected");
                        check(originalLoot.equals(old.get("originalLootResourcesSha256").getAsString())
                                &&originalRecipes.equals(old.get("originalRecipeResourcesSha256").getAsString())
                                &&recipeIds.equals(old.get("loadedRecipeIdsSha256").getAsString()),"Approved original resources and recipe IDs match the reused native baseline");
                    }
                }
                var level=server.overworld();level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
                level.setDayTime(6000);level.setWeatherParameters(6000,0,false,false);
                for(int x=-6;x<=6;x++)for(int z=-3;z<=14;z++)level.setBlockAndUpdate(new BlockPos(x,63,z),Blocks.STONE_BRICKS.defaultBlockState());
                // Every container is placed before the edit and stays unresolved until native use.
                for(Case c:CASES){
                    check(level.isEmptyBlock(c.pos),"Fresh single chest position is initially air: "+c.id());
                    String command="setblock "+c.pos.getX()+" "+c.pos.getY()+" "+c.pos.getZ()+" minecraft:chest[facing=north]{LootTable:\""+c.source+"\",LootTableSeed:"+SEED+"L} replace";
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),command);
                    JsonObject row=metadata();row.addProperty("stage",c.id());row.addProperty("when","initial-setup");row.add("raw",unopened(c));unopened.add(row);
                }
                ready=true;JsonObject d=metadata();d.addProperty("ready",true);write("server-ready-"+PHASE+".json",d);
                if(RESTORE)report(false,null);
            }
            try(var stream=Files.list(ROOT)){
                for(Path p:stream.filter(x->x.getFileName().toString().startsWith("request-")&&x.toString().endsWith(".json")).sorted().toList()){
                    String name=p.getFileName().toString();if(processed.add(name))handle(read(name));
                }
            }
        }catch(Exception failure){fail(failure);}finally{insideTick=false;}
    }
    private void handle(JsonObject command)throws Exception{
        String id=command.get("id").getAsString(),op=command.get("operation").getAsString();
        require(id.matches(PHASE+"-[0-9]+"),"Unexpected fixture signal");
        JsonObject reply=metadata();reply.addProperty("ok",true);
        switch(op){
            case "chest_prepare" ->{
                var p=actor();check(setups==0&&p.getInventory().isEmpty(),"Empty synthetic inventory; no grants or item setup");
                check(p.getLuck()==0,"Matched chest context has zero player luck");initialInventory=inventory(p);setups++;
            }
            case "chest_approach" ->{
                check(setups==1&&active==null&&ordinal<CASES.size(),"One unopened container at a time");
                Case c=CASES.get(ordinal);check(command.get("stage").getAsString().equals(c.id()),"Ordered first-open case: "+c.id());
                verifyRules(c.disabled);retainedAndUnopened();
                var p=actor();check(p.containerMenu==p.inventoryMenu,"Prior native menu is closed before approaching next chest");
                active=c;JsonObject row=metadata();row.addProperty("stage",c.id());row.addProperty("when","immediately-before-native-open");
                row.add("raw",unopened(c));unopened.add(row);reply.add("unopened",row);
                p.connection.teleport(c.pos.getX()+0.5,64,c.pos.getZ()-2.5,0,20);p.fallDistance=0;
                report(false,null);
            }
            case "chest_observe" ->{
                check(active!=null&&command.get("stage").getAsString().equals(active.id()),"Observation matches native first-open target");
                check(opens.size()==ordinal+1,"Exactly one real server container-open event arrived");
                var p=actor();check(p.containerMenu instanceof ChestMenu&&p.containerMenu.getSlot(0).container==chest(active),"Actual server menu is backed by the expected chest block entity");
                JsonObject s=resolved(active);JsonArray menu=new JsonArray();for(int i=0;i<27;i++)menu.add(stack(p.containerMenu.getSlot(i).getItem()));
                check(s.get("slots").equals(menu),"Real server container slots match block contents: "+active.id());
                check(initialInventory.equals(inventory(p))&&p.containerMenu.getCarried().isEmpty(),"Chest open and manager edits preserve empty inventory/cursor");
                validateContents(active,s);verifyRules(active.disabled);
                s.addProperty("inventorySha256",inventory(p));s.add("carried",stack(p.containerMenu.getCarried()));
                s.addProperty("ruleCount",ManagerService.get().rules().size());s.addProperty("serverRevision",ManagerService.get().version());
                s.addProperty("originalLootResourcesSha256",originalHash("loot_table"));s.addProperty("originalRecipeResourcesSha256",originalHash("recipe"));s.addProperty("loadedRecipeIdsSha256",recipeIds());
                if(NESTED)s.add("nestedSourceState",nestedState(active.disabled));
                JsonObject row=metadata();row.addProperty("stage",active.id());row.add("state",s);states.add(row);reply.add("state",s);
                retained.put(active.id(),s.deepCopy());ordinal++;active=null;retainedAndUnopened();report(false,null);
            }
            case "chest_finish" ->{
                check(ordinal==CASES.size()&&opens.size()==CASES.size()&&active==null,"All declared fresh native first-open cases completed exactly once");
                check(actor().containerMenu==actor().inventoryMenu&&initialInventory.equals(inventory(actor())),"Final native menu closed and player inventory unchanged");
                verifyRules(NESTED&&!RESTORE);retainedAndUnopened();completed=true;report(true,null);
            }
            default ->throw new IllegalArgumentException("Unsupported chest fixture operation");
        }
        write("response-"+id+".json",reply);
    }
    private void opened(PlayerContainerEvent.Open event){
        if(!(event.getEntity() instanceof ServerPlayer))return;
        try{
            check(active!=null&&!completed&&opens.size()==ordinal,"Expected exactly one ordinary server container-open event");
            check(event.getContainer() instanceof ChestMenu&&event.getContainer().getSlot(0).container==chest(active),"Native open event identifies expected chest block entity");
            check(!raw(active).contains("LootTable"),"Native first open consumed the unresolved loot-table reference");
            JsonObject d=metadata();d.addProperty("stage",active.id());d.addProperty("eventClass",event.getClass().getName());
            d.addProperty("menuClass",event.getContainer().getClass().getName());d.addProperty("lootTableConsumed",true);d.add("position",position(active.pos));opens.add(d);
        }catch(Exception failure){fail(failure);}
    }
    private ChestBlockEntity chest(Case c){var be=server.overworld().getBlockEntity(c.pos);require(be instanceof ChestBlockEntity,"Expected ordinary single chest");return (ChestBlockEntity)be;}
    // Saving NBT only checks the unresolved table reference. Do not query isEmpty/getItem/getItems here.
    private CompoundTag raw(Case c){return chest(c).saveWithoutMetadata(server.registryAccess());}
    private JsonObject unopened(Case c)throws Exception{
        CompoundTag tag=raw(c);
        check(tag.contains("LootTable")&&tag.getString("LootTable").equals(c.source)&&tag.getLong("LootTableSeed")==SEED&&!tag.contains("Items"),"Unopened NBT retains exact table/nonzero seed and no resolved items: "+c.id());
        JsonObject d=new JsonObject();d.addProperty("lootTable",tag.getString("LootTable"));d.addProperty("lootTableSeed",tag.getLong("LootTableSeed"));
        d.addProperty("hasResolvedItems",tag.contains("Items"));d.addProperty("nbtSha256",hash(tag.toString().getBytes(StandardCharsets.UTF_8)));d.add("position",position(c.pos));return d;
    }
    private JsonObject resolved(Case c){
        check(!raw(c).contains("LootTable"),"Only already opened containers may have their items inspected: "+c.id());
        JsonObject d=new JsonObject();JsonArray slots=new JsonArray();Map<String,Integer> counts=new TreeMap<>();counts.put("minecraft:diamond",0);counts.put("minecraft:emerald",0);
        for(int i=0;i<27;i++){
            ItemStack s=chest(c).getItem(i);slots.add(stack(s));if(!s.isEmpty()){
                String key=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();require(counts.containsKey(key),"Unexpected item from approved table");counts.merge(key,s.getCount(),Integer::sum);
            }
        }
        d.add("slots",slots);d.add("counts",GSON.toJsonTree(counts));d.addProperty("slotsSha256",RuleEngine.hash(slots));
        d.addProperty("lootTableConsumed",true);d.addProperty("table",c.source);d.addProperty("seed",SEED);d.add("position",position(c.pos));return d;
    }
    private void validateContents(Case c,JsonObject s){
        var counts=s.getAsJsonObject("counts");int diamond=counts.get("minecraft:diamond").getAsInt(),emerald=counts.get("minecraft:emerald").getAsInt();
        if(c.source.equals(TARGET)){
            if(NESTED){
                check(diamond+emerald==(c.disabled?0:3),c.disabled?"Disabled nested reference produces an empty fresh chest":"Eligible nested reference delivers exactly three child-table items");
            }else{
                check(diamond+emerald==3,"Exactly three selected-table rolls reached the actual chest");
                if(c.disabled)check(diamond==0&&emerald==3,"Disabled diamond source produces only three emeralds in a fresh chest");
                else check(diamond>0,"Matched selected chest provides a positive diamond control");
            }
            if(c.stage.equals("restored"))check(s.get("slots").equals(baseline(true).get("slots")),"Restoration reproduces all 27 baseline slots for the same table and seed");
        }else{
            check(diamond==1&&emerald==0,"Unaffected table still generates one diamond in each fresh control chest");
            if(!c.stage.equals("baseline"))check(s.get("slots").equals(baseline(false).get("slots")),"Control chest matches all 27 baseline slots for the same table and seed");
        }
    }
    private JsonObject baseline(boolean selected){return RESTORE?restoreReference.getAsJsonObject(selected?"baselineSelected":"baselineControl"):retained.get(selected?"baseline-selected":"baseline-control");}
    private void retainedAndUnopened()throws Exception{
        for(Case c:CASES){
            if(retained.containsKey(c.id()))check(resolved(c).get("slots").equals(retained.get(c.id()).get("slots")),"Previously opened contents retained without item movement: "+c.id());
            else if(active==null||!active.id().equals(c.id()))unopened(c);
        }
    }
    private void verifyRules(boolean disabled)throws Exception{
        var service=ManagerService.get();check(service.rules().size()==(disabled?1:0),"Only requested source override exists at this stage");
        for(var r:service.rules())check(r.domain().equals("loot_table")&&r.source().equals(TARGET)&&r.path().equals(ENTRY)&&r.action().equals("disable"),"Only the exact requested source entry is disabled");
        check(originalLoot.equals(originalHash("loot_table"))&&originalRecipes.equals(originalHash("recipe"))&&recipeIds.equals(recipeIds()),"Original loot/recipe resources and all loaded recipes are unchanged");
        var locked=ManagerService.class.getDeclaredField("lockedReason");locked.setAccessible(true);
        Path rules=FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager/rules.json");
        check(!service.busy()&&((String)locked.get(service)).isBlank()&&!Files.exists(rules.resolveSibling("pending.json")),"Manager reload is fully settled without lock or pending transaction");
        if(Files.exists(rules)){
            var persisted=JsonParser.parseString(Files.readString(rules)).getAsJsonObject().getAsJsonArray("rules");
            var expected=new JsonArray();service.rules().forEach(r->expected.add(r.toJson()));check(persisted.equals(expected),"Saved and loaded source rules agree");
        }else check(service.rules().isEmpty(),"Absent initial rule file is an empty state");
        if(NESTED)nestedState(disabled);
    }
    private boolean prepareApprovedLowerPack(){
        if(!packSelectionChecked){
            server.getPackRepository().reload();
            String pack="file/lrm-stack-lower";
            check(server.getPackRepository().getAvailableIds().contains(pack),"Approved existing lower pack is available");
            var selected=new ArrayList<String>(server.getPackRepository().getSelectedIds());
            check(selected.stream().noneMatch(p->p.startsWith("file/lrm-stack-")&&!p.equals(pack)),"No upper or conditional fixture layer is active");
            packSelectionChecked=true;
            if(!selected.contains(pack)){selected.add(pack);packSelection=server.reloadResources(selected);return false;}
        }
        if(packSelection!=null){
            if(!packSelection.isDone()||ReloadWitness.ACTIVE.get()!=0||ServerReloads.active(server)||ManagerService.get().busy())return false;
            packSelection.join();
        }
        return true;
    }
    private JsonObject loadedTable(String id){
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        var table=server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));
        return LootTable.DIRECT_CODEC.encodeStart(ops,table).getOrThrow().getAsJsonObject();
    }
    private JsonObject nestedState(boolean disabled){
        var service=ManagerService.get();JsonObject table=loadedTable(TARGET),entry=RuleEngine.entry(table,ENTRY);
        check(entry.get("type").getAsString().equals("minecraft:loot_table")&&entry.get("value").getAsString().equals(TABLE),"Actual loaded entry still references the approved shared child table");
        int weight=entry.has("weight")?entry.get("weight").getAsInt():1,quality=entry.has("quality")?entry.get("quality").getAsInt():0;
        check(weight==(disabled?0:1)&&quality==0,"Actual nested reference has the expected loaded weight and quality");
        String child=RuleEngine.hash(loadedTable(TABLE)),control=RuleEngine.hash(loadedTable(CONTROL));
        check(child.equals(originalChild)&&control.equals(originalControl),"Shared child and independent control tables are unchanged");
        check(ReloadWitness.ACTIVE.get()==0&&!ServerReloads.active(server)&&ReloadWitness.STARTED.get()-reloadAtBaseline==(RESTORE?(disabled?0:1):(disabled?1:0)),"Exactly one settled manager reload applies the single nested edit");
        if(RESTORE){
            var prior=restoreReference.getAsJsonObject(disabled?"disabledSelected":"baselineSelected").getAsJsonObject("nestedSourceState");
            check(RuleEngine.hash(table).equals(prior.get("loadedTableSha256").getAsString())
                    &&child.equals(prior.get("childLoadedTableSha256").getAsString())
                    &&control.equals(prior.get("controlLoadedTableSha256").getAsString()),"Actual parent, shared child and control match the accepted disabled or baseline runtime hashes");
        }
        JsonObject d=new JsonObject();d.addProperty("source",TARGET);d.addProperty("path",ENTRY);d.add("loadedEntry",entry.deepCopy());
        d.addProperty("weight",weight);d.addProperty("quality",quality);d.addProperty("loadedTableSha256",RuleEngine.hash(table));
        d.addProperty("childLoadedTableSha256",child);d.addProperty("controlLoadedTableSha256",control);
        d.addProperty("sourcePack",service.catalog().sourcePack("loot_table",TARGET));
        d.addProperty("originalNestedSha256",RuleEngine.hash(service.catalog().original("loot_table",TARGET)));
        d.addProperty("nativeReloadsSinceBaseline",ReloadWitness.STARTED.get()-reloadAtBaseline);
        JsonArray rules=new JsonArray();service.rules().forEach(r->rules.add(r.toJson()));d.add("rules",rules);return d;
    }
    private String originalHash(String domain){return RuleEngine.hash(GSON.toJsonTree(new TreeMap<>(ManagerService.get().catalog().originals(domain))));}
    private String recipeIds(){Set<String> ids=new TreeSet<>();server.getRecipeManager().getRecipes().forEach(r->ids.add(r.id().toString()));return RuleEngine.hash(GSON.toJsonTree(ids));}
    private static String inventory(ServerPlayer p)throws Exception{return hash(p.getInventory().save(new ListTag()).toString().getBytes(StandardCharsets.UTF_8));}
    private static JsonObject stack(ItemStack s){JsonObject d=new JsonObject();d.addProperty("item",s.isEmpty()?"minecraft:air":BuiltInRegistries.ITEM.getKey(s.getItem()).toString());d.addProperty("count",s.getCount());return d;}
    private static JsonArray position(BlockPos p){JsonArray d=new JsonArray();d.add(p.getX());d.add(p.getY());d.add(p.getZ());return d;}
    private void report(boolean passed,Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",passed);d.addProperty("complete",passed);d.add("checks",checks);d.add("unopenedWitnesses",unopened);d.add("containerOpenEvents",opens);d.add("states",states);
        d.addProperty("fixtureSetups",setups);d.addProperty("fixtureInventoryGrants",0);d.addProperty("directLootGenerationCalls",0);d.addProperty("matchedLootSeed",SEED);
        d.addProperty("scope",RESTORE?"One native Restore original and Apply removes the recreated accepted synthetic parent override; two fresh first opens match reused baseline; no disable matrix or persistence retest":NESTED?"Four distinct fresh single chests before/after one native nested-reference disable; no restart, rollback or child-table edit":"Six distinct fresh single chests placed before edits; real client first use resolves existing approved tables; all opened contents retained");
        if(RESTORE&&initialNestedState!=null)d.add("initialNestedState",initialNestedState.deepCopy());
        d.addProperty("editedSource",TARGET);
        d.addProperty("matchingAssumptions","Same nonzero seed 42, same selected/control table per group, same zero-luck Survival player; approved tables contain no conditions, functions or position dependencies; no seed search");
        if(failure!=null)d.addProperty("failure",failure.toString());write("server-"+PHASE+".json",d);
    }
    private void fail(Throwable failure){completed=true;System.err.println("LRM_NATIVE_CHEST_FAILURE "+failure);try{report(false,failure);}catch(Exception ignored){}}
}
