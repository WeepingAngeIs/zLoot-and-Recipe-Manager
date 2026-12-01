package dev.anya.lootrecipe.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class RuleStoreTest {
    @TempDir Path temporary;

    private Path directory() {
        return temporary.resolve("manager");
    }

    private static Rule rule(String name) {
        return new Rule("recipe", "fixturemod:" + name, "", "disable", 0, "1".repeat(64));
    }

    private static String document(List<Rule> rules) {
        JsonObject document = new JsonObject();
        document.addProperty("schemaVersion", 1);
        JsonArray array = new JsonArray();
        rules.forEach(r -> array.add(r.toJson()));
        document.add("rules", array);
        return document.toString();
    }

    @Test
    void absentMeansEmptyAndSaveRoundTripsWithoutTemporaryFiles() throws IOException {
        RuleStore store = new RuleStore(directory());
        assertTrue(store.load().isEmpty());
        List<Rule> rules = List.of(rule("weapon"));
        store.save(rules);
        assertEquals(rules, store.load());
        assertEquals(rules, new RuleStore(directory()).load());
        try (var children = Files.list(directory())) {
            assertFalse(children.anyMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void beginPublishesCandidateAndKeepsOldBackupWhileLoadDoesNotUndoIt() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> previous = List.of(rule("old"));
        List<Rule> candidate = List.of(rule("new"));
        store.save(previous);
        String backup = store.begin(previous, candidate, "admin");
        assertEquals(candidate, store.load());
        assertEquals(previous, store.readBackup(backup));
        assertEquals(previous, store.readBackup(backup + ".json"));
        assertEquals(List.of(backup + ".json"), store.backups());
        assertTrue(Files.exists(directory().resolve("pending.json")));
        assertThrows(IOException.class, () -> store.save(previous));
        assertThrows(IOException.class, () -> store.begin(candidate, previous, "another-admin"));
    }

    @Test
    void explicitRollbackRestoresOldRulesAndLogsTheEdit() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> previous = List.of(rule("old"));
        store.save(previous);
        String id = store.begin(previous, List.of(rule("new")), "admin");
        store.rollbackPending("admin");
        assertEquals(previous, store.load());
        assertFalse(Files.exists(directory().resolve("pending.json")));
        JsonObject audit = JsonParser.parseString(Files.readAllLines(directory().resolve("audit.jsonl")).getFirst())
                .getAsJsonObject();
        assertEquals("rollback", audit.get("event").getAsString());
        assertEquals(id, audit.get("transaction").getAsString());
        store.rollbackPending("admin"); // No pending transaction is an idempotent no-op.
        assertEquals(1, Files.readAllLines(directory().resolve("audit.jsonl")).size());
    }

    @Test
    void restartAfterIncompleteApplyAutomaticallyRestoresPreviousSnapshot() throws IOException {
        RuleStore first = new RuleStore(directory());
        List<Rule> previous = List.of(rule("old"));
        first.save(previous);
        first.begin(previous, List.of(rule("new")), "admin");
        RuleStore restarted = new RuleStore(directory());
        assertEquals(previous, restarted.load());
        assertFalse(Files.exists(directory().resolve("pending.json")));
        JsonObject audit = JsonParser.parseString(Files.readAllLines(directory().resolve("audit.jsonl")).getFirst())
                .getAsJsonObject();
        assertEquals("startup-recovery", audit.get("actor").getAsString());
        assertEquals("rollback", audit.get("event").getAsString());
    }

    @Test
    void successfulCommitSurvivesRestartAndAuditStringsCannotInjectLines() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> candidate = List.of(rule("new"));
        store.begin(List.of(), candidate, "admin\nsecond-line");
        String summary = "Disabled fixturemod:new\nwith \"quotes\" and Unicode \u2605";
        store.commit("admin\nsecond-line", summary);
        assertEquals(candidate, new RuleStore(directory()).load());
        assertFalse(Files.exists(directory().resolve("pending.json")));
        List<String> lines = Files.readAllLines(directory().resolve("audit.jsonl"));
        assertEquals(1, lines.size());
        JsonObject event = JsonParser.parseString(lines.getFirst()).getAsJsonObject();
        assertEquals("commit", event.get("event").getAsString());
        assertEquals(summary, event.get("summary").getAsString());
        assertEquals("admin\nsecond-line", event.get("actor").getAsString());
    }

    @Test
    void committedMarkerCleanupDoesNotRollBackSuccessfulCandidate() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> candidate = List.of(rule("new"));
        store.begin(List.of(), candidate, "admin");
        JsonObject journal = JsonParser.parseString(Files.readString(directory().resolve("pending.json")))
                .getAsJsonObject();
        store.commit("admin", "Apply candidate");
        // Model a process stopping after the durable commit marker but before unlink.
        journal.addProperty("phase", "committed");
        Files.writeString(directory().resolve("pending.json"), journal.toString());
        assertEquals(candidate, new RuleStore(directory()).load());
        assertFalse(Files.exists(directory().resolve("pending.json")));
        assertEquals(1, Files.readAllLines(directory().resolve("audit.jsonl")).size());
    }

    @Test
    void missingCommittedRulesRetainJournalAndRefuseStartup() throws IOException {
        RuleStore store = new RuleStore(directory());
        store.begin(List.of(), List.of(rule("new")), "admin");
        JsonObject journal = JsonParser.parseString(Files.readString(directory().resolve("pending.json")))
                .getAsJsonObject();
        store.commit("admin", "Apply candidate");
        journal.addProperty("phase", "committed");
        Files.writeString(directory().resolve("pending.json"), journal.toString());
        Files.delete(directory().resolve("rules.json"));
        assertThrows(IOException.class, () -> new RuleStore(directory()));
        assertTrue(Files.exists(directory().resolve("pending.json")));
        assertFalse(Files.exists(directory().resolve("rules.json")));
        assertEquals(journal, JsonParser.parseString(Files.readString(directory().resolve("pending.json"))));
    }

    @Test
    void tamperedOrMalformedCommittedRulesRetainJournalAndRefuseStartup() throws IOException {
        for (String replacement : List.of(document(List.of(rule("external"))), "{malformed")) {
            Path isolated = temporary.resolve("committed-" + UUID.randomUUID());
            RuleStore store = new RuleStore(isolated);
            store.begin(List.of(), List.of(rule("new")), "admin");
            JsonObject journal = JsonParser.parseString(Files.readString(isolated.resolve("pending.json")))
                    .getAsJsonObject();
            store.commit("admin", "Apply candidate");
            journal.addProperty("phase", "committed");
            Files.writeString(isolated.resolve("pending.json"), journal.toString());
            Files.writeString(isolated.resolve("rules.json"), replacement);
            assertThrows(IOException.class, () -> new RuleStore(isolated));
            assertTrue(Files.exists(isolated.resolve("pending.json")));
            assertEquals(replacement, Files.readString(isolated.resolve("rules.json")));
            assertEquals(journal, JsonParser.parseString(Files.readString(isolated.resolve("pending.json"))));
        }
    }

    @Test
    void stalePreviousAndInvalidBatchAreRejectedBeforeWritingBackups() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> previous = List.of(rule("old"));
        store.save(previous);
        String before = Files.readString(directory().resolve("rules.json"));
        assertThrows(IOException.class, () -> store.begin(List.of(), List.of(rule("new")), "admin"));
        assertThrows(IllegalArgumentException.class,
                () -> store.begin(previous, List.of(rule("new"), rule("new")), "admin"));
        assertEquals(before, Files.readString(directory().resolve("rules.json")));
        assertTrue(store.backups().isEmpty());
        assertFalse(Files.exists(directory().resolve("pending.json")));
    }

    @Test
    void externalCandidateChangeIsDetectedAndCanBeRolledBack() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> previous = List.of(rule("old"));
        store.save(previous);
        store.begin(previous, List.of(rule("candidate")), "admin");
        Files.writeString(directory().resolve("rules.json"), document(List.of(rule("external"))));
        assertThrows(IOException.class, () -> store.commit("admin", "Apply candidate"));
        assertTrue(Files.exists(directory().resolve("pending.json")));
        store.rollbackPending("admin");
        assertEquals(previous, store.load());
    }

    @Test
    void invalidJournalFailsClosedAndDoesNotDiscardRecoveryEvidence() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> candidate = List.of(rule("new"));
        store.begin(List.of(), candidate, "admin");
        JsonObject journal = JsonParser.parseString(Files.readString(directory().resolve("pending.json")))
                .getAsJsonObject();
        journal.addProperty("previousHash", "0".repeat(64));
        Files.writeString(directory().resolve("pending.json"), journal.toString());
        String before = Files.readString(directory().resolve("rules.json"));
        assertThrows(IOException.class, () -> new RuleStore(directory()));
        assertEquals(before, Files.readString(directory().resolve("rules.json")));
        assertTrue(Files.exists(directory().resolve("pending.json")));
    }

    @Test
    void backupIdsRejectTraversalAndExportsAreInertUniqueSnapshots() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> rules = List.of(rule("old"));
        store.save(rules);
        for (String id : List.of("../rules", "../../etc/passwd", "/tmp/x", "not-a-uuid",
                UUID.randomUUID() + ".json/../../rules.json", UUID.randomUUID() + ".json.json")) {
            assertThrows(IllegalArgumentException.class, () -> store.readBackup(id));
        }
        Path first = store.export(rules);
        Path second = store.export(rules);
        assertNotEquals(first, second);
        assertEquals(directory().toAbsolutePath().resolve("exports"), first.getParent());
        JsonObject exported = JsonParser.parseString(Files.readString(first)).getAsJsonObject();
        assertEquals(rules.getFirst(), Rule.fromJson(exported.getAsJsonArray("rules").get(0).getAsJsonObject()));
        assertEquals(rules, store.load());
        assertFalse(Files.exists(directory().resolve("pending.json")));
        assertFalse(Files.exists(directory().resolve("audit.jsonl")));
    }

    @Test
    void malformedOversizedAndTooManyRulesNeverBecomeAnEmptyConfiguration() throws IOException {
        RuleStore store = new RuleStore(directory());
        List<Rule> existing = List.of(rule("old"));
        store.save(existing);
        String before = Files.readString(directory().resolve("rules.json"));
        List<Rule> excess = IntStream.rangeClosed(0, RuleEngine.MAX_RULES)
                .mapToObj(i -> rule("rule_" + i)).toList();
        assertThrows(IllegalArgumentException.class, () -> store.save(excess));
        assertEquals(before, Files.readString(directory().resolve("rules.json")));
        Files.writeString(directory().resolve("rules.json"), "{broken");
        assertThrows(IOException.class, store::load);
        Files.write(directory().resolve("rules.json"), new byte[RuleStore.MAX_FILE_BYTES + 1]);
        assertThrows(IOException.class, store::load);
        Files.writeString(directory().resolve("rules.json"), "{\"schemaVersion\":1.5,\"rules\":[]}");
        assertThrows(IOException.class, store::load);
        Files.write(directory().resolve("rules.json"), new byte[]{(byte) 0xC3, (byte) 0x28});
        assertThrows(IOException.class, store::load);
    }

    @Test
    void storageDoesNotFollowSymlinkedBackupsOrRuleFiles() throws IOException {
        RuleStore store = new RuleStore(directory());
        Path outside = temporary.resolve("outside.json");
        String original = document(List.of(rule("outside")));
        Files.writeString(outside, original, StandardCharsets.UTF_8);
        String id = UUID.randomUUID().toString();
        try {
            Files.createSymbolicLink(directory().resolve("backups").resolve(id + ".json"), outside);
            Files.createSymbolicLink(directory().resolve("rules.json"), outside);
        } catch (UnsupportedOperationException | IOException unsupported) {
            Assumptions.assumeTrue(false, "Filesystem cannot create test symlinks: " + unsupported);
        }
        assertThrows(IOException.class, () -> store.readBackup(id));
        assertThrows(IOException.class, store::load);
        assertThrows(IOException.class, () -> store.save(List.of(rule("new"))));
        assertTrue(store.backups().isEmpty());
        assertEquals(original, Files.readString(outside));
    }
}
