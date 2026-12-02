package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.core.RuleEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Read-only crafting witnesses after one explicit synthetic Survival inventory setup.
 * Recipe edits and every subsequent item movement arrive through the real client. */
public final class CraftingServerDriver {
    private MinecraftServer server;
    private int ticks,ordinal,setupCount;
    private boolean ready,completed;
    private final long began=System.nanoTime();
    private final Set<String> processed=new HashSet<>();
    private final JsonArray checks=new JsonArray(),states=new JsonArray(),crafted=new JsonArray();
    private String originalResources,otherRecipes,controlRecipe,controlHash,lastInventory;
    private String activeGrid="";
    private record Expected(String stage,int echo,int iron,int diamond,int nuggets,int events,
                            String input,int output,boolean disabled){}
    private static final List<Expected> EXPECTED=List.of(
        new Expected("baseline-selected-grid",2,3,0,0,0,"echo_shard",1,false),
        new Expected("baseline-selected-taken",1,3,1,0,1,"",0,false),
        new Expected("baseline-control-grid",1,3,1,0,1,"iron_ingot",9,false),
        new Expected("baseline-control-taken",1,2,1,9,2,"",0,false),
        new Expected("recipe-disabled",1,2,1,9,2,"",0,true),
        new Expected("disabled-selected-grid",1,2,1,9,2,"echo_shard",0,true),
        new Expected("disabled-selected-click",1,2,1,9,2,"echo_shard",0,true),
        new Expected("disabled-selected-returned",1,2,1,9,2,"",0,true),
        new Expected("disabled-control-grid",1,2,1,9,2,"iron_ingot",9,true),
        new Expected("disabled-control-taken",1,1,1,18,3,"",0,true),
        new Expected("recipe-restored",1,1,1,18,3,"",0,false),
        new Expected("restored-selected-grid",1,1,1,18,3,"echo_shard",1,false),
        new Expected("restored-selected-taken",0,1,2,18,4,"",0,false),
        new Expected("restored-control-grid",0,1,2,18,4,"iron_ingot",9,false),
        new Expected("restored-control-taken",0,0,2,27,5,"",0,false));

    public CraftingServerDriver(){
        require(PHASE.equals("crafting"),"Crafting driver used outside its phase");
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->server=e.getServer());
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::crafted);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{
            try{JsonObject d=metadata();d.addProperty("normalServerStoppedEvent",true);write("server-stopped-crafting.json",d);}
            catch(Exception failure){System.err.println("LRM_CRAFT_STOP_REPORT_FAILED "+failure);}
        });
    }
    private void check(boolean value,String message){require(value,message);checks.add(message);}
    private ServerPlayer actor(){
        ServerPlayer p=server.getPlayerList().getPlayerByName("LRMCompatAdmin");
        require(p!=null,"Synthetic crafting actor disconnected");return p;
    }
    private void login(PlayerEvent.PlayerLoggedInEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        try{
            check(p.getGameProfile().getName().equals("LRMCompatAdmin"),"Only the fixed synthetic profile joined");
            server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(),2,false));
            server.getCommands().sendCommands(p);
            check(p.hasPermissions(2)&&p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"Level-2 admin uses ordinary Survival crafting");
        }catch(Exception failure){fail(failure);}
    }
    private void crafted(PlayerEvent.ItemCraftedEvent event){
        if(!(event.getEntity() instanceof ServerPlayer))return;
        try{
            require(setupCount==1&&!completed,"Unexpected craft outside the fixture sequence");
            JsonObject d=metadata();d.addProperty("afterObservedGrid",activeGrid);
            d.add("output",stack(event.getCrafting()));crafted.add(d);
        }catch(Exception failure){fail(failure);}
    }
    private void tick(ServerTickEvent.Post event){
        if(server==null)return;
        if(Files.exists(path("stop-server-crafting.json"))){server.halt(false);return;}
        if(completed)return;
        try{
            require(System.nanoTime()-began<900_000_000_000L,"Crafting fixture exceeded fifteen minutes");
            if(!ready){
                if(++ticks<20)return;
                var service=ManagerService.get();service.catalog();
                check(service.rules().isEmpty(),"Fresh fixture starts without manager overrides");
                originalResources=resourceHash();otherRecipes=otherRecipeHash();
                var input=CraftingInput.of(1,1,List.of(new ItemStack(Items.IRON_INGOT)));
                var control=server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,server.overworld()).orElseThrow();
                var output=control.value().assemble(input,server.registryAccess());
                check(control.id().getNamespace().equals("minecraft")&&output.is(Items.IRON_NUGGET)&&output.getCount()==9,
                        "Unrelated positive control is the actual vanilla iron-ingot to nine nuggets recipe");
                controlRecipe=control.id().toString();controlHash=RuleEngine.hash(service.catalog().original("recipe",controlRecipe));
                var level=server.overworld();
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
                level.setDayTime(6000);level.setWeatherParameters(6000,0,false,false);
                for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++)level.setBlockAndUpdate(new BlockPos(x,63,z),Blocks.STONE_BRICKS.defaultBlockState());
                ready=true;JsonObject d=metadata();d.addProperty("ready",true);write("server-ready-crafting.json",d);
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
        require(id.matches("crafting-[0-9]+"),"Unexpected fixture signal");
        JsonObject reply=metadata();reply.addProperty("ok",true);
        switch(op){
            case "craft_prepare" ->{
                var p=actor();check(setupCount==0&&p.getInventory().isEmpty(),"Only one explicit setup of an empty synthetic inventory");
                p.teleportTo(0.5,64,0.5);p.setYRot(0);p.setXRot(10);p.fallDistance=0;
                // These five ordinary vanilla ingredients exist only in this approved disposable fixture.
                p.getInventory().setItem(0,new ItemStack(Items.ECHO_SHARD,2));
                p.getInventory().setItem(1,new ItemStack(Items.IRON_INGOT,3));
                setupCount++;p.inventoryMenu.broadcastChanges();
                reply.add("setup",snapshot(p));
            }
            case "craft_observe" ->{
                require(ordinal<EXPECTED.size(),"Too many crafting observations");
                Expected e=EXPECTED.get(ordinal);check(e.stage.equals(command.get("stage").getAsString()),"Ordered native crafting stage: "+e.stage);
                JsonObject s=snapshot(actor());validate(e,s);
                JsonObject row=metadata();row.addProperty("stage",e.stage);row.add("state",s);states.add(row);
                if(e.stage.endsWith("-grid"))activeGrid=e.stage;
                lastInventory=s.get("inventorySha256").getAsString();ordinal++;
                reply.add("state",s);report(false,null);
            }
            case "craft_finish" ->{
                check(ordinal==EXPECTED.size()&&setupCount==1,"All fifteen native crafting observations completed with one setup");
                check(crafted.size()==5,"Exactly five server crafting events; disabled attempt produced none");
                String[] expectedItems={"minecraft:diamond","minecraft:iron_nugget","minecraft:iron_nugget","minecraft:diamond","minecraft:iron_nugget"};
                int[] expectedCounts={1,9,9,1,9};
                for(int i=0;i<5;i++){
                    JsonObject output=crafted.get(i).getAsJsonObject().getAsJsonObject("output");
                    check(output.get("item").getAsString().equals(expectedItems[i])&&output.get("count").getAsInt()==expectedCounts[i],"Actual server crafting event output/count "+i);
                }
                completed=true;report(true,null);
            }
            default ->throw new IllegalArgumentException("Unsupported crafting fixture operation");
        }
        write("response-"+id+".json",reply);
    }
    private void validate(Expected e,JsonObject s)throws Exception{
        var counts=s.getAsJsonObject("ownedCounts");
        check(counts.get("minecraft:echo_shard").getAsInt()==e.echo&&counts.get("minecraft:iron_ingot").getAsInt()==e.iron
                &&counts.get("minecraft:diamond").getAsInt()==e.diamond&&counts.get("minecraft:iron_nugget").getAsInt()==e.nuggets,
                "Exact ingredient consumption and owned outputs: "+e.stage);
        JsonObject grid=s.getAsJsonArray("grid").get(0).getAsJsonObject(),result=s.getAsJsonObject("result");
        check(grid.get("item").getAsString().equals(e.input.isEmpty()?"minecraft:air":"minecraft:"+e.input)
                &&grid.get("count").getAsInt()==(e.input.isEmpty()?0:1),"Real server crafting input: "+e.stage);
        String output=e.output==0?"minecraft:air":e.input.equals("echo_shard")?"minecraft:diamond":"minecraft:iron_nugget";
        check(result.get("item").getAsString().equals(output)&&result.get("count").getAsInt()==e.output,"Authoritative result slot: "+e.stage);
        check(s.getAsJsonObject("carried").get("count").getAsInt()==0&&crafted.size()==e.events,"No phantom cursor output or duplicate craft: "+e.stage);
        for(int i=1;i<4;i++)check(s.getAsJsonArray("grid").get(i).getAsJsonObject().get("count").getAsInt()==0,"Other crafting grid slot remains empty");
        var service=ManagerService.get();
        check(s.get("recipeLoaded").getAsBoolean()!=e.disabled&&service.rules().size()==(e.disabled?1:0),"Server recipe availability and rule count: "+e.stage);
        for(var rule:service.rules())check(rule.domain().equals("recipe")&&rule.source().equals(RECIPE)&&rule.action().equals("disable"),"Only requested recipe has an override");
        check(originalResources.equals(resourceHash())&&otherRecipes.equals(otherRecipeHash()),"All unrelated loaded recipe IDs and original recipe JSON remain unchanged");
        check(server.getRecipeManager().byKey(ResourceLocation.parse(controlRecipe)).isPresent()
                &&controlHash.equals(RuleEngine.hash(service.catalog().original("recipe",controlRecipe))),"Unrelated vanilla recipe identity and source hash preserved");
        var locked=ManagerService.class.getDeclaredField("lockedReason");locked.setAccessible(true);
        check(!service.busy()&&((String)locked.get(service)).isBlank()&&!Files.exists(rulesPath().resolveSibling("pending.json")),"Recipe edit is fully settled without pending transaction");
        if(Files.exists(rulesPath())){
            var persisted=JsonParser.parseString(Files.readString(rulesPath())).getAsJsonObject().getAsJsonArray("rules");
            var expected=new JsonArray();service.rules().forEach(r->expected.add(r.toJson()));
            check(persisted.equals(expected),"Saved and loaded recipe overrides agree");
        }else check(service.rules().isEmpty(),"Absent rule file is an empty initial state");
        if(e.stage.equals("recipe-disabled")||e.stage.equals("recipe-restored"))
            check(lastInventory.equals(s.get("inventorySha256").getAsString()),"Manager edit itself did not grant or consume items: "+e.stage);
    }
    private Path rulesPath(){return FMLPaths.CONFIGDIR.get().resolve("loot_recipe_manager/rules.json");}
    private String resourceHash(){return RuleEngine.hash(GSON.toJsonTree(new TreeMap<>(ManagerService.get().catalog().originals("recipe"))));}
    private String otherRecipeHash(){
        Set<String> ids=new TreeSet<>();server.getRecipeManager().getRecipes().forEach(r->{if(!r.id().toString().equals(RECIPE))ids.add(r.id().toString());});
        return RuleEngine.hash(GSON.toJsonTree(ids));
    }
    private JsonObject snapshot(ServerPlayer p)throws Exception{
        check(p.containerMenu==p.inventoryMenu&&p.gameMode.getGameModeForPlayer()==GameType.SURVIVAL,"Real Survival inventory crafting menu is authoritative");
        JsonObject d=new JsonObject();Map<String,Integer> counts=new TreeMap<>();
        for(String id:List.of("echo_shard","iron_ingot","diamond","iron_nugget"))counts.put("minecraft:"+id,0);
        for(int i=0;i<p.getInventory().getContainerSize();i++)count(counts,p.getInventory().getItem(i));
        JsonArray grid=new JsonArray();for(int i=1;i<=4;i++){var s=p.inventoryMenu.getSlot(i).getItem();grid.add(stack(s));count(counts,s);}
        count(counts,p.inventoryMenu.getCarried());d.add("ownedCounts",GSON.toJsonTree(counts));d.add("grid",grid);
        d.add("carried",stack(p.inventoryMenu.getCarried()));d.add("result",stack(p.inventoryMenu.getSlot(0).getItem()));
        d.addProperty("inventorySha256",hash(p.getInventory().save(new ListTag()).toString().getBytes(StandardCharsets.UTF_8)));
        d.addProperty("recipeLoaded",server.getRecipeManager().byKey(ResourceLocation.parse(RECIPE)).isPresent());
        d.addProperty("otherRecipeIdsSha256",otherRecipeHash());d.addProperty("originalRecipeResourcesSha256",resourceHash());
        d.addProperty("controlRecipe",controlRecipe);d.addProperty("controlRecipeOriginalHash",controlHash);
        d.addProperty("ruleCount",ManagerService.get().rules().size());d.addProperty("serverRevision",ManagerService.get().version());
        d.addProperty("craftEvents",crafted.size());return d;
    }
    private static void count(Map<String,Integer> counts,ItemStack stack){
        if(stack.isEmpty())return;String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        require(counts.containsKey(id),"Unexpected inventory item in disposable crafting fixture");counts.merge(id,stack.getCount(),Integer::sum);
    }
    private static JsonObject stack(ItemStack stack){JsonObject d=new JsonObject();d.addProperty("item",stack.isEmpty()?"minecraft:air":BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());d.addProperty("count",stack.getCount());return d;}
    private void report(boolean passed,Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",passed);d.addProperty("complete",passed);d.add("checks",checks);d.add("states",states);d.add("craftingEvents",crafted);
        d.addProperty("fixtureInventorySetups",setupCount);d.addProperty("scope","One synthetic Survival inventory setup; all later item changes use vanilla native clicks over TCP; rule edits use the production manager");
        if(failure!=null)d.addProperty("failure",failure.toString());write("server-crafting.json",d);
    }
    private void fail(Throwable failure){completed=true;System.err.println("LRM_NATIVE_CRAFT_FAILURE "+failure);try{report(false,failure);}catch(Exception ignored){}}
}
