package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import java.lang.reflect.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

/** Real dedicated connections. No ManagerService call or injected view exists in this client driver. */
@EventBusSubscriber(modid=CompatFiles.ID,value=Dist.CLIENT)
public final class DedicatedClientDriver {
    @FunctionalInterface private interface Action {void run()throws Exception;}
    @FunctionalInterface private interface Condition {boolean test()throws Exception;}
    private record Step(String name,Action action,Condition done){}
    private static final Minecraft MC=Minecraft.getInstance();
    private static final List<Step> STEPS=new ArrayList<>();
    private static final JsonArray CHECKS=new JsonArray(),CAPTURES=new JsonArray(),PLANNED=new JsonArray();
    private static final JsonArray STACK_STATES=new JsonArray();
    private static final JsonArray CRAFT_STATES=new JsonArray(),CONTAINER_CLICKS=new JsonArray();
    private static final JsonArray CHEST_STATES=new JsonArray(),CHEST_USES=new JsonArray();
    private static final JsonArray RESTART_EDITOR_STATES=new JsonArray();
    private static BlockPos chestTarget;
    private static String chestStage;
    private static final List<String> SYSTEM_MESSAGES=new ArrayList<>();
    private static final long STARTED=System.nanoTime();
    private static int index=-1,controlNumber,requestCount,openCount,mouseClicks,receivedViews;
    private static long stepStarted,nextAt;
    private static boolean booted,connected,started,done,disconnectCalled,normalReconnected;
    private static boolean insideTick;
    private static Object previousView,oldConnection;
    private static UUID owner;
    private static String initialInventory,originalBackup,controlId,applyMode,captureId,captureDescription;
    private static int captureFrames;
    private static volatile Throwable asynchronousFailure;
    private static final AtomicBoolean CAPTURE_DONE=new AtomicBoolean();
    private static Throwable terminalFailure;
    private static long panelSettledAt;
    private DedicatedClientDriver(){}
    private static void check(boolean b,String s){require(b,s);CHECKS.add(s);}
    private static void add(String name,Action a,Condition c){STEPS.add(new Step(name,a,c));}
    private static void instant(String name,Action a){add(name,a,()->true);}

    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        if(done||insideTick||!KIND.endsWith("client"))return;
        insideTick=true;
        try{
            guard();
            if(asynchronousFailure!=null){finish(new IllegalStateException("Native capture failed",asynchronousFailure));return;}
            if(terminalFailure!=null){
                if(CAPTURE_DONE.get()){recordCapture();finish(terminalFailure);}
                return;
            }
            require(System.nanoTime()-STARTED<600_000_000_000L,"Client fixture exceeded ten minutes");
            if(!booted){
                if(MC.getOverlay()!=null)return;
                if(MC.screen instanceof AccessibilityOnboardingScreen a){a.onClose();return;}
                if(!(MC.screen instanceof TitleScreen))return;
                MC.options.guiScale().set(2);MC.options.renderDistance().set(2);MC.options.bobView().set(false);MC.resizeDisplay();
                connect();booted=true;stepStarted=System.nanoTime();return;
            }
            if(!connected){
                require(System.nanoTime()-stepStarted<120_000_000_000L,"Dedicated connection did not reach play; screen="+screenName());
                if(!joined())return;
                verifyConnection();connected=true;initialInventory=inventory();owner=MC.player.getUUID();MC.setScreen(null);
                buildPlan();index=0;nextAt=System.nanoTime()+300_000_000L;return;
            }
            if(index>=STEPS.size()){finish(null);return;}
            if(System.nanoTime()<nextAt)return;
            Step step=STEPS.get(index);
            if(!started){stepStarted=System.nanoTime();step.action.run();started=true;}
            require(System.nanoTime()-stepStarted<90_000_000_000L,"Timed out at "+step.name+"; screen="+screenName());
            if(step.done.test()){
                CHECKS.add("Completed: "+step.name);index++;started=false;nextAt=System.nanoTime()+300_000_000L;
            }
        }catch(Throwable e){failWithCapture(e);}finally{insideTick=false;}
    }
    @SubscribeEvent public static void chat(ClientChatReceivedEvent event){
        String s=event.getMessage().getString();
        if(s.contains("Install Loot and Recipe Manager")||s.contains("Operator level 2"))SYSTEM_MESSAGES.add(s);
    }
    private static boolean joined(){return MC.player!=null&&MC.level!=null&&MC.getConnection()!=null&&MC.getOverlay()==null&&MC.player.tickCount>30;}
    private static void verifyConnection(){
        check(MC.getSingleplayerServer()==null,"No integrated server exists in this client process");
        var remote=MC.getConnection().getConnection().getRemoteAddress();
        check(remote instanceof InetSocketAddress&&((InetSocketAddress)remote).getAddress().isLoopbackAddress(),"Real loopback TCP connection to a separate dedicated-server process");
        check(MC.getWindow().getGuiScaledWidth()==640&&MC.getWindow().getGuiScaledHeight()==360,"Native 1280x720 window at GUI scale 2");
    }
    private static void connect()throws Exception{
        require(MC.level==null&&MC.getConnection()==null,"Connection must start from disconnected client");
        String address="127.0.0.1:25568";
        // Invoke the target's native ConnectScreen entry point, including its normal handshake.
        Method method=Arrays.stream(ConnectScreen.class.getMethods()).filter(m->m.getName().equals("startConnecting")
                &&Modifier.isStatic(m.getModifiers())&&m.getParameterCount()==6).findFirst().orElseThrow();
        method.invoke(null,new TitleScreen(),MC,ServerAddress.parseString(address),
                new ServerData("Disposable Loot Manager CI",address,ServerData.Type.OTHER),false,null);
    }
    private static void disconnect(){
        oldConnection=MC.getConnection();disconnectCalled=true;
        if(MC.level!=null)MC.level.disconnect();
        MC.disconnect(new TitleScreen());
    }
    private static void buildPlan(){
        if(PHASE.equals("nested-restore")){nestedRestorePlan();return;}
        if(PHASE.equals("nested-chests")){nestedChestPlan();return;}
        if(PHASE.startsWith("chest-")){chestRestartPlan();return;}
        if(PHASE.equals("chests")){chestPlan();return;}
        if(PHASE.equals("crafting")){craftingPlan();return;}
        if(PHASE.equals("panel")){panelPlan();return;}
        if(PHASE.startsWith("recovery-")){recoveryPlan();return;}
        if(PHASE.equals("stack")){stackPlan();return;}
        if(PHASE.equals("noaddon")){barePlan();return;}
        if(PHASE.equals("restart")){restartPlan();return;}
        require(PHASE.equals("edit"),"Unknown client phase");
        capture("00-dedicated-world","New disposable dedicated world, separate server JVM and actual TCP play connection");
        open();
        add("Search through native input and mouse",()->{
            ((EditBox)field(MC.screen,"search")).setValue("minecraft:diamond");click("Search");
        },()->response("search",false));
        capture("01-dedicated-search","Actual native Search mouse callback and server response over TCP");
        query("same-pool",request("pool","source",TABLE,"pool","0"),"pool");
        capture("02-dedicated-pool","Authoritative same-pool diamond and emerald entries over the dedicated connection");
        disableSource();
        query("disabled-entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        capture("03-dedicated-source-disabled","Selected source disabled through actual preview/apply mouse callbacks");
        query("recipe",request("recipe","source",RECIPE),"recipe");
        action("Preview disable recipe","preview",false);
        apply(false);
        query("disabled-recipe",request("recipe","source",RECIPE),"recipe");
        instant("Client recipe removed",()->check(!recipePresent(),"Client recipe synchronization removed disabled recipe"));
        capture("04-dedicated-recipe-disabled","Server recipe disable reflected in the real client's synchronized recipe manager");
        control("verify_disabled",()->{JsonObject c=new JsonObject();c.addProperty("backup",originalBackup);return c;});
        instant("Disconnect normally",DedicatedClientDriver::disconnect);
        add("Wait for disconnected state",()->{},()->disconnectCalled&&MC.level==null&&MC.getConnection()==null);
        add("Reconnect via native ConnectScreen",DedicatedClientDriver::connect,()->{
            if(!joined())return false;
            check(oldConnection!=MC.getConnection(),"Normal reconnect created a new client connection");
            check(owner.equals(MC.player.getUUID()),"Normal reconnect retained the synthetic owner");
            check(initialInventory.equals(inventory()),"Client inventory unchanged after normal reconnect");
            normalReconnected=true;MC.setScreen(null);return true;
        });
        open();
        query("reconnected-entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Disabled entry remains visible",()->check(view().toString().contains("disabled by manager"),"Authoritative disabled source visible after normal reconnect"));
        capture("05-normal-reconnect-entry","Persisted selected-source restriction after normal TCP disconnect and reconnect");
        query("reconnected-recipe",request("recipe","source",RECIPE),"recipe");
        instant("Reconnected client recipe absent",()->check(!recipePresent(),"Reconnected client received disabled recipe state"));
        capture("06-normal-reconnect-recipe","Recipe restriction synchronized on normal dedicated-server reconnect");
        control("verify_disabled",JsonObject::new);
        control("revoke_admin",JsonObject::new);
        add("Non-op request denied over TCP",()->send(request("search","query","diamond")),()->{
            if(isManagerScreen())return false;
            check(MC.level!=null&&MC.getConnection()!=null,"Permission denial keeps the ordinary player connected");
            MC.setScreen(new ChatScreen(""));return true;
        });
        capture("07-dedicated-permission-denied","Real connected non-op cannot retain the admin screen");
        control("restore_admin",JsonObject::new);
        open();
        concurrent("external-first","1","08-external-reload-settled");
        disableSource();
        concurrent("manager-first","2","09-manager-reload-settled");
        disableSource();
        control("verify_disabled",JsonObject::new);
        control("finish_phase",JsonObject::new);
        instant("Leave rules for a new server process",()->check(initialInventory.equals(inventory()),"No client inventory change during edit/reconnect/reload cases"));
        instant("Graceful client departure",DedicatedClientDriver::disconnect);
        add("Departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void chestRestartPlan(){
        require(Set.of("chest-save","chest-restart").contains(PHASE),"Unknown normal chest restart phase");
        boolean restarted=PHASE.equals("chest-restart");
        control("restart_prepare",JsonObject::new);
        add("Receive saved-world fixture position",()->{
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);MC.getToasts().clear();
            MC.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
        },()->Math.abs(MC.player.getX()-0.5)<0.05&&Math.abs(MC.player.getY()-64)<0.05&&Math.abs(MC.player.getZ()-0.5)<0.05);
        instant("Confirm empty ordinary Survival player",()->check(!MC.gameMode.hasInfiniteItems()&&MC.player.getInventory().isEmpty(),"No item grants in normal restart fixture"));
        open();query("Selected source in actual server editor",request("entry","source",TABLE,"path",ENTRY),"entry");
        if(!restarted){
            action("Preview disable entry","preview",false);apply(false);
            query("Saved selected-source override",request("entry","source",TABLE,"path",ENTRY),"entry");
        }
        String stage=restarted?"restarted-source":"saved-source";
        control("restart_snapshot",()->{JsonObject d=new JsonObject();d.addProperty("stage",stage);return d;});
        instant("Reconcile actual editor with saved server state: "+stage,()->{
            var reply=read("response-"+controlId+".json");var server=reply.getAsJsonObject("state");JsonObject v=view();
            check(v.get("mode").getAsString().equals("entry")&&v.toString().contains("disabled by manager"),"Native editor displays persisted selected-source restriction: "+stage);
            check(v.get("version").getAsLong()==server.get("serverRevision").getAsLong(),"Native editor revision matches actual server after save/restart");
            check(initialInventory.equals(inventory())&&inventory().equals(reply.get("inventorySha256").getAsString()),"Client/server empty inventory agrees after save/restart");
            JsonObject row=metadata();row.addProperty("stage",stage);row.add("selectedEntryView",v.deepCopy());row.add("serverState",server.deepCopy());row.addProperty("inventorySha256",inventory());RESTART_EDITOR_STATES.add(row);
        });
        capture(restarted?"01-restarted-source-entry":"00-saved-source-entry",
                restarted?"Actual native editor in a fresh client/server process shows the saved selected-entry restriction":"Actual native editor after saving one selected-entry disable; both fixture chests remain unopened");
        instant("Native Close leaves saved source restriction active",()->click("Close"));
        if(restarted){
            chestOpen("restart-selected",new BlockPos(-3,64,3),2,true);
            chestOpen("restart-control",new BlockPos(3,64,3),4,false);
        }
        control("restart_finish",JsonObject::new);
        instant("Inventory unchanged through narrow restart phase",()->check(initialInventory.equals(inventory()),"Normal restart verification preserves empty player inventory"));
        instant("Graceful normal restart client departure",DedicatedClientDriver::disconnect);
        add("Normal restart client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void chestPlan(){
        control("chest_prepare",JsonObject::new);
        instant("Prepare native chest view without inventory grants",()->{
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);MC.getToasts().clear();
            MC.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
            check(!MC.gameMode.hasInfiniteItems()&&MC.player.getInventory().isEmpty(),"Ordinary Survival player has empty hands and inventory");
        });
        chestRound("baseline",3,0);
        open();query("Existing approved selected chest entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        action("Preview disable entry","preview",false);apply(false);
        instant("Close editor after authoritative source disable",()->click("Close"));
        chestRound("disabled",7,3);
        open();action("Backups / rollback","backups",false);
        add("Choose original source backup with native mouse",()->clickRow(originalBackup+".json"),()->response("preview",false));
        apply(false);instant("Close editor after source rollback",()->click("Close"));
        chestRound("restored",11,6);
        control("chest_finish",JsonObject::new);
        instant("No item movement during native chest verification",()->check(initialInventory.equals(inventory()),"Player inventory stayed empty throughout all six native chest opens"));
        instant("Graceful chest client departure",DedicatedClientDriver::disconnect);
        add("Chest client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void chestRound(String phase,int z,int first){
        chestOpen(phase+"-selected",new BlockPos(-3,64,z),first,true);
        chestOpen(phase+"-control",new BlockPos(3,64,z),first+2,false);
    }
    private static void nestedChestPlan(){
        control("chest_prepare",JsonObject::new);
        instant("Prepare ordinary nested-chest gameplay",()->{
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);MC.getToasts().clear();
            MC.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
            check(!MC.gameMode.hasInfiniteItems()&&MC.player.getInventory().isEmpty(),"Nested case uses empty-handed Survival without item grants");
        });
        chestOpen("baseline-selected",new BlockPos(-3,64,3),0,false);
        chestOpen("baseline-control",new BlockPos(3,64,3),1,false);
        open();nestedSourceNavigation("original");
        instant("Review supported whole-reference scope",()->{
            JsonObject v=view();String text=v.toString();
            check(text.contains(ID+":stack_nested / "+ENTRY)&&text.contains("Scope: this whole nested-table reference")
                    &&text.contains("Selected source pack: file/lrm-stack-lower")&&v.getAsJsonObject("weightInput").get("value").getAsInt()==1,
                    "Actual editor identifies the supported nested reference, source pack and whole-reference scope");
            MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,-10000);
        });
        capture("02-nested-reference-entry","Original native nested-reference entry and its whole-child-output scope before editing");
        action("Preview disable entry","preview",false);
        instant("Review native nested disable before Apply",()->{
            String text=view().toString();
            check(text.contains("Whole nested reference: every child output is affected at this source")
                    &&text.contains("Before entry:")&&text.contains("After entry:")
                    &&text.contains("Other independent sources are not edited."),"Server preview explains exact parent scope and before/after entry");
            scrollBottom();
        });
        capture("03-nested-disable-preview","Native reviewed preview explains whole nested-reference effect before Apply; no child-table edit");
        apply(false);
        action("Search items","search",false);nestedSourceNavigation("disabled");
        instant("Confirm actual nested source disabled",()->{
            JsonObject v=view();check(v.toString().contains("disabled by manager")
                    &&v.getAsJsonObject("weightInput").get("value").getAsInt()==0,"Actual post-reload nested entry shows disabled and weight zero");
        });
        capture("04-nested-source-disabled","Actual native source state after one verified parent-reference disable and settled server reload");
        instant("Native Close returns to ordinary chest gameplay",()->click("Close"));
        chestOpen("disabled-selected",new BlockPos(-3,64,7),5,true);
        chestOpen("disabled-control",new BlockPos(3,64,7),7,false);
        control("chest_finish",JsonObject::new);
        instant("No inventory movement in nested case",()->check(initialInventory.equals(inventory()),"Native nested-reference edit and four first opens preserve empty inventory"));
        instant("Graceful nested client departure",DedicatedClientDriver::disconnect);
        add("Nested client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void nestedRestorePlan(){
        control("chest_prepare",JsonObject::new);
        instant("Prepare narrow native nested restoration",()->{
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);MC.getToasts().clear();
            MC.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
            check(!MC.gameMode.hasInfiniteItems()&&MC.player.getInventory().isEmpty(),"Restore case uses empty-handed Survival without item grants");
        });
        open();nestedSourceNavigation("accepted disabled reference");
        instant("Review actual disabled parent before restoration",()->{
            JsonObject v=view();String text=v.toString();
            check(text.contains(ID+":stack_nested / "+ENTRY)&&text.contains("disabled by manager")
                    &&text.contains("Selected source pack: file/lrm-stack-lower")&&v.getAsJsonObject("weightInput").get("value").getAsInt()==0,
                    "Native entry identifies the accepted disabled parent and exact source pack");
        });
        capture("00-disabled-reference","Original native entry for the accepted synthetic disabled reference; no new disable is performed");
        action("Preview restore original","preview",false);
        instant("Review parent restoration before native Apply",()->{
            String text=view().toString();
            check(text.contains("restore loot_table "+ID+":stack_nested "+ENTRY)
                    &&text.contains("Whole nested reference: every child output is affected at this source")
                    &&text.contains("Before entry:")&&text.contains("After entry:")
                    &&text.contains("Other independent sources are not edited."),"Native preview restores exactly the reviewed parent reference");
            scrollBottom();
        });
        capture("01-restore-preview","Native Restore original preview and reachable Apply for the parent reference, with whole-reference scope");
        apply(false);
        action("Search items","search",false);nestedSourceNavigation("restored reference");
        instant("Confirm native original behavior after settled reload",()->{
            JsonObject v=view();check(v.toString().contains("original datapack behavior")
                    &&v.getAsJsonObject("weightInput").get("value").getAsInt()==1,"Actual post-reload source reports original behavior and weight one");
        });
        capture("02-restored-reference","Actual server-authoritative restored parent after one native Apply and settled reload");
        instant("Native Close returns to restored chest gameplay",()->click("Close"));
        chestOpen("restored-selected",new BlockPos(-3,64,3),3,true);
        chestOpen("restored-control",new BlockPos(3,64,3),5,false);
        control("chest_finish",JsonObject::new);
        instant("Restoration preserves empty player inventory",()->check(initialInventory.equals(inventory()),"Native restore and two first opens preserve empty inventory"));
        instant("Graceful nested restore client departure",DedicatedClientDriver::disconnect);
        add("Nested restore client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void nestedSourceNavigation(String stage){
        add("Native diamond search for nested reference: "+stage,()->{nativeInput("search","minecraft:diamond");click("Search");},()->response("search",false));
        add("Native diamond item selection: "+stage,()->clickRow("Diamond. minecraft:diamond"),()->response("sources",false));
        add("Native nested source selection: "+stage,()->clickRow("chest loot: "+ID+":stack_nested"),()->response("entry",false));
    }
    private static void chestOpen(String stage,BlockPos target,int frame,boolean worldCapture){
        control("chest_approach",()->{JsonObject d=new JsonObject();d.addProperty("stage",stage);return d;});
        add("Receive position for fresh unopened chest: "+stage,()->{},()->MC.screen==null
                &&Math.abs(MC.player.getX()-(target.getX()+0.5))<0.05&&Math.abs(MC.player.getZ()-(target.getZ()-2.5))<0.05);
        instant("Aim native camera at ordinary chest: "+stage,()->{
            chestTarget=target;chestStage=stage;MC.player.setYRot(0);MC.player.yRotO=0;MC.player.setXRot(20);MC.player.xRotO=20;
        });
        add("Wait for renderer's real chest hit result: "+stage,()->{},()->chestTargeted());
        if(worldCapture)capture(String.format("%02d-%s-unopened-world",frame,stage.substring(0,stage.indexOf('-'))),
                "Original world view targeting a fresh closed chest; raw server NBT still references the approved table and seed: "+stage);
        add("Native use input opens actual chest: "+stage,()->{
            require(chestTargeted()&&MC.player.containerMenu==MC.player.inventoryMenu,"Actual world target and closed inventory required before use");
            var hit=(BlockHitResult)MC.hitResult;
            JsonObject d=metadata();d.addProperty("stage",stage);d.addProperty("inputPath","KeyMapping.click(options.keyUse.getKey())");
            d.addProperty("renderedHitResultUsed",true);d.addProperty("hitResultInjected",false);d.addProperty("directMenuOpen",false);
            d.add("position",chestPosition(hit.getBlockPos()));d.addProperty("face",hit.getDirection().getName());
            d.addProperty("distance",MC.player.getEyePosition().distanceTo(hit.getLocation()));CHEST_USES.add(d);
            KeyMapping.click(MC.options.keyUse.getKey());
        },()->{
            if(!(MC.screen instanceof ContainerScreen)||!(MC.player.containerMenu instanceof ChestMenu))return false;
            int count=0;for(int i=0;i<27;i++)count+=MC.player.containerMenu.getSlot(i).getItem().getCount();
            int expected=stage.endsWith("selected")?(PHASE.equals("nested-chests")&&stage.startsWith("disabled")?0:3):1;
            return count==expected;
        });
        control("chest_observe",()->{JsonObject d=new JsonObject();d.addProperty("stage",stage);return d;});
        instant("Match actual client/server chest contents: "+stage,()->{
            JsonObject client=chestState(),server=read("response-"+controlId+".json").getAsJsonObject("state");
            for(String key:List.of("slots","counts","inventorySha256","carried"))check(client.get(key).equals(server.get(key)),"Native chest client/server agreement "+stage+": "+key);
            check(initialInventory.equals(inventory()),"Native chest open does not change inventory: "+stage);
            JsonObject d=metadata();d.addProperty("stage",stage);d.add("state",client);CHEST_STATES.add(d);
        });
        capture(String.format("%02d-%s-open",worldCapture?frame+1:frame,stage),
                "Original native single-chest screen after real first use over TCP; dedicated-server contents matched all 27 slots: "+stage);
        add("Native Escape closes chest without moving items: "+stage,()->{
            require(MC.player.containerMenu.getCarried().isEmpty(),"Cursor must stay empty");
            check(MC.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE,0,0),"Native chest Escape accepted: "+stage);
        },()->MC.screen==null&&MC.player.containerMenu==MC.player.inventoryMenu);
    }
    private static boolean chestTargeted(){return MC.screen==null&&MC.hitResult instanceof BlockHitResult hit
            &&hit.getBlockPos().equals(chestTarget)&&MC.level.getBlockState(chestTarget).is(Blocks.CHEST);}
    private static JsonObject chestState()throws Exception{
        require(MC.screen instanceof ContainerScreen&&MC.player.containerMenu instanceof ChestMenu,"Actual native chest screen required");
        JsonObject d=new JsonObject();JsonArray slots=new JsonArray();Map<String,Integer> counts=new TreeMap<>();counts.put("minecraft:diamond",0);counts.put("minecraft:emerald",0);
        for(int i=0;i<27;i++){
            ItemStack s=MC.player.containerMenu.getSlot(i).getItem();slots.add(craftStack(s));
            if(!s.isEmpty()){String key=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();require(counts.containsKey(key),"Unexpected client chest item");counts.merge(key,s.getCount(),Integer::sum);}
        }
        d.add("slots",slots);d.add("counts",GSON.toJsonTree(counts));d.add("carried",craftStack(MC.player.containerMenu.getCarried()));d.addProperty("inventorySha256",inventory());
        d.addProperty("screenClass",MC.screen.getClass().getName());d.addProperty("menuClass",MC.player.containerMenu.getClass().getName());return d;
    }
    private static JsonArray chestPosition(BlockPos p){JsonArray d=new JsonArray();d.add(p.getX());d.add(p.getY());d.add(p.getZ());return d;}
    private static void craftingPlan(){
        control("craft_prepare",JsonObject::new);
        add("Receive one explicit synthetic Survival inventory setup",()->{
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            MC.getToasts().clear();
        },()->MC.gameMode!=null&&!MC.gameMode.hasInfiniteItems()
                &&MC.player.getInventory().getItem(0).is(Items.ECHO_SHARD)&&MC.player.getInventory().getItem(0).getCount()==2
                &&MC.player.getInventory().getItem(1).is(Items.IRON_INGOT)&&MC.player.getInventory().getItem(1).getCount()==3);
        craftingRound("baseline",true,0);
        open();query("Requested ordinary synthetic recipe",request("recipe","source",RECIPE),"recipe");
        action("Preview disable recipe","preview",false);apply(false);
        instant("Close editor after authoritative recipe disable",()->click("Close"));
        add("Receive disabled client recipe generation",()->{},()->!recipePresent()&&MC.screen==null);
        craftObserve("recipe-disabled");
        craftingRound("disabled",false,3);
        open();action("Backups / rollback","backups",false);
        add("Choose original recipe backup with native mouse",()->clickRow(originalBackup+".json"),()->response("preview",false));
        apply(false);instant("Close editor after recipe rollback",()->click("Close"));
        add("Receive restored client recipe generation",()->{},()->recipePresent()&&MC.screen==null);
        craftObserve("recipe-restored");
        craftingRound("restored",true,6);
        control("craft_finish",JsonObject::new);
        instant("Graceful crafting client departure",DedicatedClientDriver::disconnect);
        add("Crafting client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void craftingRound(String stage,boolean available,int first){
        add("Open actual vanilla Survival inventory: "+stage,()->{
            require(MC.screen==null&&MC.player.containerMenu==MC.player.inventoryMenu,"A previous menu is still open");
            MC.setScreen(new InventoryScreen(MC.player));
        },()->MC.screen instanceof InventoryScreen);
        craftPlace(stage+" selected",36,Items.ECHO_SHARD,available?Items.DIAMOND:null,available?1:0);
        craftObserve(stage+"-selected-grid");
        capture(String.format("%02d-%s-selected-grid",first,stage),"Actual Survival crafting grid before taking selected output: "+stage);
        if(available){
            craftTake(stage+" selected",38,Items.DIAMOND,1);
            craftObserve(stage+"-selected-taken");
            capture(String.format("%02d-%s-selected-taken",first+1,stage),"Native result-slot take consumed one echo shard and placed one diamond in inventory: "+stage);
        }else{
            add("Native attempt to take disabled recipe output",()->containerClick(0,0),()->MC.player.inventoryMenu.getCarried().isEmpty());
            craftObserve("disabled-selected-click");
            capture("04-disabled-selected-click","Native empty-result click gives no diamond and consumes no echo shard while the server disables the recipe");
            add("Recover unused disabled-recipe ingredient",()->containerClick(1,0),()->MC.player.inventoryMenu.getCarried().is(Items.ECHO_SHARD));
            add("Return unchanged ingredient to inventory",()->containerClick(36,0),()->MC.player.inventoryMenu.getCarried().isEmpty());
            craftObserve("disabled-selected-returned");
        }
        craftPlace(stage+" unrelated control",37,Items.IRON_INGOT,Items.IRON_NUGGET,9);
        craftObserve(stage+"-control-grid");
        capture(String.format("%02d-%s-control-grid",first+2,stage),"Unrelated vanilla iron-ingot recipe still offers nine nuggets through the native grid: "+stage);
        craftTake(stage+" unrelated control",39,Items.IRON_NUGGET,9);
        craftObserve(stage+"-control-taken");
        add("Native Escape closes empty crafting grid: "+stage,()->{
            require(MC.player.inventoryMenu.getCarried().isEmpty()&&MC.player.inventoryMenu.getSlot(1).getItem().isEmpty(),"Never close while holding fixture ingredients");
            check(MC.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE,0,0),"Native inventory Escape accepted: "+stage);
        },()->MC.screen==null);
    }
    private static void craftPlace(String label,int inventorySlot,net.minecraft.world.item.Item ingredient,net.minecraft.world.item.Item output,int count){
        add("Pick ingredient with native mouse: "+label,()->containerClick(inventorySlot,0),()->MC.player.inventoryMenu.getCarried().is(ingredient));
        add("Place exactly one ingredient with native right click: "+label,()->containerClick(1,1),()->{
            var input=MC.player.inventoryMenu.getSlot(1).getItem();return input.is(ingredient)&&input.getCount()==1;
        });
        add("Return surplus ingredients through native inventory slot: "+label,()->{
            if(!MC.player.inventoryMenu.getCarried().isEmpty())containerClick(inventorySlot,0);
        },()->MC.player.inventoryMenu.getCarried().isEmpty());
        add("Await real recipe result slot: "+label,()->{},()->{
            var result=MC.player.inventoryMenu.getSlot(0).getItem();
            return output==null?result.isEmpty():result.is(output)&&result.getCount()==count;
        });
    }
    private static void craftTake(String label,int destination,net.minecraft.world.item.Item output,int count){
        add("Take actual result slot with native mouse: "+label,()->containerClick(0,0),()->{
            var carried=MC.player.inventoryMenu.getCarried();return carried.is(output)&&carried.getCount()==count&&MC.player.inventoryMenu.getSlot(1).getItem().isEmpty();
        });
        add("Place crafted output in inventory through native mouse: "+label,()->containerClick(destination,0),()->MC.player.inventoryMenu.getCarried().isEmpty());
    }
    private static void containerClick(int slotId,int button)throws Exception{
        require(MC.screen instanceof InventoryScreen&&!MC.gameMode.hasInfiniteItems(),"Native Survival inventory screen required");
        var screen=(AbstractContainerScreen<?>)MC.screen;var menu=screen.getMenu();
        require(menu==MC.player.inventoryMenu,"Unexpected container menu");
        var slot=menu.getSlot(slotId);
        var left=AbstractContainerScreen.class.getDeclaredField("leftPos");left.setAccessible(true);
        var top=AbstractContainerScreen.class.getDeclaredField("topPos");top.setAccessible(true);
        double x=left.getInt(screen)+slot.x+8,y=top.getInt(screen)+slot.y+8;
        boolean accepted=screen.mouseClicked(x,y,button);screen.mouseReleased(x,y,button);
        check(accepted,"Native vanilla inventory mouse callback accepted: slot "+slotId+", button "+button);
        JsonObject trace=metadata();trace.addProperty("slot",slotId);trace.addProperty("button",button);
        trace.addProperty("x",x);trace.addProperty("y",y);trace.addProperty("accepted",accepted);
        trace.addProperty("screenClass",screen.getClass().getName());CONTAINER_CLICKS.add(trace);
    }
    private static void craftObserve(String stage){
        control("craft_observe",()->{JsonObject d=new JsonObject();d.addProperty("stage",stage);return d;});
        instant("Match native client and dedicated-server crafting state: "+stage,()->{
            JsonObject actual=craftingState(),server=read("response-"+controlId+".json").getAsJsonObject("state");
            for(String key:List.of("ownedCounts","grid","carried","result","inventorySha256","recipeLoaded","otherRecipeIdsSha256"))
                check(actual.get(key).equals(server.get(key)),"Client/server agreement "+stage+": "+key);
            JsonObject row=metadata();row.addProperty("stage",stage);row.add("state",actual);CRAFT_STATES.add(row);
        });
    }
    private static JsonObject craftingState()throws Exception{
        JsonObject d=new JsonObject();Map<String,Integer> counts=new TreeMap<>();
        for(String item:List.of("echo_shard","iron_ingot","diamond","iron_nugget"))counts.put("minecraft:"+item,0);
        for(int i=0;i<MC.player.getInventory().getContainerSize();i++)craftCount(counts,MC.player.getInventory().getItem(i));
        JsonArray grid=new JsonArray();for(int i=1;i<=4;i++){var s=MC.player.inventoryMenu.getSlot(i).getItem();grid.add(craftStack(s));craftCount(counts,s);}
        craftCount(counts,MC.player.inventoryMenu.getCarried());d.add("ownedCounts",GSON.toJsonTree(counts));d.add("grid",grid);
        d.add("carried",craftStack(MC.player.inventoryMenu.getCarried()));d.add("result",craftStack(MC.player.inventoryMenu.getSlot(0).getItem()));
        d.addProperty("inventorySha256",inventory());d.addProperty("recipeLoaded",recipePresent());
        Set<String> ids=new TreeSet<>();MC.getConnection().getRecipeManager().getRecipes().forEach(r->{if(!r.id().toString().equals(RECIPE))ids.add(r.id().toString());});
        d.addProperty("otherRecipeIdsSha256",dev.anya.lootrecipe.core.RuleEngine.hash(GSON.toJsonTree(ids)));return d;
    }
    private static void craftCount(Map<String,Integer> counts,ItemStack s){
        if(s.isEmpty())return;String id=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
        require(counts.containsKey(id),"Unexpected item in native fixture inventory");counts.merge(id,s.getCount(),Integer::sum);
    }
    private static JsonObject craftStack(ItemStack s){JsonObject d=new JsonObject();d.addProperty("item",s.isEmpty()?"minecraft:air":BuiltInRegistries.ITEM.getKey(s.getItem()).toString());d.addProperty("count",s.getCount());return d;}
    private static void stackPlan(){
        open();
        stackState("upper-wins",0);
        int ordinal=1;
        for(String stage:List.of("unchanged-reload","lower-wins","conditional-top","restored-upper")){
            control("stack_transition",()->{JsonObject d=new JsonObject();d.addProperty("stage",stage);return d;});
            stackState(stage,ordinal++);
        }
        instant("Persist actual client stack observations",()->{
            JsonObject d=metadata();d.add("states",STACK_STATES);d.addProperty("directServerBridgeUsed",false);
            d.addProperty("viewInjectionUsed",false);write("client-stack-observations.json",d);
        });
        control("stack_finish",JsonObject::new);
        instant("Stack comparison preserved client inventory",()->check(initialInventory.equals(inventory()),"All stack transitions preserved the synthetic inventory"));
        instant("Graceful stack client departure",DedicatedClientDriver::disconnect);
        add("Stack client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void panelPlan(){
        control("panel_prepare_world",JsonObject::new);
        instant("Prepare original native-world comparison",()->{
            MC.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
            MC.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            MC.getToasts().clear();
            MC.player.setYRot(0);MC.player.yRotO=0;MC.player.setXRot(10);MC.player.xRotO=10;
            panelSettledAt=System.nanoTime();
        });
        // The initial native vignette/brightness fade outlasts chunk delivery.
        // Leave normal rendering running before the baseline; do not freeze it,
        // change graphics mode or weaken the original-pixel comparison.
        add("Receive courtyard chunks and settle native world brightness",()->{},()->System.nanoTime()-panelSettledAt>30_000_000_000L
                &&Math.abs(MC.player.getX()-0.5)<0.1&&Math.abs(MC.player.getY()-64)<0.1);
        if(!compactPanelOnly()){
        capture("00-normal-world","Original dedicated-world baseline before opening the editor at 1280x720, GUI 640x360");
        open();
        add("Native search typing and click",()->{nativeInput("search","minecraft:diamond");click("Search");},()->response("search",false));
        capture("01-normal-search","Actual server search in the compact panel with unchanged world visible around it");
        add("Open native item row",()->clickRow("Diamond. minecraft:diamond"),()->response("sources",false));
        query("Selected original fixture pool",request("pool","source",TABLE,"pool","0"),"pool");
        capture("02-normal-pool","Actual same-pool server rows at normal GUI size; clear world margins");
        add("Native selected-entry navigation",()->clickRow("minecraft:diamond."),()->response("entry",false));
        add("Native weight input and preview click",()->{nativeInput("weight","2");click("Preview weight");},()->response("preview",false));
        capture("03-normal-weight-preview","Long actual weight preview wraps inside local backing before native scrolling to Apply");
        apply(false);control("panel_verify_weight",JsonObject::new);
        disableSource();
        query("Normal disabled source view",request("entry","source",TABLE,"path",ENTRY),"entry");
        capture("04-normal-source-disabled","Verified selective disable after native preview/apply at normal size");
        query("Normal recipe toggle",request("recipe","source",RECIPE),"recipe");
        action("Preview disable recipe","preview",false);apply(false);
        query("Normal disabled recipe view",request("recipe","source",RECIPE),"recipe");
        instant("Native recipe state agrees with actual client",()->check(!recipePresent(),"Real client recipe set removed only the requested fixture recipe"));
        capture("05-normal-recipe-disabled","Actual recipe toggle synchronized over the dedicated connection");
        control("verify_disabled",()->{JsonObject d=new JsonObject();d.addProperty("backup",originalBackup);return d;});
        control("panel_arm_reload",JsonObject::new);
        add("Ordinary native operator reload",()->MC.getConnection().sendCommand("reload"),
                ()->Files.exists(path("panel-reloaded.json")));
        query("Settled editor after native reload",request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Reloaded client stays synchronized",()->check(!recipePresent()&&view().toString().contains("disabled by manager"),"Actual native view and recipe set preserve restrictions after reload"));
        capture("06-normal-reloaded","Real server view after ordinary successful reload; UI remains usable and world remains clear");
        }else{
            // Fresh disposable setup for compact rollback. Completed normal-size
            // captures, weight change and ordinary reload are reused unchanged.
            open();disableSource();
            query("Prepare compact recipe restriction",request("recipe","source",RECIPE),"recipe");
            action("Preview disable recipe","preview",false);apply(false);
            control("verify_disabled",()->{JsonObject d=new JsonObject();d.addProperty("backup",originalBackup);return d;});
        }
        instant("Close through the native control",()->click("Close"));
        add("Native close returns to world",()->{},()->MC.screen==null);
        add("Resize native GLFW window to compact size",()->{
            org.lwjgl.glfw.GLFW.glfwSetWindowSize(MC.getWindow().getWindow(),640,480);
            MC.options.guiScale().set(2);MC.resizeDisplay();panelSettledAt=System.nanoTime();
        },()->MC.getWindow().getGuiScaledWidth()==320&&MC.getWindow().getGuiScaledHeight()==240
                &&System.nanoTime()-panelSettledAt>2_000_000_000L);
        capture("07-compact-world","Original native 640x480 world baseline, GUI 320x240, before reopening the editor");
        open();query("Compact pool",request("pool","source",TABLE,"pool","0"),"pool");
        instant("Native compact pool scrolling",()->scrollToRow("minecraft:emerald."));
        capture("08-compact-pool","Native compact same-pool rows remain readable with both siblings and visible world");
        add("Native compact source row click",()->clickRow("minecraft:diamond."),()->response("entry",false));
        capture("09-compact-weight-entry","Actual weight input and buttons fit at compact GUI size");
        add("Native compact weight typing and preview",()->{nativeInput("weight","2");click("Preview weight");},()->response("preview",false));
        instant("Clipped apply and stale focus are safe",()->{
            Button apply=findButton("Apply reviewed change");
            check(!apply.active,"Apply starts unavailable while its full control is outside the review viewport");
            check(MC.screen.getFocused()==null,"Async preview does not inherit weight-input focus");
            MC.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER,0,0);
            check(!(Boolean)field(MC.screen,"busy"),"Enter on a fresh preview does not silently apply");
            int left=((Number)field(MC.screen,"bodyLeft")).intValue();
            check(!MC.screen.mouseClicked(left-2,MC.screen.height/2.0,0),"Outside-body click cannot activate clipped body controls");
        });
        capture("10-compact-weight-preview-top","Compact long preview before scrolling; hidden Apply cannot receive native Enter or outside-body clicks");
        instant("Native wheel reaches full compact actions",DedicatedClientDriver::scrollBottom);
        capture("11-compact-weight-preview-bottom","Readable final preview and fully visible Apply after native scrolling");
        action("Search items","search",false);
        action("Backups / rollback","backups",false);
        add("Choose original backup through native row",()->clickRow(originalBackup+".json"),()->response("preview",false));
        capture("12-compact-rollback-preview","Actual original backup chosen from the server list with native click at compact size");
        instant("Scroll compact rollback to reviewed action",DedicatedClientDriver::scrollBottom);
        capture("13-compact-rollback-bottom","Complete compact rollback action is readable and clickable after review");
        apply(false);
        query("Restored compact source",request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Native rollback restored actual client recipe and preserved inventory",()->{
            check(recipePresent(),"Real client recipe returns after validated backup rollback");
            check(view().toString().contains("original datapack behavior"),"Actual source response reports original behavior after rollback");
            check(initialInventory.equals(inventory()),"Native editor changes did not grant or consume inventory items");
        });
        capture("14-compact-restored","Exact candidate's native backup rollback restored the actual source and recipe");
        control("verify_restored",JsonObject::new);control("finish_phase",JsonObject::new);
        instant("Native compact Close",()->click("Close"));
        add("Compact close returns to actual world",()->{},()->MC.screen==null);
        capture("15-compact-closed","Original connected world after native Close at compact size");
        instant("Graceful panel fixture departure",DedicatedClientDriver::disconnect);
        add("Panel client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static boolean compactPanelOnly(){return "true".equals(System.getenv("LRM_PANEL_COMPACT_ONLY"));}
    private static Button findButton(String label){
        for(var child:MC.screen.children())if(child instanceof Button b&&b.getMessage().getString().equals(label))return b;
        throw new IllegalStateException("Native button missing: "+label);
    }
    private static void nativeInput(String name,String value)throws Exception{
        EditBox box=(EditBox)field(MC.screen,name);require(box!=null,"Native input missing");
        double x=box.getX()+box.getWidth()/2.0,y=box.getY()+box.getHeight()/2.0;
        check(MC.screen.mouseClicked(x,y,0),"Native input click accepted: "+name);MC.screen.mouseReleased(x,y,0);mouseClicks++;
        MC.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_END,0,0);
        int length=box.getValue().length();
        for(int i=0;i<length;i++)MC.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE,0,0);
        for(char c:value.toCharArray())check(MC.screen.charTyped(c,0),"Native typed character accepted: "+name);
        check(box.getValue().equals(value),"Native text input contains the intended value");
    }
    private static AbstractWidget scrollToRow(String text)throws Exception{
        require(isManagerScreen(),"Native row navigation requires the actual screen");
        MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,10000);
        AbstractWidget row=null;
        for(var child:MC.screen.children())if(child instanceof AbstractWidget w&&w.getClass().getSimpleName().equals("SourceRow")
                &&w.getMessage().getString().contains(text)){row=w;break;}
        require(row!=null,"Actual source row missing: "+text);
        int top=((Number)field(MC.screen,"bodyTop")).intValue(),bottom=((Number)field(MC.screen,"bodyBottom")).intValue();
        for(int i=0;i<400&&(!row.visible||row.getY()<top||row.getY()+row.getHeight()>bottom);i++)
            MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,-1);
        require(row.active&&row.visible&&row.getY()>=top&&row.getY()+row.getHeight()<=bottom,"Native row is not fully reachable");
        return row;
    }
    private static void clickRow(String text)throws Exception{
        previousView=currentView();AbstractWidget row=scrollToRow(text);
        double x=row.getX()+row.getWidth()/2.0,y=row.getY()+row.getHeight()/2.0;
        check(MC.screen.mouseClicked(x,y,0),"Native row mouse click accepted: "+text);
        MC.screen.mouseReleased(x,y,0);mouseClicks++;
    }
    private static void scrollBottom()throws Exception{
        check(MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,-10000),"Native preview scroll accepted");
        Button apply=findButton("Apply reviewed change");
        check(apply.active&&apply.visible,"Reviewed Apply is fully reachable after scrolling");
    }
    private static void recoveryPlan(){
        open();
        if(PHASE.equals("recovery-interrupt")){
            query("Only selected source is edited",request("entry","source",TABLE,"path",ENTRY),"entry");
            action("Preview disable entry","preview",false);
            capture("00-selective-disable-preview","Native reviewed disable of one exact table/pool/entry; unrelated sources stay outside scope");
            apply(false);
            query("Committed selective disable",request("entry","source",TABLE,"path",ENTRY),"entry");
            instant("Selected source disabled before interruption",()->check(view().toString().contains("disabled by manager"),"Actual response confirms the selective disable was committed"));
            capture("01-selectively-disabled-entry","Committed selected-source restriction before the later interrupted restoration");
            query("Unrelated recipe still available",request("recipe","source",RECIPE),"recipe");
            instant("Both unaffected client recipes before interruption",DedicatedClientDriver::recoveryRecipes);
            capture("02-unrelated-recipe-preserved","Unrelated recipe remains loaded while only one loot entry is disabled");
            control("recovery_verify_disabled",JsonObject::new);
            query("Review restoration to interrupt",request("entry","source",TABLE,"path",ENTRY),"entry");
            action("Preview restore original","preview",false);
            capture("03-restoration-preview","Actual restoration preview before clicking Apply; no recipe edit");
            control("recovery_arm",JsonObject::new);
            add("Submit native restoration and reach prepared transaction",()->click("Apply reviewed change"),
                    ()->Files.exists(path("prepared-boundary.json")));
            instant("No success is reported for the held restoration",()->{
                String mode=view().get("mode").getAsString();
                check(Set.of("preview","pending").contains(mode),"Observed native screen has not reported commit success");
                check(initialInventory.equals(inventory()),"Inventory unchanged at interrupted transaction boundary");
            });
            capture("04-interrupted-restore-screen","Original screen while a fixture listener holds the real restoration before commit; exact mode is recorded");
            instant("Permit interruption after original capture",()->{
                JsonObject d=metadata();d.addProperty("originalCaptureComplete",true);d.addProperty("successReported",false);
                d.addProperty("observedViewMode",view().get("mode").getAsString());
                d.add("capture",CAPTURES.get(CAPTURES.size()-1));write("interruption-ready.json",d);
            });
            add("Wait for intended connection loss",()->{},()->{
                if(!Files.exists(path("forced-halt.json")))return false;
                if(MC.level!=null||MC.getConnection()!=null)return false;
                check(read("forced-halt.json").get("intentionalAbnormalExit").getAsBoolean(),"Disconnected after the explicitly recorded disposable process interruption");
                check(MC.screen instanceof DisconnectedScreen,"Native client shows the lost dedicated connection");
                return true;
            });
            capture("05-interrupted-connection-lost","Actual native disconnected screen after the disposable server halts without a graceful stop");
        }else{
            require(PHASE.equals("recovery-restart"),"Unknown recovery client phase");
            query("Recovered selective restriction",request("entry","source",TABLE,"path",ENTRY),"entry");
            instant("Recovered screen and recipes",()->{
                check(view().toString().contains("disabled by manager"),"Fresh client receives the recovered selective disable");
                recoveryRecipes();
            });
            capture("06-recovered-source-disabled","New server/client processes retain the pre-interruption selective restriction");
            query("Recovered pool siblings",request("pool","source",TABLE,"pool","0"),"pool");
            capture("07-recovered-same-pool","Actual pool view after recovery; related emerald entry remains available");
            query("Other source of same item",request("entry","source",ID+":unrelated","path",ENTRY),"entry");
            instant("Unrelated source remains original",()->check(view().toString().contains("original datapack behavior"),"Other source of the same item is not disabled by recovery"));
            capture("08-unrelated-source-preserved","Unrelated table still provides the same item after recovery");
            query("Recovered unrelated recipe",request("recipe","source",RECIPE),"recipe");
            instant("Both unrelated recipes survived restart",DedicatedClientDriver::recoveryRecipes);
            capture("09-unrelated-recipe-after-recovery","Unrelated recipe remains loaded in the fresh client after startup rollback");
            control("recovery_verify_recovered",JsonObject::new);
            query("Fresh restoration after recovery",request("entry","source",TABLE,"path",ENTRY),"entry");
            action("Preview restore original","preview",false);
            capture("10-restoration-retry-preview","New user-reviewed restoration after recovery; old in-flight request is not replayed");
            apply(false);
            query("Restoration retry committed",request("entry","source",TABLE,"path",ENTRY),"entry");
            instant("Fresh restoration result and inventory",()->{
                check(view().toString().contains("original datapack behavior"),"Fresh reviewed retry can commit after recovery");
                recoveryRecipes();check(initialInventory.equals(inventory()),"Inventory unchanged during restoration retry");
            });
            capture("11-restoration-retry-applied","Actual server response after a fresh successful restoration following startup recovery");
            control("recovery_verify_restored",JsonObject::new);
            control("recovery_finish",JsonObject::new);
            instant("Graceful recovered client departure",DedicatedClientDriver::disconnect);
            add("Recovered client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
        }
    }
    private static void recoveryRecipes()throws Exception{
        for(var tuple:List.of(List.of(net.minecraft.world.item.Items.ECHO_SHARD,net.minecraft.world.item.Items.DIAMOND),
                List.of(net.minecraft.world.item.Items.IRON_INGOT,net.minecraft.world.item.Items.IRON_NUGGET))){
            var ingredient=tuple.get(0);var expected=tuple.get(1);
            var input=net.minecraft.world.item.crafting.CraftingInput.of(1,1,List.of(new net.minecraft.world.item.ItemStack(ingredient)));
            var found=MC.getConnection().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,input,MC.level);
            check(found.isPresent(),"Unrelated recipe is synchronized to the real client");
            var result=found.orElseThrow().value().assemble(input,MC.level.registryAccess());
            check(result.is(expected)&&result.getCount()==(expected==net.minecraft.world.item.Items.DIAMOND?1:9),"Unrelated client crafting output/count remain unchanged");
        }
        check(initialInventory.equals(inventory()),"Crafting verification does not grant or consume inventory items");
    }
    private static void stackState(String stage,int ordinal){
        String prefix=String.format(java.util.Locale.ROOT,"%02d",ordinal);
        query("Stack recipe provenance "+stage,request("recipe","source",RECIPE),"recipe");
        instant("Actual synchronized recipe and winning provenance "+stage,()->{
            JsonObject expected=read("stack-state-"+stage+".json");
            String lines=view().toString(),winner=expected.get("winner").getAsString();
            var resource=expected.getAsJsonObject("effective").getAsJsonObject("resources").getAsJsonObject("recipe");
            check(lines.contains("Selected source pack: "+winner)&&lines.contains(resource.get("canonicalSha256").getAsString()),"Real recipe screen shows winning pack and original JSON hash: "+stage);
            check(view().get("version").getAsLong()>=expected.get("serverRevision").getAsLong(),"Client recipe view belongs to the settled server generation");
            boolean conditional=stage.equals("conditional-top");
            check(recipePresent()!=conditional,"Client recipe existence follows the effective stack: "+stage);
            var input=net.minecraft.world.item.crafting.CraftingInput.of(1,1,List.of(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ECHO_SHARD)));
            var match=MC.getConnection().getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,input,MC.level);
            String output="absent";int count=0;
            if(conditional){
                check(match.isEmpty()&&lines.contains("Loaded recipe: false")&&lines.contains("original datapack behavior"),"Client does not resurrect the lower recipe when top load condition is false");
            }else{
                check(match.isPresent()&&match.get().id().equals(ResourceLocation.parse(RECIPE)),"Client crafting lookup selects the effective recipe");
                var result=match.orElseThrow().value().assemble(input,MC.level.registryAccess());
                output=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem()).toString();count=result.getCount();
                boolean lower=stage.equals("lower-wins");
                check(output.equals(lower?"minecraft:diamond":"minecraft:emerald")&&count==(lower?1:2),"Client assembled output/count agree with selected priority");
            }
            check(output.equals(expected.getAsJsonObject("actualBehavior").get("craftingOutput").getAsString())
                    &&count==expected.getAsJsonObject("actualBehavior").get("craftingCount").getAsInt(),"Actual server and client crafting agree after reload");
            JsonObject observed=metadata();observed.addProperty("stage",stage);observed.addProperty("winningPack",winner);
            observed.addProperty("serverEffectiveDigest",expected.get("effectiveDigest").getAsString());
            observed.addProperty("clientCraftingOutput",output);observed.addProperty("clientCraftingCount",count);
            observed.addProperty("recipeViewSha256",hash(view().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            STACK_STATES.add(observed);
        });
        capture(prefix+"-"+stage+"-recipe","Real connected client recipe, selected pack/hash and synchronized result after "+stage);
        query("Stack loot provenance "+stage,request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Winning loot screen "+stage,()->{
            JsonObject expected=read("stack-state-"+stage+".json");
            var resource=expected.getAsJsonObject("effective").getAsJsonObject("resources").getAsJsonObject("loot_table");
            String lines=view().toString();
            check(lines.contains("Selected source pack: "+expected.get("winner").getAsString())&&lines.contains(resource.get("canonicalSha256").getAsString()),"Real loot screen agrees with winning resource and original hash: "+stage);
            check(lines.contains("Relative weight: "+(stage.equals("lower-wins")||stage.equals("conditional-top")?3:1)),"Real loot view follows the winning weight");
            STACK_STATES.get(STACK_STATES.size()-1).getAsJsonObject().addProperty("lootViewSha256",hash(lines.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        });
        capture(prefix+"-"+stage+"-loot","Real server-authoritative loot source and winning pack after "+stage+"; logs separately verify actual generated loot");
        query("Effective tag after stack reload "+stage,request("entry","source",ID+":stack_tagged","path",ENTRY),"entry");
        instant("Actual synchronized tag membership "+stage,()->{
            Set<String> members=new TreeSet<>();
            net.minecraft.core.registries.BuiltInRegistries.ITEM.getTag(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,ResourceLocation.parse(ID+":stack_members")))
                    .ifPresent(holders->holders.forEach(holder->members.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(holder.value()).toString())));
            Set<String> expected=stage.equals("conditional-top")?Set.of("minecraft:gold_ingot"):Set.of("minecraft:diamond","minecraft:emerald","minecraft:iron_ingot");
            check(members.equals(expected),"Actual client tag registry matches server merge/replace result: "+stage);
            check(view().toString().contains(members.size()+" loaded members"),"Server entry screen reports the current resolved tag size");
            check(initialInventory.equals(inventory()),"No inventory changes during effective-stack inspection");
            JsonObject observed=STACK_STATES.get(STACK_STATES.size()-1).getAsJsonObject();
            observed.add("clientTagMembers",GSON.toJsonTree(members));observed.addProperty("tagViewSha256",hash(view().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            observed.addProperty("passed",true);
        });
        capture(prefix+"-"+stage+"-tag","Current merged/replaced tag shown on the native screen and independently checked in client registries after "+stage);
    }
    private static void restartPlan(){
        instant("New process retains recipe restriction",()->{
            check(!recipePresent(),"Fresh client JVM receives disabled recipe after full dedicated-server restart");
            originalBackup=read("original-backup.json").get("backup").getAsString();
        });
        open();query("restart-entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Restart source state",()->check(view().toString().contains("disabled by manager"),"New server process loads selected-source override"));
        capture("10-process-restart-entry","Fresh client and dedicated-server JVMs preserve the source restriction");
        query("restart-recipe",request("recipe","source",RECIPE),"recipe");
        capture("11-process-restart-recipe","Fresh client recipe manager receives the persisted restriction from the restarted dedicated server");
        control("verify_disabled",JsonObject::new);
        add("Request original rollback preview",()->send(request("preview_rollback","backup",originalBackup)),()->response("preview",false));
        capture("12-process-rollback-preview","Original backup reviewed over TCP after a complete process restart");
        apply(false);
        query("restored-recipe",request("recipe","source",RECIPE),"recipe");
        instant("Recipe synchronized after rollback",()->check(recipePresent(),"Recipe restored on the real client after rollback"));
        capture("13-process-rollback-restored","Recipe restored after validated rollback on the restarted dedicated server");
        control("verify_restored",JsonObject::new);
        control("finish_phase",JsonObject::new);
        instant("Restart inventory preserved",()->check(initialInventory.equals(inventory()),"Fresh client inventory unchanged during rollback"));
        instant("Graceful restarted client departure",DedicatedClientDriver::disconnect);
        add("Restart client departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    private static void barePlan(){
        instant("Optional addon absent",()->{
            check(!net.neoforged.fml.ModList.get().isLoaded("loot_recipe_manager"),"Actual client joined with the manager mod absent");
            check(!recipePresent(),"No-addon client still receives the server's disabled recipe set");
        });
        capture("14-no-addon-connected","Real NeoForge client without the manager JAR joins the dedicated server");
        control("verify_disabled",JsonObject::new);
        control("grant_bare",JsonObject::new);
        add("Use admin command without addon",()->MC.getConnection().sendCommand("lootmanager"),
                ()->SYSTEM_MESSAGES.stream().anyMatch(s->s.contains("Install Loot and Recipe Manager")));
        instant("Show actual server fallback message",()->{
            check(!isManagerScreen(),"No addon client has no editor screen");
            MC.setScreen(new ChatScreen(""));
        });
        capture("15-no-addon-admin-message","Actual server response explains the missing optional client UI; server rules remain active");
        control("revoke_bare",JsonObject::new);
        instant("No-addon inventory unchanged",()->check(initialInventory.equals(inventory()),"No inventory change in optional-client control"));
        instant("No-addon graceful departure",DedicatedClientDriver::disconnect);
        add("No-addon departed",()->{},()->MC.level==null&&MC.getConnection()==null);
    }
    @FunctionalInterface private interface Data {JsonObject get()throws Exception;}
    private static void control(String op,Data extras){
        add("Fixture observation/control: "+op,()->{
            controlId=PHASE+"-"+(++controlNumber);JsonObject d=extras.get();
            d.addProperty("id",controlId);d.addProperty("operation",op);write("request-"+controlId+".json",d);
        },()->{
            if(!Files.exists(path("response-"+controlId+".json")))return false;
            JsonObject d=read("response-"+controlId+".json");
            require(d.get("ok").getAsBoolean(),"Dedicated observation failed: "+d);return true;
        });
    }
    private static void concurrent(String order,String weight,String capture){
        query("concurrent-entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        add("Prepare actual concurrent weight preview",()->{
            ((EditBox)field(MC.screen,"weight")).setValue(weight);click("Preview weight");
        },()->response("preview",false));
        control(order.equals("external-first")?"arm_external_first":"arm_manager_first",JsonObject::new);
        if(order.equals("external-first"))add("Wait for external reload preparation",()->{},()->Files.exists(path("reload-held-external-first.json")));
        apply(true);
        control("concurrency_finish",()->{JsonObject d=new JsonObject();d.addProperty("mode",applyMode);return d;});
        query("settled-concurrent-entry",request("entry","source",TABLE,"path",ENTRY),"entry");
        capture(capture,"Authoritative editor state after both actual reload requests settled: "+order);
    }
    private static void disableSource(){
        AtomicBoolean skip=new AtomicBoolean();
        query("inspect-source-before-disable",request("entry","source",TABLE,"path",ENTRY),"entry");
        instant("Inspect current disable state",()->skip.set(view().toString().contains("disabled by manager")));
        add("Preview source disable",()->{if(!skip.get())click("Preview disable entry");},()->skip.get()||response("preview",false));
        add("Apply source disable",()->{if(!skip.get())click("Apply reviewed change");},()->{
            if(skip.get())return true;
            if(!response("result",false))return false;rememberBackup();return true;
        });
    }
    private static void apply(boolean allowError){
        add("Apply reviewed server change",()->click("Apply reviewed change"),()->{
            if(!response("result",allowError))return false;
            applyMode=view().get("mode").getAsString();
            if(applyMode.equals("result"))rememberBackup();return true;
        });
    }
    private static void rememberBackup()throws Exception{
        if(originalBackup!=null)return;
        for(JsonElement line:view().getAsJsonArray("lines")){
            String s=line.getAsString();if(s.startsWith("Saved backup: "))originalBackup=s.substring("Saved backup: ".length());
        }
        require(originalBackup!=null&&originalBackup.matches("[0-9a-f-]{36}"),"Applied server view omitted its original backup id");
    }
    private static void open(){
        add("Open real operator command",()->{previousView=currentView();MC.getConnection().sendCommand("lootmanager");openCount++;},()->response("search",false));
    }
    private static void query(String name,JsonObject request,String mode){add(name,()->send(request),()->response(mode,false));}
    private static void action(String name,String mode,boolean allowError){add(name,()->click(name),()->response(mode,allowError));}
    private static JsonObject request(String action,String...pairs){
        JsonObject d=new JsonObject();d.addProperty("action",action);
        for(int i=0;i<pairs.length;i+=2){if(pairs[i].equals("pool"))d.addProperty(pairs[i],Integer.parseInt(pairs[i+1]));else d.addProperty(pairs[i],pairs[i+1]);}return d;
    }
    private static void send(JsonObject request)throws Exception{
        previousView=currentView();require(MC.getSingleplayerServer()==null,"No direct integrated bridge allowed");
        Class.forName("dev.anya.lootrecipe.net.ManagerNetwork").getMethod("sendRequest",JsonObject.class).invoke(null,request);
        requestCount++;
    }
    private static void click(String label)throws Exception{
        require(isManagerScreen(),"Native manager screen missing before mouse action");
        previousView=currentView();
        MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,10000);
        Button target=null;
        for(var child:MC.screen.children())if(child instanceof Button b&&b.getMessage().getString().equals(label)){target=b;break;}
        require(target!=null,"Native button missing: "+label);
        for(int n=0;n<100&&(!target.visible||!target.active);n++)MC.screen.mouseScrolled(MC.screen.width/2.0,MC.screen.height/2.0,0,-2);
        require(target.visible&&target.active,"Native button unavailable: "+label);
        double x=target.getX()+target.getWidth()/2.0,y=target.getY()+target.getHeight()/2.0;
        Screen clickedScreen=MC.screen;
        check(clickedScreen.mouseClicked(x,y,0),"Native mouse hit accepted: "+label);
        // Close may synchronously remove the screen. Native release has no old
        // screen recipient after that transition; do not dereference null.
        if(MC.screen==clickedScreen)clickedScreen.mouseReleased(x,y,0);
        mouseClicks++;
    }
    private static boolean response(String expected,boolean allowError)throws Exception{
        JsonObject d=currentView();if(d==null||d==previousView)return false;
        String mode=d.get("mode").getAsString();
        if(mode.equals("pending")||mode.equals("refresh"))return false;
        require(!mode.equals("rate_limit"),"Driver exceeded production request rate limit");
        if(mode.equals("error")||d.has("error")){require(allowError,"Actual server rejected request: "+d);receivedViews++;return true;}
        if(!mode.equals(expected))return false;
        receivedViews++;return true;
    }
    private static boolean isManagerScreen(){return MC.screen!=null&&MC.screen.getClass().getName().equals("dev.anya.lootrecipe.client.ManagerScreen");}
    private static JsonObject currentView()throws Exception{return isManagerScreen()?(JsonObject)field(MC.screen,"view"):null;}
    private static JsonObject view()throws Exception{JsonObject d=currentView();require(d!=null,"Authoritative view missing");return d;}
    private static Object field(Object obj,String name)throws Exception{Field f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);}
    private static String screenName(){return MC.screen==null?"null":MC.screen.getClass().getName();}
    private static boolean recipePresent(){return MC.getConnection().getRecipeManager().byKey(ResourceLocation.parse(RECIPE)).isPresent();}
    private static String inventory()throws Exception{return hash(MC.player.getInventory().save(new ListTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    private static void capture(String id,String description){
        PLANNED.add(id);
        add("Original capture: "+id,()->beginCapture(id,description),()->{
            if(!CAPTURE_DONE.get())return false;recordCapture();return true;
        });
    }
    private static void beginCapture(String id,String description){
        captureId=id;captureDescription=description;captureFrames=0;CAPTURE_DONE.set(false);
    }
    @SubscribeEvent public static void render(RenderFrameEvent.Post event){
        if(done||captureId==null||CAPTURE_DONE.get()||captureFrames<0)return;
        try{
            if(MC.getOverlay()!=null)return;
            if(++captureFrames<20)return;
            Path p=MC.gameDirectory.toPath().resolve("screenshots").resolve(captureId+".png");
            Files.createDirectories(p.getParent());require(!Files.exists(p),"Refusing to overwrite original capture");
            captureFrames=-1;
            Screenshot.grab(MC.gameDirectory,captureId+".png",MC.getMainRenderTarget(),message->{
                try{require(Files.size(p)>8,"Empty native capture");CAPTURE_DONE.set(true);}catch(Throwable e){asynchronousFailure=e;}
            });
        }catch(Throwable e){asynchronousFailure=e;}
    }
    private static void recordCapture()throws Exception{
        Path p=MC.gameDirectory.toPath().resolve("screenshots").resolve(captureId+".png");
        JsonObject d=metadata();d.addProperty("scenarioId",captureId);d.addProperty("description",captureDescription);
        d.addProperty("screenshot",captureId+".png");d.addProperty("sha256",hash(Files.readAllBytes(p)));d.addProperty("bytes",Files.size(p));
        d.addProperty("scope","Original native Minecraft client connected to a separate disposable dedicated server over loopback TCP");
        d.addProperty("integratedServer",MC.getSingleplayerServer()!=null);d.addProperty("normalReconnectCompleted",normalReconnected);
        d.addProperty("guiWidth",MC.getWindow().getGuiScaledWidth());d.addProperty("guiHeight",MC.getWindow().getGuiScaledHeight());
        JsonObject v=currentView();if(v!=null){d.add("serverRevision",v.get("version"));d.add("viewMode",v.get("mode"));d.addProperty("viewSha256",hash(v.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        if(PHASE.equals("panel")&&terminalFailure==null)d.add("nativePanelProof",PanelVisualProbe.inspect(p,MC.screen));
        if(PHASE.equals("crafting")&&terminalFailure==null)d.add("nativeCraftingState",craftingState());
        if((PHASE.equals("chests")||PHASE.equals("chest-restart")||PHASE.equals("nested-chests")||PHASE.equals("nested-restore"))&&terminalFailure==null&&!isManagerScreen()){
            d.addProperty("chestStage",chestStage);d.add("chestPosition",chestPosition(chestTarget));
            if(MC.screen instanceof ContainerScreen)d.add("nativeChestState",chestState());
            else {require(chestTargeted(),"Unopened world capture lost its real chest target");d.addProperty("unopenedWorldView",true);}
        }
        if(PHASE.startsWith("chest-")&&terminalFailure==null&&isManagerScreen())d.add("nativeRestartEditorView",view().deepCopy());
        if((PHASE.equals("nested-chests")||PHASE.equals("nested-restore"))&&terminalFailure==null&&isManagerScreen())d.add("nativeNestedEditorView",view().deepCopy());
        CAPTURES.add(d);writePartial(false,null);captureId=null;
    }
    private static void writePartial(boolean passed,Throwable failure)throws Exception{
        JsonObject d=metadata();d.addProperty("passed",passed);d.addProperty("complete",passed);
        d.addProperty("addonPresent",!KIND.equals("bare-client"));d.addProperty("normalReconnectCompleted",normalReconnected);
        d.addProperty("directServerBridgeUsed",false);d.addProperty("viewInjectionUsed",false);
        d.addProperty("directPayloadRequests",requestCount);d.addProperty("operatorOpenCommands",openCount);
        d.addProperty("nativeScreenMouseHits",mouseClicks);d.addProperty("observedViewResponses",receivedViews);
        if(PHASE.equals("panel"))d.addProperty("compactOnly",compactPanelOnly());
        if(PHASE.equals("crafting")){d.add("craftingStates",CRAFT_STATES);d.add("nativeContainerClicks",CONTAINER_CLICKS);d.addProperty("nativeContainerMouseHits",CONTAINER_CLICKS.size());}
        if(PHASE.equals("chests")||PHASE.startsWith("chest-")||PHASE.equals("nested-chests")||PHASE.equals("nested-restore")){d.add("chestStates",CHEST_STATES);d.add("nativeChestUseInputs",CHEST_USES);d.addProperty("nativeChestUseCount",CHEST_USES.size());}
        if(PHASE.startsWith("chest-"))d.add("restartEditorStates",RESTART_EDITOR_STATES);
        d.add("checks",CHECKS);d.add("plannedCaptures",PLANNED);d.add("captures",CAPTURES);d.add("selectedSystemMessages",GSON.toJsonTree(SYSTEM_MESSAGES));
        d.addProperty("scope","Separate dedicated-server/client JVMs; original synthetic public fixture only, no live pack data");
        if(failure!=null){d.addProperty("failure",failure.toString());d.addProperty("failedStep",index>=0&&index<STEPS.size()?STEPS.get(index).name:"boot");}
        write("client-"+PHASE+".json",d);
    }
    private static void failWithCapture(Throwable e){
        if(done||terminalFailure!=null)return;terminalFailure=e;
        System.err.println("LRM_DEDICATED_CLIENT_FAILURE "+PHASE+" "+e);
        try{writePartial(false,e);}catch(Exception ignored){}
        if(MC.level!=null&&MC.getOverlay()==null){beginCapture("failure-"+PHASE,"Original screen at failure; this is partial diagnostic evidence");}
        else finish(e);
    }
    private static void finish(Throwable failure){
        if(done)return;
        try{writePartial(failure==null,failure);}catch(Exception e){failure=e;}
        done=true;
        System.out.println("LRM_DEDICATED_CLIENT_"+(failure==null?"PASS":"FAIL")+" phase="+PHASE+" captures="+CAPTURES.size());
        System.exit(failure==null?0:1);
    }
}
