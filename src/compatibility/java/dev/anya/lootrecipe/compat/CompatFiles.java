package dev.anya.lootrecipe.compat;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Coordination contains only this run's synthetic fixture signals, never real server data. */
public final class CompatFiles {
    public static final String ID = "loot_recipe_manager_compat";
    public static final String TABLE = ID + ":selected";
    public static final String RECIPE = ID + ":diamond";
    public static final String ENTRY = "pools/0/entries/0";
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String KIND = System.getProperty("lrm.compat.kind", "");
    public static final String PHASE = System.getProperty("lrm.compat.phase", "");
    public static final String PROCESS_SESSION = UUID.randomUUID().toString();
    public static final Path ROOT = Path.of(System.getProperty("lrm.compat.root", "missing-compat-root")).toAbsolutePath().normalize();
    private CompatFiles() {}
    public static void guard() throws Exception {
        require("true".equals(System.getenv("GITHUB_ACTIONS")), "Compatibility fixture is GitHub-hosted only");
        require("WeepingAngeIs/zLoot-and-Recipe-Manager".equals(System.getenv("GITHUB_REPOSITORY")), "Wrong repository");
        require("codex/loot-recipe-manager-20261130".equals(System.getenv("GITHUB_REF_NAME")), "Wrong branch");
        require(ROOT.getFileName().toString().equals("compat-coordination") && Files.isDirectory(ROOT), "Missing disposable coordination directory");
        JsonObject marker = read("fixture-marker.json");
        require(marker.get("run").getAsString().equals(System.getenv("GITHUB_RUN_ID"))
                && marker.get("commit").getAsString().equals(System.getenv("GITHUB_SHA")), "Fixture marker differs from this hosted run");
    }
    public static JsonObject read(String file) throws Exception {
        Path p = path(file);
        require(Files.size(p) <= 2_097_152, "Oversized fixture report");
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }
    public static Path path(String name) {
        require(name.matches("[a-zA-Z0-9_.-]+"), "Invalid fixture filename");
        return ROOT.resolve(name);
    }
    public static void write(String name, JsonObject data) throws Exception {
        Path dst=path(name), tmp=path(".tmp-"+UUID.randomUUID()+".json");
        Files.writeString(tmp,GSON.toJson(data)+"\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        Files.move(tmp,dst,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    public static JsonObject metadata() {
        JsonObject d=new JsonObject();
        d.addProperty("sourceCommit",System.getenv("GITHUB_SHA"));
        d.addProperty("runId",System.getenv("GITHUB_RUN_ID"));
        d.addProperty("runAttempt",System.getenv("GITHUB_RUN_ATTEMPT"));
        d.addProperty("runUrl","https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+System.getenv("GITHUB_RUN_ID"));
        d.addProperty("kind",KIND);d.addProperty("phase",PHASE);
        d.addProperty("processId",ProcessHandle.current().pid());
        d.addProperty("processSession",PROCESS_SESSION);
        return d;
    }
    public static String hash(byte[] bytes) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    public static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
}
