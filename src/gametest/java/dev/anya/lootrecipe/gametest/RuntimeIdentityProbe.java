package dev.anya.lootrecipe.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.RuntimeHooks;
import dev.anya.lootrecipe.core.RuleEngine;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipFile;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion;

/**
 * Test-fixture-only identity check. A passing identity establishes which archives
 * were loaded, not that the later GameTests or visual scenarios passed.
 */
public final class RuntimeIdentityProbe {
    private static final String PREFIX = "loot_recipe_manager.";
    private static final String MAIN_ID = "loot_recipe_manager";
    private static final String SMOKE_ID = "loot_recipe_manager_smoke";

    private RuntimeIdentityProbe() {}

    /** Called by the fixture constructor, before either server or client evidence. */
    public static void verifyIfRequested() {
        String configuredJar = System.getProperty(PREFIX + "expectedJar", "");
        if (configuredJar.isBlank()) return;
        Path report = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize().resolve("runtime-identity.json");
        Path temporary = null;
        try {
            Files.deleteIfExists(report); // An old proof must not survive a failed launch.
            if ("server-gametest".equals(System.getProperty(PREFIX + "runtimeKind"))) {
                Files.deleteIfExists(report.resolveSibling("gametest-results.json"));
            }
            require(Boolean.getBoolean(PREFIX + "packagedVerification"), "Packaged verification flag is absent");
            Path main = archiveProperty("expectedJar");
            Path fixture = archiveProperty("expectedFixtureJar");
            require(!Files.isSameFile(main, fixture), "Production and fixture archives must be distinct");
            requireModArchive(MAIN_ID, main);
            requireModArchive(ManagerTestMod.ID, fixture);

            String minecraft = SharedConstants.getCurrentVersion().getName();
            String neoforge = NeoForgeVersion.getVersion();
            require(minecraft.equals("1.21.1"), "Unexpected Minecraft version: " + minecraft);
            require(neoforge.equals("21.1.249"), "Unexpected NeoForge version: " + neoforge);
            require(Runtime.version().feature() == 21, "Expected Java 21");

            JsonArray classes = new JsonArray();
            for (Class<?> type : List.of(ManagerService.class, RuntimeHooks.class, RuleEngine.class)) {
                classes.add(requireClassArchive(type, main));
            }
            classes.add(requireClassArchive(RuntimeIdentityProbe.class, fixture));
            classes.add(requireClassArchive(ManagerTestMod.class, fixture));

            JsonObject result = new JsonObject();
            result.addProperty("schemaVersion", 1);
            result.addProperty("status", "passed");
            result.addProperty("scope", "Loaded packaged archive identity only; scenario results are reported separately");
            result.addProperty("runtimeKind", requiredProperty("runtimeKind"));
            result.addProperty("minecraft", minecraft);
            result.addProperty("neoforge", neoforge);
            result.addProperty("javaRuntimeVersion", System.getProperty("java.runtime.version", "unknown"));
            result.addProperty("javaVendor", System.getProperty("java.vendor", "unknown"));
            result.addProperty("javaFeature", Runtime.version().feature());
            result.addProperty("sourceCommit", environment("GITHUB_SHA", "[0-9a-f]{40}"));
            result.addProperty("workflowRun", environment("GITHUB_RUN_ID", "[0-9]+"));
            result.add("productionJar", identity(main));
            result.add("fixtureJar", identity(fixture));
            result.add("classOrigins", classes);

            if (!System.getProperty(PREFIX + "expectedSmokeJar", "").isBlank()) {
                Path smoke = archiveProperty("expectedSmokeJar");
                require(!Files.isSameFile(main, smoke) && !Files.isSameFile(fixture, smoke),
                        "Client fixture must have its own archive");
                requireModArchive(SMOKE_ID, smoke);
                result.add("clientFixtureJar", identity(smoke));
                Class<?> clientFixture = Class.forName("dev.anya.lootrecipe.smoke.ClientSmokeMod", false,
                        RuntimeIdentityProbe.class.getClassLoader());
                classes.add(requireClassArchive(clientFixture, smoke));
            }

            // A caller may independently fingerprint before launch and require an exact match.
            String expectedHash = System.getenv("LOOT_RECIPE_MANAGER_EXPECTED_SHA256");
            if (expectedHash != null && !expectedHash.isBlank()) {
                require(expectedHash.matches("[0-9a-f]{64}"), "Malformed expected archive SHA-256");
                require(expectedHash.equals(result.getAsJsonObject("productionJar").get("sha256").getAsString()),
                        "Loaded production archive differs from the pre-launch SHA-256");
            }
            Files.createDirectories(report.getParent());
            temporary = report.resolveSibling(".runtime-identity-" + UUID.randomUUID() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Files.move(temporary, report, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception failure) {
            try { Files.deleteIfExists(report); } catch (Exception ignored) { }
            throw new IllegalStateException("Packaged runtime identity verification failed: " + failure.getMessage(), failure);
        } finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (Exception ignored) { }
        }
    }

    private static Path archiveProperty(String property) throws Exception {
        Path archive = Path.of(requiredProperty(property)).toRealPath();
        require(Files.isRegularFile(archive) && archive.getFileName().toString().endsWith(".jar"),
                "Expected a real archive for " + property);
        return archive;
    }

    private static String requiredProperty(String property) {
        String value = System.getProperty(PREFIX + property, "");
        require(!value.isBlank(), "Missing packaged verification property: " + property);
        return value;
    }

    private static String environment(String key, String pattern) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) return "not-provided";
        require(value.matches(pattern), "Malformed workflow identity: " + key);
        return value;
    }

    private static void requireModArchive(String id, Path expected) throws Exception {
        var modFile = ModList.get().getModFileById(id);
        require(modFile != null, "Expected mod was not discovered: " + id);
        requireSameArchive(modFile.getFile().getFilePath(), expected);
    }

    private static JsonObject requireClassArchive(Class<?> type, Path expected) throws Exception {
        require(type.getProtectionDomain() != null && type.getProtectionDomain().getCodeSource() != null,
                "Missing class code source: " + type.getName());
        URL codeSource = type.getProtectionDomain().getCodeSource().getLocation();
        require(codeSource != null, "Missing class code-source URL: " + type.getName());
        Origin code = origin(codeSource);
        requireSameArchive(code.archive(), expected);

        String entryName = type.getName().replace('.', '/') + ".class";
        URL resource = type.getResource("/" + entryName);
        require(resource != null, "Missing class resource: " + type.getName());
        Origin resourceOrigin = origin(resource);
        requireSameArchive(resourceOrigin.archive(), expected);
        byte[] loadedResource;
        try (InputStream stream = resource.openStream()) {
            loadedResource = stream.readNBytes(2_097_153);
        }
        require(loadedResource.length <= 2_097_152, "Unexpectedly large class resource");
        try (ZipFile zip = new ZipFile(expected.toFile())) {
            var entry = zip.getEntry(entryName);
            require(entry != null && !entry.isDirectory(), "Archive is missing " + entryName);
            byte[] archiveResource;
            try (InputStream stream = zip.getInputStream(entry)) {
                archiveResource = stream.readNBytes(2_097_153);
            }
            require(Arrays.equals(loadedResource, archiveResource),
                    "Loaded class resource bytes differ from expected JAR: " + type.getName());
        }
        JsonObject record = new JsonObject();
        record.addProperty("class", type.getName());
        record.addProperty("archive", expected.getFileName().toString());
        record.addProperty("codeSourceKind", code.kind());
        record.addProperty("resourceSourceKind", resourceOrigin.kind());
        record.addProperty("codeSourceMatchesJar", true);
        record.addProperty("resourceBytesMatchJar", true);
        return record;
    }

    private static Origin origin(URL location) throws Exception {
        URI uri = location.toURI();
        if (uri.getScheme().equals("union")) {
            Path virtual = Path.of(uri);
            Object filesystem = virtual.getFileSystem();
            require(filesystem.getClass().getName().equals("cpw.mods.niofs.union.UnionFileSystem"),
                    "Unknown union filesystem implementation");
            Object primary = filesystem.getClass().getMethod("getPrimaryPath").invoke(filesystem);
            require(primary instanceof Path, "Union filesystem did not expose an archive path");
            return new Origin(((Path) primary).toRealPath(), "union");
        }
        if (uri.getScheme().equals("jar")) {
            var connection = location.openConnection();
            require(connection instanceof JarURLConnection, "Unknown jar URL connection");
            URL archive = ((JarURLConnection) connection).getJarFileURL();
            require(archive.getProtocol().equals("file"), "Nonlocal archive origin is unsupported");
            return new Origin(Path.of(archive.toURI()).toRealPath(), "jar");
        }
        require(uri.getScheme().equals("file"), "Unknown class origin scheme: " + uri.getScheme());
        return new Origin(Path.of(uri).toRealPath(), "file");
    }

    private static void requireSameArchive(Path actual, Path expected) throws Exception {
        require(Files.isRegularFile(actual) && actual.getFileName().toString().endsWith(".jar")
                        && Files.isSameFile(actual.toRealPath(), expected),
                "Class/mod origin is not the expected packaged JAR (directory substitution rejected)");
    }

    private static JsonObject identity(Path archive) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream stream = Files.newInputStream(archive)) {
            byte[] buffer = new byte[16_384];
            int count;
            while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        JsonObject result = new JsonObject();
        result.addProperty("file", archive.getFileName().toString());
        result.addProperty("sha256", HexFormat.of().formatHex(digest.digest()));
        result.addProperty("bytes", Files.size(archive));
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private record Origin(Path archive, String kind) {}
}
