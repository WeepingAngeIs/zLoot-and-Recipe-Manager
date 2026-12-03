package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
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
    private static final String CONTROL=ID+":unrelated";
    private record Case(String stage,String source,BlockPos pos,boolean disabled){
        String id(){return stage+"-"+(source.equals(TABLE)?"selected":"control");}
    }
    private static final List<Case> CASES=List.of(
        new Case("baseline",TABLE,new BlockPos(-3,64,3),false),new Case("baseline",CONTROL,new BlockPos(3,64,3),false),
        new Case("disabled",TABLE,new BlockPos(-3,64,7),true),new Case("disabled",CONTROL,new BlockPos(3,64,7),true),
        new Case("restored",TABLE,new BlockPos(-3,64,11),false),new Case("restored",CONTROL,new BlockPos(3,64,11),false));
    private MinecraftServer server;
    private int ticks,ordinal,setups;
    private boolean ready,completed;
    private Case active;
    private final long began=System.nanoTime();
    private final Set<String> processed=new HashSet<>();
    private final Map<String,JsonObject> retained=new LinkedHashMap<>();
    private final JsonArray checks=new JsonArray(),unopened=new JsonArray(),opens=new JsonArray(),states=new JsonArray();
    private String initialInventory,originalLoot,originalRecipes,recipeIds;

    public ChestServerDriver(){
        require(PHASE.equals("chests"),"Chest driver used outside its phase");
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::opened);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-chests.json",d);}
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
        if(server==null)return;
        if(Files.exists(path("stop-server-chests.json"))){server.halt(false);return;}
        if(completed)return;
        try{
            require(System.nanoTime()-began<900_000_000_000L,"Chest fixture exceeded fifteen minutes");
            if(!ready){
                if(++ticks<20)return;
                var service=ManagerService.get();service.catalog();check(service.rules().isEmpty(),"Fresh fixture starts without overrides");
                originalLoot=originalHash("loot_table");originalRecipes=originalHash("recipe");recipeIds=recipeIds();
                var level=server.overworld();level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
                level.setDayTime(6000);level.setWeatherParameters(6000,0,false,false);
                for(int x=-6;x<=6;x++)for(int z=-3;z<=14;z++)level.setBlockAndUpdate(new BlockPos(x,63,z),Blocks.STONE_BRICKS.defaultBlockState());
                // All six containers are placed before the first edit; each remains a table reference until native use.
                for(Case c:CASES){
                    check(level.isEmptyBlock(c.pos),"Fresh single chest position is initially air: "+c.id());
                    String command="setblock "+c.pos.getX()+" "+c.pos.getY()+" "+c.pos.getZ()+" minecraft:chest[facing=north]{LootTable:\""+c.source+"\",LootTableSeed:"+SEED+"L} replace";
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),command);
                    JsonObject row=metadata();row.addProperty("stage",c.id());row.addProperty("when","initial-setup");row.add("raw",unopened(c));unopened.add(row);
                }
                ready=true;JsonObject d=metadata();d.addProperty("ready",true);write("server-ready-chests.json",d);
            }
            try(var stream=Files.list(ROOT)){
                for(Path p:stream.filter(x->x.getFileName().toString().startsWith("request-")&&x.toString().endsWith(".json")).sorted().toList()){
                    String name=p.getFileName().toString();if(processed.add(name))handle(read(name));
                }
            }
        }catch(Exception failure){fail(failure);}
    }
    private void handle(JsonObject command)throws Exception{
        String id=command.get("id").getAsString(),op=command.get("operation").getAsString();
        require(id.matches("chests-[0-9]+"),"Unexpected fixture signal");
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
                JsonObject row=metadata();row.addProperty("stage",active.id());row.add("state",s);states.add(row);reply.add("state",s);
                retained.put(active.id(),s.deepCopy());ordinal++;active=null;retainedAndUnopened();report(false,null);
            }
            case "chest_finish" ->{
                check(ordinal==6&&opens.size()==6&&active==null,"All six fresh native first-open cases completed exactly once");
                check(actor().containerMenu==actor().inventoryMenu&&initialInventory.equals(inventory(actor())),"Final native menu closed and player inventory unchanged");
                verifyRules(false);retainedAndUnopened();completed=true;report(true,null);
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
        if(c.source.equals(TABLE)){
            check(diamond+emerald==3,"Exactly three selected-table rolls reached the actual chest");
            if(c.disabled)check(diamond==0&&emerald==3,"Disabled diamond source produces only three emeralds in a fresh chest");
            else check(diamond>0,"Matched selected chest provides a positive diamond control");
            if(c.stage.equals("restored"))check(s.get("slots").equals(retained.get("baseline-selected").get("slots")),"Rollback reproduces all 27 baseline slots for the same table and seed");
        }else{
            check(diamond==1&&emerald==0,"Unaffected table still generates one diamond in each fresh control chest");
            if(!c.stage.equals("baseline"))check(s.get("slots").equals(retained.get("baseline-control").get("slots")),"Control chest matches all 27 baseline slots for the same table and seed");
        }
    }
    private void retainedAndUnopened()throws Exception{
        for(Case c:CASES){
            if(retained.containsKey(c.id()))check(resolved(c).get("slots").equals(retained.get(c.id()).get("slots")),"Previously opened contents retained without item movement: "+c.id());
            else if(active==null||!active.id().equals(c.id()))unopened(c);
        }
    }
    private void verifyRules(boolean disabled)throws Exception{
        var service=ManagerService.get();check(service.rules().size()==(disabled?1:0),"Only requested source override exists at this stage");
        for(var r:service.rules())check(r.domain().equals("loot_table")&&r.source().equals(TABLE)&&r.path().equals(ENTRY)&&r.action().equals("disable"),"Only exact selected diamond entry is disabled");
        check(originalLoot.equals(originalHash("loot_table"))&&originalRecipes.equals(originalHash("recipe"))&&recipeIds.equals(recipeIds()),"Original loot/recipe resources and all loaded recipes are unchanged");
        var locked=ManagerService.class.getDeclaredField("lockedReason");locked.setAccessible(true);
        Path rules=FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager/rules.json");
        check(!service.busy()&&((String)locked.get(service)).isBlank()&&!Files.exists(rules.resolveSibling("pending.json")),"Manager reload is fully settled without lock or pending transaction");
        if(Files.exists(rules)){
            var persisted=JsonParser.parseString(Files.readString(rules)).getAsJsonObject().getAsJsonArray("rules");
            var expected=new JsonArray();service.rules().forEach(r->expected.add(r.toJson()));check(persisted.equals(expected),"Saved and loaded source rules agree");
        }else check(service.rules().isEmpty(),"Absent initial rule file is an empty state");
    }
    private String originalHash(String domain){return RuleEngine.hash(GSON.toJsonTree(new TreeMap<>(ManagerService.get().catalog().originals(domain))));}
    private String recipeIds(){Set<String> ids=new TreeSet<>();server.getRecipeManager().getRecipes().forEach(r->ids.add(r.id().toString()));return RuleEngine.hash(GSON.toJsonTree(ids));}
    private static String inventory(ServerPlayer p)throws Exception{return hash(p.getInventory().save(new ListTag()).toString().getBytes(StandardCharsets.UTF_8));}
    private static JsonObject stack(ItemStack s){JsonObject d=new JsonObject();d.addProperty("item",s.isEmpty()?"minecraft:air":BuiltInRegistries.ITEM.getKey(s.getItem()).toString());d.addProperty("count",s.getCount());return d;}
    private static JsonArray position(BlockPos p){JsonArray d=new JsonArray();d.add(p.getX());d.add(p.getY());d.add(p.getZ());return d;}
    private void report(boolean passed,Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",passed);d.addProperty("complete",passed);d.add("checks",checks);d.add("unopenedWitnesses",unopened);d.add("containerOpenEvents",opens);d.add("states",states);
        d.addProperty("fixtureSetups",setups);d.addProperty("fixtureInventoryGrants",0);d.addProperty("directLootGenerationCalls",0);d.addProperty("matchedLootSeed",SEED);
        d.addProperty("scope","Six distinct fresh single chests placed before edits; real client first use resolves existing approved tables; all opened contents retained");
        d.addProperty("matchingAssumptions","Same nonzero seed 42, same selected/control table per group, same zero-luck Survival player; approved tables contain no conditions, functions or position dependencies; no seed search");
        if(failure!=null)d.addProperty("failure",failure.toString());write("server-chests.json",d);
    }
    private void fail(Throwable failure){completed=true;System.err.println("LRM_NATIVE_CHEST_FAILURE "+failure);try{report(false,failure);}catch(Exception ignored){}}
}
