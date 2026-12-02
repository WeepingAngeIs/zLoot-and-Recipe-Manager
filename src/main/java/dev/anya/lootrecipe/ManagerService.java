package dev.anya.lootrecipe;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.core.*;
import dev.anya.lootrecipe.net.ManagerNetwork;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.LootTable;
import org.slf4j.Logger;
import static dev.anya.lootrecipe.JsonViews.*;

/** All mutation and authorization happens on the server. Client JSON is never authority. */
public final class ManagerService {
    private static final Logger LOG = LogUtils.getLogger();
    private static volatile ManagerService instance;
    private final RuleStore store;
    private final Path directory;
    private final Map<UUID, Preview> previews = new HashMap<>();
    private final Set<UUID> viewers = new HashSet<>();
    private volatile MinecraftServer server;
    private Catalog catalog;
    private long version = 1;
    private volatile boolean busy;
    private String lockedReason = "";
    private boolean storageFault;
    private String lastBackup = "";
    private long session;
    private CompletableFuture<String> transactionFuture;
    private List<Rule> transactionPrevious = List.of();
    private final ArrayDeque<Runnable> notifications = new ArrayDeque<>();
    private static final int PAGE_SIZE = 10;
    private record Preview(String token, long version, long expires, List<Rule> candidate, String summary) {}

    public ManagerService(Path directory) throws IOException {
        this.directory = directory; store = new RuleStore(directory);
        RuntimeHooks.setRules(store.load()); instance = this;
    }
    public static ManagerService get() {
        if (instance == null) throw new IllegalStateException("Manager has not initialized"); return instance;
    }
    public List<Rule> rules() { return RuntimeHooks.rules(); }
    public Catalog catalog() { if (catalog == null) throw new IllegalStateException("Server resource discovery is not ready"); return catalog; }
    public long version() { return version; }
    public boolean busy() { return busy; }
    public static boolean editing(MinecraftServer target) {
        ManagerService service=instance;
        return service!=null&&service.server==target&&service.busy;
    }
    public String lastBackup() { return lastBackup; }
    public void start(MinecraftServer server) {
        this.server = server; session++;
        try { refresh(); verify(List.of(),rules()); if(!storageFault)lockedReason=""; }
        catch(Exception failure) { lockedReason="Loaded rules could not be verified: "+message(failure); LOG.error(lockedReason,failure); }
    }
    public void stop() {
        session++;
        if(busy) {
            try {store.rollbackPending("server-stop");RuntimeHooks.setRules(store.load());}
            catch(Exception failure){RuntimeHooks.setRules(transactionPrevious);storageFault=true;lockedReason="Interrupted edit recovery failed; restart the complete process and inspect the saved journal before editing.";LOG.error(lockedReason,failure);}
            if(transactionFuture!=null)transactionFuture.completeExceptionally(new IllegalStateException("Server stopped before edit completion; the pending transaction was cancelled"));
        }
        busy=false;server=null;catalog=null;viewers.clear();previews.clear();notifications.clear();transactionFuture=null;
    }
    public void tick() {
        while(!notifications.isEmpty()) {try{notifications.removeFirst().run();}catch(Exception e){LOG.warn("Could not deliver editor status",e);}}
    }
    public void disconnected(ServerPlayer player) { viewers.remove(player.getUUID()); previews.remove(player.getUUID()); }
    public void reloaded() {
        if (server != null && !busy) {
            try {refresh();verify(List.of(),rules());if(!storageFault)lockedReason="";invalidate("Server resources reloaded and saved rules verified. Search again for the current state.");}
            catch(Exception failure){lockedReason="Saved rules conflict with loaded server data: "+message(failure);LOG.error(lockedReason,failure);invalidate(lockedReason);}
        }
    }
    private void refresh() {
        catalog = new Catalog(server, RuntimeHooks.publish(server.getResourceManager()));
        version++; previews.clear();
    }
    public JsonObject request(ServerPlayer player, JsonObject request) {
        if (!player.hasPermissions(2)) return error("Permission denied: operator level 2 is required.");
        try {
            if (server == null || player.getServer() != server) throw new IllegalStateException("Editor is not attached to this server");
            if (request.toString().length() > 8192) throw new IllegalArgumentException("Request is too large");
            if (!lockedReason.isBlank()) throw new IllegalStateException(lockedReason);
            catalog(); viewers.add(player.getUUID());
            if (busy) throw new IllegalStateException("An atomic edit is reloading; wait for its verified result");
            return switch (str(request,"action","")) {
                case "search", "open" -> search(request);
                case "sources" -> sources(request);
                case "pool" -> pool(request);
                case "entry" -> entry(request);
                case "recipe" -> recipe(request);
                case "tag" -> tag(request);
                case "table" -> table(request);
                case "modifier" -> modifier(request);
                case "preview" -> preview(player,request);
                case "apply" -> applyPreview(player,request);
                case "backups" -> backups();
                case "preview_rollback" -> previewRollback(player,request);
                case "export" -> export();
                default -> throw new IllegalArgumentException("Unsupported editor action");
            };
        } catch (Exception e) { return error(message(e)); }
    }
    private JsonObject error(String text) {
        JsonObject v = view("Loot and Recipe Manager", "error",version); v.addProperty("status","error"); v.addProperty("error",text); line(v,text);
        action(v,"Back to search",JsonViews.request("search"),true); return v;
    }
    private JsonObject base(String title,String mode) {
        JsonObject v = view(title,mode,version); v.addProperty("status","ready"); return v;
    }
    private void home(JsonObject v) { action(v,"Search items",JsonViews.request("search"),true); }
    private String bounded(JsonObject req,String key,int limit) {
        String value = str(req,key,""); if (value.length()>limit) throw new IllegalArgumentException(key + " is too long"); return value;
    }
    private int page(JsonObject req,int total) { return Math.min(Math.max(0,integer(req,"page",0)),Math.max(0,(total-1)/PAGE_SIZE)); }
    private void pagination(JsonObject v,JsonObject req,int current,int total) {
        line(v,"Showing page " + (current+1) + " of " + Math.max(1,(total+PAGE_SIZE-1)/PAGE_SIZE) + "; " + total + " result(s).");
        if (current>0) { JsonObject r=req.deepCopy();r.addProperty("page",current-1);action(v,"Previous page",r,true); }
        if ((current+1)*PAGE_SIZE<total) { JsonObject r=req.deepCopy();r.addProperty("page",current+1);action(v,"Next page",r,true); }
    }
    private JsonObject search(JsonObject req) {
        String query=bounded(req,"query",100); JsonObject v=base("Loot and Recipe Manager","search");
        v.addProperty("search",true);v.addProperty("query",query);
        line(v,"Server-authorized discovery. JSON recipes, tables, loaded item tags and discoverable modifier resources are covered. Scripts, trades, hardcoded rewards, pity and quest mechanics may be missing.");
        line(v,"Overrides: " + rules().size() + ". Settings apply to this server installation; integrated worlds in the same client instance share them. Existing items and already-generated chest contents are unchanged.");
        List<Catalog.ItemInfo> found=catalog.search(query);int p=page(req,found.size());
        for(int i=p*PAGE_SIZE;i<Math.min(found.size(),(p+1)*PAGE_SIZE);i++) {var item=found.get(i);row(v,item.name(),item.id(),JsonViews.request("sources","item",item.id()));}
        pagination(v,JsonViews.request("search","query",query),p,found.size());
        action(v,"Backups / rollback",JsonViews.request("backups"),true);action(v,"Export rules + source audit",JsonViews.request("export"),true); return v;
    }
    private JsonObject sources(JsonObject req) {
        String item=bounded(req,"item",256),filter=str(req,"filter","all"); List<Catalog.Source> all=catalog.sources(item);
        List<Catalog.Source> found=all.stream().filter(s->filter.equals("all")||s.kind().equals(filter)).toList();
        JsonObject v=base(catalog.itemName(item)+" — sources","sources");line(v,item);line(v,"Discoverable source types are listed below. A missing source is not proof that an item cannot be obtained.");
        int p=page(req,found.size());
        for(int i=p*PAGE_SIZE;i<Math.min(found.size(),(p+1)*PAGE_SIZE);i++) {
            var s=found.get(i);JsonObject dest=s.domain().equals("recipe")?JsonViews.request("recipe","source",s.id()):s.domain().equals("loot_table")?JsonViews.request("entry","source",s.id(),"path",s.path()):JsonViews.request("modifier","source",s.id());
            row(v,s.kind()+": "+s.id(),s.path()+" | "+s.note(),dest);
        }
        pagination(v,JsonViews.request("sources","item",item,"filter",filter),p,found.size());
        for(String type:List.of("all","recipe","chest loot","entity loot","other loot","modifier (read-only)"))
            action(v,"Filter: "+type,JsonViews.request("sources","item",item,"filter",type),!filter.equals(type));
        home(v);return v;
    }
    private JsonObject table(JsonObject req) {
        String id=bounded(req,"source",256);JsonObject table=catalog.original("loot_table",id).getAsJsonObject();JsonObject v=base("Loot table","table");line(v,id);
        provenance(v,"loot_table",id);JsonArray pools=Catalog.array(table,"pools");
        for(int p=0;p<pools.size();p++) {JsonObject r=JsonViews.request("pool","source",id);r.addProperty("pool",p);row(v,"Pool "+p,JsonViews.str(pools.get(p).getAsJsonObject(),"name","unnamed"),r);}
        line(v,"Nested cycles are bounded during discovery. Inline/custom tables and scripts may have undiscoverable outcomes.");home(v);return v;
    }
    private JsonObject pool(JsonObject req) {
        String id=bounded(req,"source",256);int index=integer(req,"pool",0);JsonObject table=effectiveTable(id,rules());JsonArray pools=Catalog.array(table,"pools");
        if(index<0||index>=pools.size()) throw new IllegalArgumentException("Pool no longer exists");
        JsonObject v=base("Same pool: "+index,"pool");line(v,id);line(v,"These entries compete in this pool. Disabling an entry or changing its weight can redistribute selection to its siblings. Compound entries and expanded tags have additional semantics.");
        JsonArray entries=Catalog.array(pools.get(index).getAsJsonObject(),"entries");JsonArray originals=Catalog.array(Catalog.array(catalog.original("loot_table",id).getAsJsonObject(),"pools").get(index).getAsJsonObject(),"entries");
        int p=page(req,entries.size());
        for(int e=p*PAGE_SIZE;e<Math.min(entries.size(),(p+1)*PAGE_SIZE);e++) {
            if(!entries.get(e).isJsonObject()) continue;JsonObject actual=entries.get(e).getAsJsonObject();String path="pools/"+index+"/entries/"+e;
            row(v,catalog.entrySummary(originals.get(e).getAsJsonObject()),"Entry "+e+" | weight "+integer(actual,"weight",1)+" | "+ruleState("loot_table",id,path),JsonViews.request("entry","source",id,"path",path));
        }
        JsonObject pageReq=JsonViews.request("pool","source",id);pageReq.addProperty("pool",index);pagination(v,pageReq,p,entries.size());
        action(v,"All pools in this table",JsonViews.request("table","source",id),true);home(v);return v;
    }
    private JsonObject entry(JsonObject req) {
        String id=bounded(req,"source",256),path=bounded(req,"path",100);JsonObject original=RuleEngine.entry(catalog.original("loot_table",id),path);
        JsonObject table=effectiveTable(id,rules());JsonObject current=RuleEngine.entry(table,path);int[] loc=location(path);
        JsonObject v=base("Loot source entry","entry");line(v,id+" / "+path);line(v,catalog.entrySummary(original));line(v,"Current state: "+ruleState("loot_table",id,path));provenance(v,"loot_table",id);
        for(String s:Odds.describe(table,loc[0],loc[1],!catalog.originals("loot_modifiers").isEmpty())) line(v,s);
        String editability=editability(id,original);boolean editable=editability.isBlank();if(!editable)line(v,"Read-only: "+editability);
        String type=str(original,"type","");
        if(type.equals("minecraft:tag")) {
            line(v,"Scope: the WHOLE tag entry. Per-item exclusion within an expanded tag is not supported in this beta. Other uses of the tag are unaffected.");
            action(v,"See loaded tag members",JsonViews.request("tag","tag",str(original,"name","")),true);
        }
        if(type.equals("minecraft:loot_table")) {
            line(v,"Scope: this whole nested-table reference, including every item it can generate. Editing the shared child table affects all of its callers.");
            String child=str(original,"value","");if(!child.isBlank()&&catalog.originals("loot_table").containsKey(child))action(v,"Open referenced table",JsonViews.request("table","source",child),true);
        }
        if(type.equals("minecraft:item")) action(v,"All sources for this item",JsonViews.request("sources","item",str(original,"name","")),true);
        JsonObject p=previewRequest("loot_table",id,path,"disable");action(v,"Preview disable entry",p,editable);
        action(v,"Preview restore original",previewRequest("loot_table",id,path,"restore"),hasRule("loot_table",id,path));
        if(editable) {JsonObject w=new JsonObject();w.addProperty("value",integer(current,"weight",1));w.add("request",previewRequest("loot_table",id,path,"weight"));v.add("weightInput",w);}
        JsonObject same=JsonViews.request("pool","source",id);same.addProperty("pool",loc[0]);action(v,"See related entries in same pool",same,true);home(v);return v;
    }
    private String editability(String id,JsonObject entry) {
        if(!RuleEngine.editable(entry)) return "Compound, dynamic or custom entry type is unsupported for edits. The original resource is preserved.";
        if(!loadedLoot(id)) return "Table is not loaded (possibly conditional). Its original conditions are preserved.";
        try { verifyLoot(id,effectiveTable(id,rules())); return ""; }
        catch(Exception e) { return "Loaded table differs from supported JSON (possibly another mod's load event): "+message(e); }
    }
    private JsonObject recipe(JsonObject req) {
        String id=bounded(req,"source",256);JsonObject v=base("Recipe source","recipe");line(v,id);
        boolean captured=catalog.originals("recipe").containsKey(id);boolean loaded=server.getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent();
        line(v,"Loaded recipe: "+loaded+". Manager state: "+ruleState("recipe",id,"")+".");
        if(captured) {
            provenance(v,"recipe",id);JsonObject json=catalog.original("recipe",id).getAsJsonObject();line(v,"Recipe type: "+str(json,"type","unknown"));
            line(v,"Restoring removes this manager's override and honors the original datapack conditions. It cannot force another pack's disabled recipe on.");
            if(!Catalog.array(json,"neoforge:conditions").isEmpty())line(v,"Conditional recipe: availability is decided by the original condition codec.");
        }else line(v,"Read-only: programmatically created recipe has no captured JSON resource.");
        action(v,"Preview disable recipe",previewRequest("recipe",id,"","disable"),captured&&loaded);
        action(v,"Preview restore original recipe",previewRequest("recipe",id,"","restore"),hasRule("recipe",id,""));home(v);return v;
    }
    private JsonObject tag(JsonObject req) {
        String tag=bounded(req,"tag",256);List<String> ids=new ArrayList<>(catalog.tagItems(tag));JsonObject v=base("Loaded item tag","tag");line(v,"#"+tag);line(v,"Read-only membership from this server's current tag registry. Optional missing items and layered datapacks affect membership. Whole source-entry edits do not alter the tag globally.");
        int p=page(req,ids.size());for(int i=p*PAGE_SIZE;i<Math.min(ids.size(),(p+1)*PAGE_SIZE);i++)row(v,catalog.itemName(ids.get(i)),ids.get(i),JsonViews.request("sources","item",ids.get(i)));
        pagination(v,JsonViews.request("tag","tag",tag),p,ids.size());home(v);return v;
    }
    private JsonObject modifier(JsonObject req) {
        String id=bounded(req,"source",256);JsonObject v=base("Loot modifier — read-only","modifier");line(v,id);provenance(v,"loot_modifiers",id);
        line(v,"Discovery only. The enabled list, conditions, load order, custom code and scripted effects are not evaluated by this editor. This resource may not be active. No weight or probability is inferred.");
        line(v,shortJson(catalog.original("loot_modifiers",id),1500));home(v);return v;
    }
    private void provenance(JsonObject v,String domain,String id) {
        line(v,"Selected source pack: "+catalog.sourcePack(domain,id));line(v,"Original canonical JSON SHA-256: "+RuleEngine.hash(catalog.original(domain,id)));
    }
    private JsonObject previewRequest(String domain,String id,String path,String op) {
        JsonObject r=JsonViews.request("preview","domain",domain,"source",id,"path",path,"operation",op);r.addProperty("version",version);return r;
    }
    private JsonObject preview(ServerPlayer player,JsonObject req) {
        requireRevision(req);String domain=bounded(req,"domain",32),id=bounded(req,"source",256),path=bounded(req,"path",100),operation=str(req,"operation","");
        if(!Set.of("recipe","loot_table").contains(domain))throw new IllegalArgumentException("Source domain is read-only");
        JsonElement original=catalog.original(domain,id);String key=domain+"|"+id+"|"+path;List<Rule> candidate;
        if(operation.equals("restore")) {if(!hasRule(domain,id,path))throw new IllegalArgumentException("There is no manager override to restore");candidate=RuleEngine.remove(rules(),key);}
        else {Rule rule=new Rule(domain,id,path,operation,integer(req,"value",0),RuleEngine.hash(original));RuleEngine.validateRule(rule);
            if(domain.equals("loot_table")) {String reason=editability(id,RuleEngine.entry(original,path));if(!reason.isBlank())throw new IllegalArgumentException("Read-only: "+reason);}
            else if(server.getRecipeManager().byKey(ResourceLocation.parse(id)).isEmpty())throw new IllegalArgumentException("Recipe is already inactive; original conditions cannot be overridden");
            candidate=RuleEngine.replace(rules(),rule);}
        validate(candidate);String summary=operation+" "+domain+" "+id+" "+path;JsonObject v=previewView(player,candidate,summary);
        line(v,"Scope: installation-wide server rule for exactly "+domain+" "+id+(path.isBlank()?"":" / "+path)+". Other independent sources are not edited.");
        if(domain.equals("recipe")) {line(v,"Before: "+ruleState(domain,id,path));line(v,"After: "+(operation.equals("restore")?"original datapack behavior and conditions":"recipe absent from loaded recipe manager"));}
        else {
            JsonObject before=effectiveTable(id,rules()),after=effectiveTable(id,candidate);int[] loc=location(path);
            line(v,"Before entry: "+shortJson(RuleEngine.entry(before,path),1300));line(v,"After entry: "+shortJson(RuleEngine.entry(after,path),1300));
            List<String> parents=catalog.parents(id);line(v,"Shared table scope: "+parents.size()+" direct parent table(s) reference this table; every caller of this edited table sees the change.");
            for(String parent:parents.stream().limit(12).toList())line(v,"Parent: "+parent);
            if(parents.size()>12)line(v,"Additional parents are recorded by source discovery/export.");
            line(v,"Related pool changes: surviving entries may receive more or less selection share; no sibling JSON is edited.");
            JsonArray siblings=Catalog.array(Catalog.array(before,"pools").get(loc[0]).getAsJsonObject(),"entries");
            for(int i=0;i<Math.min(siblings.size(),12);i++)line(v,"Pool entry "+i+": "+catalog.entrySummary(siblings.get(i).getAsJsonObject())+"; weight "+integer(siblings.get(i).getAsJsonObject(),"weight",1)+" -> "+integer(Catalog.array(Catalog.array(after,"pools").get(loc[0]).getAsJsonObject(),"entries").get(i).getAsJsonObject(),"weight",1));
            if(siblings.size()>12)line(v,"Pool has more than 12 entries; use same-pool navigation for the rest.");
            for(String line:Odds.describe(before,loc[0],loc[1],!catalog.originals("loot_modifiers").isEmpty()))line(v,"Before — "+line);
            for(String line:Odds.describe(after,loc[0],loc[1],!catalog.originals("loot_modifiers").isEmpty()))line(v,"After — "+line);
            String type=str(RuleEngine.entry(before,path),"type","");
            if(type.equals("minecraft:tag"))line(v,"Whole tag entry: every currently eligible member is affected at this source. Per-member exclusions are unsupported.");
            if(type.equals("minecraft:loot_table"))line(v,"Whole nested reference: every child output is affected at this source, not only the searched item.");
            if(operation.equals("weight")&&integer(req,"value",0)==0)line(v,"A zero weight alone can still be raised by nonzero quality and luck. Disable explicitly zeros both weight and quality.");
        }
        for(String warning:catalog.progressionWarnings(domain,id,path))line(v,warning);
        line(v,"Changes apply to future loot generation and recipe availability. Existing items, already-filled chests, inventories, advancements and quest eligibility are preserved.");return v;
    }
    private JsonObject previewView(ServerPlayer player,List<Rule> candidate,String summary) {
        if(candidate.equals(rules()))throw new IllegalArgumentException("No change: these values already match the current manager rules");
        String token=UUID.randomUUID().toString();previews.put(player.getUUID(),new Preview(token,version,System.currentTimeMillis()+300000,List.copyOf(candidate),summary));
        JsonObject v=base("Review before applying","preview");v.addProperty("previewToken",token);line(v,summary);line(v,"Apply saves a backup, validates the complete rule set, reloads resources and verifies the loaded result. Failed verification rolls back. Preview expires in 5 minutes.");
        JsonObject apply=JsonViews.request("apply","token",token);apply.addProperty("version",version);action(v,"Apply reviewed change",apply,true);home(v);return v;
    }
    private JsonObject applyPreview(ServerPlayer player,JsonObject req) {
        requireRevision(req);Preview p=previews.remove(player.getUUID());
        if(p==null||!p.token.equals(str(req,"token",""))||p.version!=version||p.expires<System.currentTimeMillis())throw new IllegalArgumentException("Preview is missing, expired or stale; review the current state again");
        MinecraftServer target=server;long epoch=session;
        CompletableFuture<String> future=apply(player.createCommandSourceStack(),p.candidate);
        if(future.isDone()) {
            try{return appliedView(p.summary,future.join());}catch(Exception failure){return error(message(failure));}
        }
        future.whenComplete((backup,failure)->target.execute(()->{
            if(server!=target||session!=epoch)return;
            notifications.add(()->{
                if(player.hasPermissions(2))ManagerNetwork.sendView(player,failure==null?appliedView(p.summary,backup):error(message(failure)));
                else {JsonObject close=new JsonObject();close.addProperty("close",true);close.addProperty("message","Editor permission was revoked.");ManagerNetwork.sendView(player,close);}
            });
        }));
        JsonObject v=base("Applying change","pending");v.addProperty("status","busy");line(v,"Preparing backup, reloading and verifying actual server data. Please wait.");return v;
    }
    private JsonObject appliedView(String summary,String backup){JsonObject response=base("Change verified","result");line(response,summary);line(response,"Saved backup: "+backup);action(response,"Backups / rollback",JsonViews.request("backups"),true);home(response);return response;}
    private void requireRevision(JsonObject req) {
        if(!req.has("version")||req.get("version").getAsLong()!=version)throw new IllegalArgumentException("Server revision changed; reopen the source and review again");
    }
    private JsonObject backups() throws IOException {
        JsonObject v=base("Backups and rollback","backups");line(v,"Rollback restores a full manager rule snapshot, revalidates it against current source hashes, then reloads and verifies. It does not restore items or world contents.");
        List<String> ids=store.backups();for(String id:ids.stream().limit(40).toList())row(v,id,"Review before rollback",JsonViews.request("preview_rollback","backup",id));
        if(ids.size()>40)line(v,"Only the newest 40 are shown; older backup files remain on the server.");home(v);return v;
    }
    private JsonObject previewRollback(ServerPlayer player,JsonObject req) throws IOException {
        String id=bounded(req,"backup",100);List<Rule> candidate=store.readBackup(id);validate(candidate);JsonObject v=previewView(player,candidate,"Rollback to backup "+id);
        line(v,"Complete manager rule set: "+rules().size()+" -> "+candidate.size()+" overrides.");
        Map<String,Rule> old=byKey(rules()),next=byKey(candidate);Set<String> keys=new TreeSet<>(old.keySet());keys.addAll(next.keySet());
        for(String key:keys)if(!Objects.equals(old.get(key),next.get(key)))line(v,key+": "+(old.containsKey(key)?old.get(key).action()+" weight "+old.get(key).weight():"original")+" -> "+(next.containsKey(key)?next.get(key).action()+" weight "+next.get(key).weight():"original"));
        line(v,"Progression: restoring source availability can affect progression. Quest eligibility, inventory and existing chest contents will not be changed.");return v;
    }
    private JsonObject export() throws IOException {
        Path rulesFile=store.export(rules());Path audit=directory.resolve("exports").resolve("sources-"+UUID.randomUUID()+".json");Files.createDirectories(audit.getParent());
        Files.writeString(audit,new GsonBuilder().setPrettyPrinting().create().toJson(catalog.exportSnapshot(rules())),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        JsonObject v=base("Export saved on server","export");line(v,"Rules: config/loot_recipe_manager/exports/"+rulesFile.getFileName());line(v,"Source audit: config/loot_recipe_manager/exports/"+audit.getFileName());
        line(v,"Export contains source IDs, selected packs, canonical JSON hashes, original JSON and manager rules. It does not claim all hardcoded mechanics are known. Export alone changes no rules.");home(v);return v;
    }
    public CompletableFuture<String> apply(CommandSourceStack actor,List<Rule> candidate) {
        if(!actor.hasPermission(2))return CompletableFuture.failedFuture(new SecurityException("Permission denied"));
        if(server==null||actor.getServer()!=server)return CompletableFuture.failedFuture(new IllegalStateException("Wrong server"));
        if(busy||!lockedReason.isBlank())return CompletableFuture.failedFuture(new IllegalStateException("Editor unavailable: "+lockedReason));
        if(ServerReloads.active(server))return CompletableFuture.failedFuture(new IllegalStateException("Server resources are reloading; wait for completion and review the change again."));
        List<Rule> previous=List.copyOf(rules());List<Rule> next=List.copyOf(candidate);
        try { validate(next);auditSummary(previous,next,"pending"); } catch(Exception e) { return CompletableFuture.failedFuture(e); }
        if(next.equals(previous))return CompletableFuture.failedFuture(new IllegalArgumentException("No rule changes to apply"));
        String actorName=actor.getEntity() instanceof ServerPlayer p?p.getGameProfile().getName()+"/"+p.getUUID():actor.getTextName();CompletableFuture<String> result=new CompletableFuture<>();busy=true;transactionFuture=result;transactionPrevious=previous;String backup;
        MinecraftServer target=server;long epoch=session;
        try {backup=store.begin(previous,next,actorName);lastBackup=backup;RuntimeHooks.setRules(next);}
        catch(Exception e){busy=false;transactionFuture=null;return CompletableFuture.failedFuture(e);}
        reload(target).whenComplete((unused,failure)->target.execute(()->{
            if(server!=target||session!=epoch)return;
            try {
                if(failure!=null)throw new IllegalStateException("Resource reload failed",failure);
                verify(previous,next);refresh();store.commit(actorName,auditSummary(previous,next,backup));
            }catch(Exception failed){rollback(actorName,previous,next,failed,result);return;}
            // Persistence has committed. UI delivery failures must never roll back only memory.
            busy=false;transactionFuture=null;
            try{invalidate("Rules changed and were verified. Reopen the source for current values.");}catch(Exception ui){LOG.warn("Rule commit succeeded; editor notification failed",ui);}
            result.complete(backup);
        }));return result;
    }
    public CompletableFuture<String> restore(CommandSourceStack actor,String backup) {
        if(!actor.hasPermission(2))return CompletableFuture.failedFuture(new SecurityException("Permission denied"));
        try{return apply(actor,store.readBackup(backup));}catch(Exception e){return CompletableFuture.failedFuture(e);}
    }
    private void rollback(String actor,List<Rule> previous,List<Rule> failedRules,Exception failure,CompletableFuture<String> result) {
        LOG.error("Manager edit failed; restoring previous rules",failure);
        try {store.rollbackPending(actor);RuntimeHooks.setRules(previous);}
        catch(Exception e){storageFault=true;lockedReason="Rollback persistence failed; editing is locked. Restore the recorded backup and restart the complete server process.";busy=false;transactionFuture=null;result.completeExceptionally(new IllegalStateException(lockedReason,e));return;}
        MinecraftServer target=server;long epoch=session;
        reload(target).whenComplete((unused,rollbackFailure)->target.execute(()->{
            if(server!=target||session!=epoch)return;
            try {if(rollbackFailure!=null)throw new IllegalStateException("Rollback reload failed",rollbackFailure);verify(failedRules,previous);refresh();}
            catch(Exception e){lockedReason="Rollback reload verification failed; editing is locked. Previous rules are saved; restart and inspect server logs.";busy=false;transactionFuture=null;LOG.error(lockedReason,e);result.completeExceptionally(new IllegalStateException(lockedReason,e));return;}
            busy=false;transactionFuture=null;
            try{invalidate("An edit failed and the previous rules were restored.");}catch(Exception ui){LOG.warn("Rollback succeeded; editor notification failed",ui);}
            result.completeExceptionally(new IllegalStateException("Edit rejected; previous rules restored. "+message(failure),failure));
        }));
    }
    private void validate(List<Rule> candidate) {
        if(candidate.size()>2000)throw new IllegalArgumentException("Maximum 2000 rules");
        RuleEngine.apply("recipe",catalog().originals("recipe"),candidate);
        Map<String,JsonElement> changed=RuleEngine.apply("loot_table",catalog().originals("loot_table"),candidate);
        for(String id:changedTables(rules(),candidate))decode(changed.get(id));
    }
    private static CompletableFuture<Void> reload(MinecraftServer target){
        try{return ServerReloads.managerReload(target);}
        catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }
    private String auditSummary(List<Rule> previous,List<Rule> next,String backup){
        Map<String,Rule>a=byKey(previous),b=byKey(next);Set<String>keys=new TreeSet<>(a.keySet());keys.addAll(b.keySet());
        StringBuilder summary=new StringBuilder("Verified changes; backup "+backup+": ");
        for(String key:keys)if(!Objects.equals(a.get(key),b.get(key))){summary.append(key).append(" ").append(a.containsKey(key)?a.get(key).action()+"/"+a.get(key).weight():"original").append(" -> ").append(b.containsKey(key)?b.get(key).action()+"/"+b.get(key).weight():"original").append("; ");}
        if(summary.length()>32000)throw new IllegalArgumentException("Change batch exceeds the complete audit-summary limit; split the changes into smaller reviewed batches");
        return summary.toString();
    }
    private void verify(List<Rule> previous,List<Rule> candidate) {
        // Restoring a rule removes its transform-time hash guard, so compare both
        // sides of the reviewed change against the actual newly loaded generation.
        RuntimeHooks.Snapshot loaded=RuntimeHooks.captured(server.getResourceManager());
        Map<String,Rule> oldRules=byKey(previous),newRules=byKey(candidate);Set<String> targets=new HashSet<>(oldRules.keySet());targets.addAll(newRules.keySet());
        for(String key:targets) {
            Rule r=newRules.containsKey(key)?newRules.get(key):oldRules.get(key);
            JsonElement raw=loaded.domain(r.domain()).get(r.source());
            if(raw==null||!RuleEngine.hash(raw).equals(RuleEngine.hash(catalog.original(r.domain(),r.source()))))
                throw new IllegalStateException("Source changed during reload; reviewed restoration no longer matches: "+r.source());
        }
        for(Rule r:candidate)if(r.domain().equals("recipe")&&server.getRecipeManager().byKey(ResourceLocation.parse(r.source())).isPresent())throw new IllegalStateException("Recipe is still active after disable: "+r.source());
        for(Rule old:previous)if(old.domain().equals("recipe")&&!hasRule(candidate,old.domain(),old.source(),old.path())) {
            JsonElement original=catalog.original("recipe",old.source());
            if(original.isJsonObject()&&Catalog.array(original.getAsJsonObject(),"neoforge:conditions").isEmpty()
                    &&server.getRecipeManager().byKey(ResourceLocation.parse(old.source())).isEmpty())throw new IllegalStateException("Unconditional recipe did not restore: "+old.source());
        }
        Map<String,JsonElement> expected=RuleEngine.apply("loot_table",catalog.originals("loot_table"),candidate);
        for(String id:changedTables(previous,candidate))verifyLoot(id,expected.get(id).getAsJsonObject());
    }
    private LootTable decode(JsonElement json) {
        if(json==null)throw new IllegalArgumentException("Missing loot table");
        // This provider includes the active reloadable registries as well as
        // static registries; reloadableRegistries().lookup() only supplies getters.
        return LootTable.DIRECT_CODEC.parse(RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup()),json).getOrThrow();
    }
    private void verifyLoot(String id,JsonObject expected) {
        if(!loadedLoot(id))throw new IllegalStateException("Expected table is not loaded: "+id);
        var ops=RegistryOps.create(JsonOps.INSTANCE,server.getServerResources().managers().getRegistryLookup());
        JsonElement encodedExpected=LootTable.DIRECT_CODEC.encodeStart(ops,decode(expected)).getOrThrow();
        LootTable actual=server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)));
        JsonElement encodedActual=LootTable.DIRECT_CODEC.encodeStart(ops,actual).getOrThrow();
        stripGeneratedPoolNames(expected,encodedExpected);stripGeneratedPoolNames(expected,encodedActual);
        if(!RuleEngine.hash(encodedExpected).equals(RuleEngine.hash(encodedActual)))throw new IllegalStateException("Loaded table differs from reviewed JSON: "+id);
    }
    private void stripGeneratedPoolNames(JsonObject raw,JsonElement encoded) {
        JsonArray original=Catalog.array(raw,"pools"),pools=Catalog.array(encoded.getAsJsonObject(),"pools");
        for(int i=0;i<Math.min(original.size(),pools.size());i++)if(!original.get(i).getAsJsonObject().has("name"))pools.get(i).getAsJsonObject().remove("name");
    }
    private boolean loadedLoot(String id) {
        return server.reloadableRegistries().lookup().lookupOrThrow(Registries.LOOT_TABLE).get(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id))).isPresent();
    }
    private Set<String> changedTables(List<Rule> old,List<Rule> next) {
        Map<String,Rule>a=byKey(old),b=byKey(next);Set<String>keys=new HashSet<>(a.keySet());keys.addAll(b.keySet());Set<String>ids=new TreeSet<>();
        for(String key:keys)if(!Objects.equals(a.get(key),b.get(key))){Rule r=b.containsKey(key)?b.get(key):a.get(key);if(r.domain().equals("loot_table"))ids.add(r.source());}return ids;
    }
    private Map<String,Rule> byKey(List<Rule> rules){Map<String,Rule>m=new TreeMap<>();rules.forEach(r->m.put(r.key(),r));return m;}
    private JsonObject effectiveTable(String id,List<Rule> rules){return RuleEngine.apply("loot_table",Map.of(id,catalog.original("loot_table",id)),rules.stream().filter(r->r.domain().equals("loot_table")&&r.source().equals(id)).toList()).get(id).getAsJsonObject();}
    private boolean hasRule(String domain,String id,String path){return hasRule(rules(),domain,id,path);}
    private boolean hasRule(List<Rule> list,String domain,String id,String path){return list.stream().anyMatch(r->r.domain().equals(domain)&&r.source().equals(id)&&r.path().equals(path));}
    private String ruleState(String domain,String id,String path){return rules().stream().filter(r->r.domain().equals(domain)&&r.source().equals(id)&&r.path().equals(path)).map(r->r.action().equals("disable")?"disabled by manager":"weight override "+r.weight()).findFirst().orElse("original datapack behavior");}
    private int[] location(String path){String[]p=path.split("/");if(p.length!=4||!p[0].equals("pools")||!p[2].equals("entries"))throw new IllegalArgumentException("Only direct pool entries are supported");return new int[]{Integer.parseInt(p[1]),Integer.parseInt(p[3])};}
    private String shortJson(JsonElement value,int max){String text=value.toString();return text.length()<=max?text:text.substring(0,max)+"… (full JSON in export)";}
    private static String message(Throwable failure){Throwable t=failure;while(t.getCause()!=null&&t.getCause()!=t)t=t.getCause();String m=t.getMessage();return m==null?t.getClass().getSimpleName():m;}
    private void invalidate(String reason){previews.clear();if(server==null)return;for(UUID id:List.copyOf(viewers)){ServerPlayer player=server.getPlayerList().getPlayer(id);if(player!=null){JsonObject v=player.hasPermissions(2)?base("Server state changed","refresh"):error("Permission denied");line(v,reason);home(v);ManagerNetwork.sendView(player,v);}}}
}
