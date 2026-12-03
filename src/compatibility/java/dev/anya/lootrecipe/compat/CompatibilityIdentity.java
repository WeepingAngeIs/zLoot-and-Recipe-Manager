package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion;
import static dev.anya.lootrecipe.compat.CompatFiles.*;

public final class CompatibilityIdentity {
    private CompatibilityIdentity(){}
    public static void verify() throws Exception {
        JsonObject d=metadata(); JsonArray classes=new JsonArray();
        require(SharedConstants.getCurrentVersion().getName().equals("1.21.1"),"Wrong Minecraft");
        require(NeoForgeVersion.getVersion().equals("21.1.249"),"Wrong NeoForge");
        require(Runtime.version().feature()==21,"Wrong Java");
        d.addProperty("minecraft","1.21.1");d.addProperty("neoforge","21.1.249");d.addProperty("javaFeature",21);
        d.addProperty("javaRuntimeVersion",System.getProperty("java.runtime.version"));
        Path fixture=Path.of(System.getProperty("lrm.compat.expectedFixture")).toRealPath();
        checkMod(ID,fixture);classes.add(checkClass(CompatibilityFixture.class,fixture));classes.add(checkClass(CompatibilityIdentity.class,fixture));
        if(PHASE.equals("stack"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                (KIND.equals("server")?"StackServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
        if(PHASE.startsWith("recovery-"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                (KIND.equals("server")?"RecoveryServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
        if(PHASE.equals("crafting"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                (KIND.equals("server")?"CraftingServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
        if(Set.of("chests","nested-chests","nested-restore").contains(PHASE))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                (KIND.equals("server")?"ChestServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
        if(PHASE.startsWith("chest-"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                (KIND.equals("server")?"ChestRestartServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
        if(PHASE.equals("panel")){
            classes.add(checkClass(Class.forName("dev.anya.lootrecipe.compat."+
                    (KIND.equals("server")?"DedicatedServerDriver":"DedicatedClientDriver"),false,CompatibilityIdentity.class.getClassLoader()),fixture));
            if(KIND.equals("addon-client"))classes.add(checkClass(Class.forName(
                    "dev.anya.lootrecipe.compat.PanelVisualProbe",false,CompatibilityIdentity.class.getClassLoader()),fixture));
        }
        d.add("fixtureJar",identity(fixture));
        boolean addon=!KIND.equals("bare-client");
        require(ModList.get().isLoaded("loot_recipe_manager")==addon,"Unexpected addon presence");
        d.addProperty("addonLoaded",addon);
        if(addon){
            Path jar=Path.of(System.getProperty("lrm.compat.expectedJar")).toRealPath();
            checkMod("loot_recipe_manager",jar);
            for(String name:List.of("dev.anya.lootrecipe.ManagerService","dev.anya.lootrecipe.RuntimeHooks","dev.anya.lootrecipe.core.RuleEngine","dev.anya.lootrecipe.core.ReloadGate","dev.anya.lootrecipe.ServerReloads","dev.anya.lootrecipe.net.ManagerNetwork"))
                classes.add(checkClass(Class.forName(name,false,CompatibilityIdentity.class.getClassLoader()),jar));
            if(KIND.equals("addon-client"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.client.ManagerScreen",false,CompatibilityIdentity.class.getClassLoader()),jar));
            d.add("productionJar",identity(jar));
            if(PHASE.startsWith("recovery-")||PHASE.equals("panel")||PHASE.equals("crafting")||PHASE.equals("chests")||PHASE.startsWith("chest-")||PHASE.equals("nested-chests")||PHASE.equals("nested-restore"))classes.add(checkClass(Class.forName("dev.anya.lootrecipe.core.RuleStore",false,CompatibilityIdentity.class.getClassLoader()),jar));
            require(identity(jar).get("sha256").getAsString().equals(System.getenv("LRM_EXPECTED_SHA256")),"Production JAR differs from pre-launch digest");
        }else{
            require(CompatibilityIdentity.class.getClassLoader().getResource("dev/anya/lootrecipe/LootRecipeManager.class")==null,"Addon class remains on bare-client classpath");
            d.addProperty("addonClassResourceAbsent",true);
        }
        d.add("classOrigins",classes);d.addProperty("status","passed");
        d.addProperty("scope","Packaged runtime identity only; no scenario result implied");
        write("identity-"+KIND+"-"+PHASE+".json",d);
    }
    public static JsonObject identity(Path p) throws Exception {
        JsonObject d=new JsonObject();d.addProperty("file",p.getFileName().toString());d.addProperty("bytes",Files.size(p));d.addProperty("sha256",hash(Files.readAllBytes(p)));return d;
    }
    private static void checkMod(String id,Path expected)throws Exception{
        var file=ModList.get().getModFileById(id);require(file!=null,"Missing mod "+id);
        require(Files.isSameFile(file.getFile().getFilePath(),expected),"Mod did not load expected archive "+id);
    }
    private static JsonObject checkClass(Class<?> c,Path expected)throws Exception{
        require(Files.isRegularFile(expected)&&expected.toString().endsWith(".jar"),"Expected a JAR");
        URL code=c.getProtectionDomain().getCodeSource().getLocation();
        require(Files.isSameFile(origin(code),expected),"Code source differs "+c.getName());
        String entry=c.getName().replace('.','/')+".class";URL resource=c.getResource("/"+entry);
        require(resource!=null&&Files.isSameFile(origin(resource),expected),"Class resource origin differs");
        try(var in=resource.openStream();var zip=new ZipFile(expected.toFile());var raw=zip.getInputStream(zip.getEntry(entry))){
            require(Arrays.equals(in.readAllBytes(),raw.readAllBytes()),"Class resource bytes differ");
        }
        JsonObject d=new JsonObject();d.addProperty("class",c.getName());d.addProperty("archive",expected.getFileName().toString());
        d.addProperty("codeSourceMatchesJar",true);d.addProperty("resourceBytesMatchJar",true);return d;
    }
    private static Path origin(URL url)throws Exception{
        URI uri=url.toURI();
        if(uri.getScheme().equals("union")){
            Object fs=Path.of(uri).getFileSystem();
            require(fs.getClass().getName().equals("cpw.mods.niofs.union.UnionFileSystem"),"Unknown union filesystem");
            return ((Path)fs.getClass().getMethod("getPrimaryPath").invoke(fs)).toRealPath();
        }
        if(uri.getScheme().equals("jar"))return Path.of(((JarURLConnection)url.openConnection()).getJarFileURL().toURI()).toRealPath();
        require(uri.getScheme().equals("file"),"Unknown archive scheme");return Path.of(uri).toRealPath();
    }
}
