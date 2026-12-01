package dev.anya.lootrecipe.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Bounded, server-owned persistence. A prepared transaction is rolled back on next startup.
 * File content is forced before atomic replacement; directory sync is additionally attempted
 * where supported by the platform. There is deliberately no non-atomic move fallback.
 */
public final class RuleStore {
    public static final int MAX_FILE_BYTES = 2 * 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson LINE_JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final System.Logger LOGGER = System.getLogger(RuleStore.class.getName());
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final DateTimeFormatter EXPORT_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC);
    private static final Set<String> DOCUMENT_KEYS = Set.of("schemaVersion", "rules");
    private static final Set<String> JOURNAL_KEYS = Set.of("schemaVersion", "backupId", "phase", "actor",
            "startedAt", "previous", "previousHash", "candidateHash");
    private final Path directory;
    private final Path rulesFile;
    private final Path pendingFile;
    private final Path backupDirectory;
    private final Path exportDirectory;
    private final Path auditFile;

    public RuleStore(Path directory) throws IOException {
        if (directory == null) throw new IllegalArgumentException("Rule directory is missing");
        this.directory = directory.toAbsolutePath().normalize();
        this.rulesFile = this.directory.resolve("rules.json");
        this.pendingFile = this.directory.resolve("pending.json");
        this.backupDirectory = this.directory.resolve("backups");
        this.exportDirectory = this.directory.resolve("exports");
        this.auditFile = this.directory.resolve("audit.jsonl");
        ensureDirectory(this.directory);
        ensureDirectory(backupDirectory);
        ensureDirectory(exportDirectory);
        recoverAtStartup();
    }

    /** An absent rules file means no manager overrides; malformed files never mean empty rules. */
    public synchronized List<Rule> load() throws IOException {
        return readCurrentRules();
    }

    public synchronized void save(List<Rule> rules) throws IOException {
        if (Files.exists(pendingFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A transaction is pending; commit or roll it back before saving");
        }
        atomicWrite(rulesFile, encodeDocument(rules));
    }

    /**
     * Writes the old snapshot and journal before publishing the candidate. The caller must
     * validate/reload the candidate and then call commit, or rollbackPending on failure.
     */
    public synchronized String begin(List<Rule> previous, List<Rule> candidate, String actor)
            throws IOException {
        checkedText(actor, "actor", 1_024);
        List<Rule> oldRules = RuleEngine.checkedRules(previous);
        List<Rule> newRules = RuleEngine.checkedRules(candidate);
        byte[] oldBytes = encodeDocument(oldRules);
        byte[] newBytes = encodeDocument(newRules);
        if (Files.exists(pendingFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Another rule transaction is still pending");
        }
        if (!readCurrentRules().equals(oldRules)) {
            throw new IOException("Persisted rules changed; reload and prepare a fresh preview");
        }

        String backupId = UUID.randomUUID().toString();
        Path backup = backupPath(backupId);
        if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Backup ID collision; retry the transaction");
        }
        JsonObject journal = new JsonObject();
        journal.addProperty("schemaVersion", 1);
        journal.addProperty("backupId", backupId);
        journal.addProperty("phase", "prepared");
        journal.addProperty("actor", actor);
        journal.addProperty("startedAt", Instant.now().toString());
        journal.add("previous", document(oldRules));
        journal.addProperty("previousHash", RuleEngine.hash(document(oldRules)));
        journal.addProperty("candidateHash", RuleEngine.hash(document(newRules)));
        byte[] journalBytes = encode(journal); // Bound everything before the first disk mutation.

        atomicWrite(backup, oldBytes);
        atomicWrite(pendingFile, journalBytes);
        try {
            atomicWrite(rulesFile, newBytes);
        } catch (IOException | RuntimeException failure) {
            try {
                rollbackPending(actor);
            } catch (IOException | RuntimeException recoveryFailure) {
                failure.addSuppressed(recoveryFailure); // Preserve journal for next startup.
            }
            throw failure;
        }
        return backupId;
    }

    public synchronized void commit(String actor, String summary) throws IOException {
        checkedText(actor, "actor", 1_024);
        checkedText(summary, "summary", 32_768);
        JsonObject journal = readJournal();
        if (!"prepared".equals(string(journal, "phase"))) {
            throw new IOException("Transaction has already been committed");
        }
        String actualHash = RuleEngine.hash(document(readCurrentRules()));
        if (!actualHash.equals(string(journal, "candidateHash"))) {
            throw new IOException("Candidate rules changed while the transaction was pending");
        }
        String id = string(journal, "backupId");
        appendAudit("commit", id, actor, summary, journal);
        // A crash before this marker conservatively restores the previous snapshot. The recovery
        // audit then explicitly records that the durable commit event was undone at startup.
        journal.addProperty("phase", "committed");
        atomicWrite(pendingFile, encode(journal));
        try {
            Files.delete(pendingFile);
            forceDirectoryIfSupported(directory);
        } catch (IOException cleanupFailure) {
            // The committed marker is durable. Startup cleans it without rolling back success.
            LOGGER.log(System.Logger.Level.WARNING,
                    "Committed rule transaction {0}; journal cleanup will retry at startup: {1}",
                    id, cleanupFailure.toString());
        }
    }

    /** Idempotent when no transaction is pending; the journal itself contains the old snapshot. */
    public synchronized void rollbackPending(String actor) throws IOException {
        checkedText(actor, "actor", 1_024);
        if (!Files.exists(pendingFile, LinkOption.NOFOLLOW_LINKS)) return;
        JsonObject journal = readJournal();
        List<Rule> previous = decodeDocument(journal.getAsJsonObject("previous"));
        atomicWrite(rulesFile, encodeDocument(previous));
        appendAudit("rollback", string(journal, "backupId"), actor,
                "Restored previous rules from the pending transaction journal", journal);
        Files.delete(pendingFile);
        forceDirectoryIfSupported(directory);
    }

    /** Newest first, using canonical UUID.json filenames only. */
    public synchronized List<String> backups() throws IOException {
        ensureDirectory(backupDirectory);
        List<BackupName> names = new ArrayList<>();
        try (Stream<Path> paths = Files.list(backupDirectory)) {
            for (Path file : paths.toList()) {
                String filename = file.getFileName().toString();
                if (!filename.endsWith(".json")
                        || !UUID_TEXT.matcher(filename.substring(0, filename.length() - 5)).matches()
                        || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                names.add(new BackupName(filename, Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)
                        .toMillis()));
            }
        }
        names.sort(Comparator.comparingLong(BackupName::modified).reversed().thenComparing(BackupName::name));
        return names.stream().map(BackupName::name).toList();
    }

    public synchronized List<Rule> readBackup(String id) throws IOException {
        return decodeDocument(readObject(backupPath(id)));
    }

    /** Produces an inert rules export. It is never enabled as a datapack automatically. */
    public synchronized Path export(List<Rule> rules) throws IOException {
        byte[] bytes = encodeDocument(rules);
        ensureDirectory(exportDirectory);
        String name = "export-" + EXPORT_TIME.format(Instant.now()) + "-" + UUID.randomUUID() + ".json";
        Path target = exportDirectory.resolve(name);
        atomicWrite(target, bytes);
        return target;
    }

    private void recoverAtStartup() throws IOException {
        if (!Files.exists(pendingFile, LinkOption.NOFOLLOW_LINKS)) return;
        JsonObject journal = readJournal();
        if ("committed".equals(string(journal, "phase"))) {
            // Commit was durably recorded; only unlinking the journal was interrupted.
            // The candidate must still exist and match before recovery evidence is discarded.
            // Do not use readCurrentRules here: a missing file must not become empty defaults.
            List<Rule> committed = decodeDocument(readObject(rulesFile));
            if (!RuleEngine.hash(document(committed)).equals(string(journal, "candidateHash"))) {
                throw new IOException("Committed transaction rules no longer match their recorded hash; "
                        + "preserving the journal and refusing unsafe startup");
            }
            Files.delete(pendingFile);
            forceDirectoryIfSupported(directory);
            return;
        }
        String id = string(journal, "backupId");
        rollbackPending("startup-recovery");
        LOGGER.log(System.Logger.Level.WARNING,
                "Recovered incomplete rule transaction {0}; restored the previous rules before startup", id);
    }

    private List<Rule> readCurrentRules() throws IOException {
        if (!Files.exists(rulesFile, LinkOption.NOFOLLOW_LINKS)) return List.of();
        return decodeDocument(readObject(rulesFile));
    }

    private Path backupPath(String id) {
        if (id == null) throw new IllegalArgumentException("Backup ID is missing");
        String bare = id.endsWith(".json") ? id.substring(0, id.length() - 5) : id;
        if (!UUID_TEXT.matcher(bare).matches()) {
            throw new IllegalArgumentException("Backup ID must be a canonical UUID or UUID.json filename");
        }
        return backupDirectory.resolve(bare + ".json");
    }

    private static JsonObject document(List<Rule> rules) {
        JsonArray array = new JsonArray();
        for (Rule rule : RuleEngine.checkedRules(rules)) array.add(rule.toJson());
        JsonObject result = new JsonObject();
        result.addProperty("schemaVersion", 1);
        result.add("rules", array);
        return result;
    }

    private static byte[] encodeDocument(List<Rule> rules) throws IOException {
        return encode(document(rules));
    }

    private static byte[] encode(JsonObject object) throws IOException {
        byte[] bytes = (JSON.toJson(object) + "\n").getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Rule document exceeds the 2 MiB limit");
        return bytes;
    }

    private static List<Rule> decodeDocument(JsonObject object) throws IOException {
        try {
            if (object == null || !object.keySet().equals(DOCUMENT_KEYS)
                    || exactInt(object.get("schemaVersion")) != 1
                    || !object.get("rules").isJsonArray()) {
                throw new IllegalArgumentException("Unsupported or malformed rules document");
            }
            JsonArray array = object.getAsJsonArray("rules");
            if (array.size() > RuleEngine.MAX_RULES) {
                throw new IllegalArgumentException("Rule count exceeds " + RuleEngine.MAX_RULES);
            }
            List<Rule> rules = new ArrayList<>(array.size());
            for (JsonElement element : array) {
                if (!element.isJsonObject()) throw new IllegalArgumentException("Rule must be an object");
                rules.add(Rule.fromJson(element.getAsJsonObject()));
            }
            return RuleEngine.checkedRules(rules);
        } catch (RuntimeException e) {
            throw new IOException("Invalid rules document: " + e.getMessage(), e);
        }
    }

    private JsonObject readJournal() throws IOException {
        JsonObject journal = readObject(pendingFile);
        try {
            if (!journal.keySet().equals(JOURNAL_KEYS) || exactInt(journal.get("schemaVersion")) != 1) {
                throw new IllegalArgumentException("Unsupported transaction journal");
            }
            backupPath(string(journal, "backupId"));
            String phase = string(journal, "phase");
            if (!phase.equals("prepared") && !phase.equals("committed")) {
                throw new IllegalArgumentException("Unknown transaction journal phase");
            }
            checkedText(string(journal, "actor"), "actor", 1_024);
            Instant.parse(string(journal, "startedAt"));
            String previousHash = string(journal, "previousHash");
            String candidateHash = string(journal, "candidateHash");
            if (!HASH.matcher(previousHash).matches() || !HASH.matcher(candidateHash).matches()) {
                throw new IllegalArgumentException("Invalid transaction source hash");
            }
            JsonObject previous = journal.getAsJsonObject("previous");
            decodeDocument(previous);
            if (!RuleEngine.hash(previous).equals(previousHash)) {
                throw new IllegalArgumentException("Previous transaction snapshot failed its hash check");
            }
            return journal;
        } catch (RuntimeException e) {
            throw new IOException("Invalid transaction journal; refusing to ignore pending recovery", e);
        }
    }

    private static JsonObject readObject(Path path) throws IOException {
        rejectSymlink(path);
        byte[] bytes;
        try (InputStream stream = Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes(MAX_FILE_BYTES + 1);
        }
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Rule document exceeds the 2 MiB limit: "
                + path.getFileName());
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        try {
            JsonElement json = JsonParser.parseString(text);
            if (!json.isJsonObject()) throw new IllegalArgumentException("Expected a JSON object");
            return json.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Cannot read JSON document " + path.getFileName(), e);
        }
    }

    private static int exactInt(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Expected an integer");
        }
        return new BigDecimal(value.getAsString()).intValueExact();
    }

    private static String string(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected string field " + name);
        }
        return value.getAsString();
    }

    private static void checkedText(String value, String description, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException("Invalid " + description + " text");
        }
    }

    private static void ensureDirectory(Path path) throws IOException {
        Files.createDirectories(path);
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Rule storage directory is not a real directory: " + path.getFileName());
        }
    }

    private static void rejectSymlink(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Symbolic links are not accepted for rule storage: " + path.getFileName());
        }
    }

    private static void atomicWrite(Path target, byte[] bytes) throws IOException {
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Rule document exceeds the 2 MiB limit");
        Path parent = target.getParent();
        ensureDirectory(parent);
        rejectSymlink(target);
        Path temporary = parent.resolve(".rule-write-" + UUID.randomUUID() + ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException | UnsupportedOperationException e) {
                throw new IOException("Atomic rule-file replacement is unsupported; no unsafe fallback was used", e);
            }
            forceDirectoryIfSupported(parent);
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not remove temporary rule file: {0}",
                        cleanupFailure.toString());
            }
        }
    }

    private void appendAudit(String event, String transaction, String actor, String summary, JsonObject journal)
            throws IOException {
        JsonObject line = new JsonObject();
        line.addProperty("timestamp", Instant.now().toString());
        line.addProperty("event", event);
        line.addProperty("transaction", transaction);
        line.addProperty("actor", actor);
        line.addProperty("summary", summary);
        line.addProperty("previousHash", string(journal, "previousHash"));
        line.addProperty("candidateHash", string(journal, "candidateHash"));
        byte[] bytes = (LINE_JSON.toJson(line) + "\n").getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Audit event exceeds the 2 MiB limit");
        rejectSymlink(auditFile);
        if (Files.exists(auditFile, LinkOption.NOFOLLOW_LINKS)
                && Files.size(auditFile) + bytes.length > MAX_FILE_BYTES) {
            Path rotated = directory.resolve("audit-" + UUID.randomUUID() + ".jsonl");
            try {
                Files.move(auditFile, rotated, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException | UnsupportedOperationException e) {
                throw new IOException("Atomic audit rotation is unsupported", e);
            }
            forceDirectoryIfSupported(directory);
        }
        try (FileChannel channel = FileChannel.open(auditFile, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static void forceDirectoryIfSupported(Path directory) {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | UnsupportedOperationException e) {
            // Windows and some filesystem providers cannot open directories as FileChannels.
            // The data file was already fsynced and the rename was required to be atomic.
            LOGGER.log(System.Logger.Level.DEBUG, "Directory fsync is unavailable: {0}", e.toString());
        }
    }

    private record BackupName(String name, long modified) {}
}
