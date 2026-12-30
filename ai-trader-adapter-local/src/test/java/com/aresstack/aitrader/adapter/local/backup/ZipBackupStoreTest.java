package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.BackupState.Reason;
import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.backup.RestoreResult;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.prefs.AbstractPreferences;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** States as ZIP files: complete, without any key, and the same again on another computer. */
class ZipBackupStoreTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-03-16T08:12:30Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    /** Everything, without waiting: no former run of the program exists in a test. */
    private static final Duration AT_ONCE = Duration.ofMillis(1);
    @TempDir Path folder;
    private Path home;
    private final Memory settings = new Memory();
    private final LiveFiles live = new LiveFiles();

    @BeforeEach void aUsedProgram() throws Exception {
        home = folder.resolve("home");
        write(home, "watchlists.xml", "<watchlists/>");
        write(home, "drawings.json", "{\"lines\":3}");
        write(home, "shortcuts.json", "{}");
        write(home, "assistant/conversations/nora.jsonl", "Guten Morgen");
        write(home, "research/alerts/alerts.json", "[1,2]");
        write(home, "keepass/pairing.key", "the one thing nobody may have");
        write(home, "mcp-token.txt", "neither this");
        write(home, "logs/aitrader-0.log", "started");
        settings.node("demo/ui/fx/theme").put("name", "Dark");
        settings.node("com/aresstack/aitrader/login").put("entry", "comdirect");
        settings.node("another/program").put("theirs", "stays");
    }

    private ZipBackupStore store(Path data) {
        return store(data, settings);
    }

    private ZipBackupStore store(Path data, Memory preferences) {
        return new ZipBackupStore(data, false, Optional.of(new PreferencesCopy(preferences, List.of("demo/ui/fx", "com/aresstack/aitrader"))),
                live, "1.2.3", BERLIN);
    }

    // ── What a state holds ────────────────────────────────────

    @Test void aStateHoldsTheUsersDataAndNoKey() throws Exception {
        BackupState state = store(home).write(Reason.DAILY, NOW, Map.of(BackupPart.WATCHLISTS, "1 Liste"));
        assertEquals("AiTrader 2026-03-16 09.12.zip", state.file().getFileName().toString());
        assertEquals(home.resolve("backup"), state.file().getParent());
        assertEquals(List.of("backup.json", "data/assistant/conversations/nora.jsonl", "data/drawings.json", "data/research/alerts/alerts.json",
                "data/shortcuts.json", "data/watchlists.xml", "preferences.json"), entries(state.file()));
        for (String entry : entries(state.file())) {
            String text = text(state.file(), entry);
            assertFalse(text.contains("nobody may have") || text.contains("neither this"), entry);
        }
        assertEquals(EnumSet.of(BackupPart.WATCHLISTS, BackupPart.DRAWINGS, BackupPart.ALERTS, BackupPart.CONVERSATIONS, BackupPart.SETTINGS),
                state.contents().keySet());
        assertEquals("1 Liste", state.contents().get(BackupPart.WATCHLISTS).summary());
        assertEquals(2, state.contents().get(BackupPart.SETTINGS).files(), "one file and the settings beside the data folder");
        assertTrue(state.own());
        assertTrue(state.leftOut().isEmpty());
        assertEquals(state, store(home).states().getFirst(), "read again it says the same");
        assertTrue(text(state.file(), "preferences.json").contains("Dark"));
        assertFalse(text(state.file(), "preferences.json").contains("theirs"), "other programs' settings are none of ours");
        assertTrue(text(state.file(), "backup.json").contains("1.2.3"));
        assertFalse(Files.exists(home.resolve("backup/AiTrader 2026-03-16 09.12.zip.part")));
    }

    @Test void twoStatesOfOneMinuteDoNotOverwriteEachOther() {
        ZipBackupStore store = store(home);
        store.write(Reason.ASKED, NOW, Map.of());
        store.write(Reason.ASKED, NOW, Map.of());
        store.write(Reason.ASKED, NOW.plusSeconds(1), Map.of());
        store.write(Reason.ASKED, NOW.plusSeconds(1), Map.of());
        assertEquals(Set.of("AiTrader 2026-03-16 09.12.zip", "AiTrader 2026-03-16 09.12.30.zip", "AiTrader 2026-03-16 09.12.31.zip",
                "AiTrader 2026-03-16 09.12.31 (2).zip"),
                store.states().stream().map(state -> state.file().getFileName().toString()).collect(Collectors.toSet()));
        assertEquals(NOW.plusSeconds(1), store.states().getFirst().created(), "the newest first");
    }

    @Test void aPreviewTellsWhatDiffers() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.ASKED, NOW, Map.of());
        write(home, "drawings.json", "{\"lines\":4}");
        settings.node("demo/ui/fx/theme").put("name", "Metallic");
        var present = store.present();
        assertTrue(present.get(BackupPart.WATCHLISTS).sameAs(state.contents().get(BackupPart.WATCHLISTS)));
        assertFalse(present.get(BackupPart.DRAWINGS).sameAs(state.contents().get(BackupPart.DRAWINGS)));
        assertFalse(present.get(BackupPart.SETTINGS).sameAs(state.contents().get(BackupPart.SETTINGS)));
    }

    @Test void anOpenDatabaseIsAskedForACopy() throws Exception {
        write(home, "research/insight/analysis.mv.db", "locked and half written");
        String[] version = {"12 reports"};
        live.add("research/insight/analysis.mv.db", new LiveFiles.LiveFile() {
            @Override public void copyTo(Path target) throws IOException { Files.writeString(target, "a complete copy"); }
            @Override public String fingerprint() { return version[0]; }
        });
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        assertEquals("a complete copy", text(state.file(), "data/research/insight/analysis.mv.db"));
        // The file differs after every start, what is in it does not.
        write(home, "research/insight/analysis.mv.db", "another half");
        assertTrue(store.present().get(BackupPart.IDEAS).sameAs(state.contents().get(BackupPart.IDEAS)));
        version[0] = "13 reports";
        assertFalse(store.present().get(BackupPart.IDEAS).sameAs(state.contents().get(BackupPart.IDEAS)));
    }

    @Test void whatCannotBeReadIsNamedAndDoesNotStopTheRest() throws Exception {
        write(home, "research/insight/analysis.mv.db", "x");
        unreadable("research/insight/analysis.mv.db");
        large("research/alerts/huge.bin");
        BackupState state = store(home).write(Reason.DAILY, NOW, Map.of());
        assertEquals(List.of("research/alerts/huge.bin", "research/insight/analysis.mv.db"), state.leftOut());
        assertEquals(1, state.contents().get(BackupPart.ALERTS).files());
        assertNull(state.contents().get(BackupPart.IDEAS));
    }

    @Test void aDatabaseIsNeverTooLarge() throws Exception {
        large("research/insight/analysis.mv.db");
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        assertTrue(state.leftOut().isEmpty());
        assertEquals(StateFile.LARGEST_FILE + 1, state.contents().get(BackupPart.IDEAS).bytes());
        assertTrue(store.present().get(BackupPart.IDEAS).sameAs(state.contents().get(BackupPart.IDEAS)));
    }

    // ── The folder ────────────────────────────────────────────

    @Test void theFolderAndTheDailyStateAreRememberedHereOnly() throws Exception {
        ZipBackupStore store = store(home);
        assertEquals(home.resolve("backup"), store.settings().folder());
        assertTrue(store.settings().daily(), "safe without having to ask for it");
        Path other = Files.createDirectories(folder.resolve("Stick"));
        store.save(store.settings().withFolder(other).withDaily(false));
        ZipBackupStore later = store(home);
        assertEquals(other, later.settings().folder());
        assertFalse(later.settings().daily());
        BackupState state = later.write(Reason.ASKED, NOW, Map.of());
        assertEquals(other, state.file().getParent());
        assertFalse(text(state.file(), "backup.json").contains("Stick"));
        later.save(later.settings().withFolder(home.resolve("backup")));
        assertEquals("", VersionedJsonFile.mapper().readTree(home.resolve("backup.json").toFile()).path("data").path("folder").asText(),
                "the usual folder moves along with the data folder");
    }

    @Test void aDriveThatIsNotConnectedIsSaid() {
        ZipBackupStore store = store(home);
        store.save(store.settings().withFolder(folder.resolve("Stick")));
        assertTrue(assertThrows(BackupException.class, store::states).getMessage().contains("nicht erreichbar"));
        assertTrue(assertThrows(BackupException.class, () -> store.write(Reason.DAILY, NOW, Map.of())).getMessage().contains("nicht erreichbar"));
        assertFalse(Files.exists(folder.resolve("Stick")), "nothing is written where the drive would be");
    }

    @Test void otherFilesInTheFolderArePassedOver() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "backup/AiTrader Urlaub.zip", "no zip at all");
        write(home, "backup/Notizen.txt", "text");
        zip(home.resolve("backup/AiTrader fremd.zip"), Map.of("backup.json", "{\"application\":\"Something\"}"));
        assertEquals(List.of(state), store.states());
        store.delete(state);
        assertTrue(store.states().isEmpty());
        assertTrue(Files.exists(home.resolve("backup/AiTrader Urlaub.zip")));
    }

    @Test void whatTheUserNamedStaysTheUsers() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        store.copy(state, home.resolve("backup/AiTrader Umzug 2026-03-16.zip"));
        store.copy(state, home.resolve("backup/AiTrader 2026-03-16 09.12 vor dem Urlaub.zip"));
        assertEquals(List.of(state), store.states(), "what is listed may be deleted one day");
    }

    @Test void aFolderBelowTheDataFolderDoesNotEndUpInItsOwnStates() throws Exception {
        ZipBackupStore store = store(home);
        store.save(store.settings().withFolder(Files.createDirectories(home.resolve("snapshots"))));
        BackupState first = store.write(Reason.DAILY, NOW, Map.of());
        BackupState second = store.write(Reason.DAILY, NOW.plusSeconds(86400), Map.of());
        assertEquals(entries(first.file()), entries(second.file()));
        store.prepareRestore(first, EnumSet.allOf(BackupPart.class));
        assertTrue(store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow().worked());
        assertTrue(Files.exists(first.file()) && Files.exists(second.file()), "bringing back takes no state away");
    }

    @Test void whatAnotherComputerIsWritingIsLeftAlone() throws Exception {
        write(home, "backup/AiTrader 2026-03-16 09.11.zip.part", "being written");
        write(home, "backup/AiTrader 2026-03-14 09.00.zip.1a2b3c4d.part", "given up");
        Files.setLastModifiedTime(home.resolve("backup/AiTrader 2026-03-14 09.00.zip.1a2b3c4d.part"), FileTime.from(NOW.minus(Duration.ofDays(2))));
        store(home).write(Reason.DAILY, NOW, Map.of());
        assertTrue(Files.exists(home.resolve("backup/AiTrader 2026-03-16 09.11.zip.part")));
        assertFalse(Files.exists(home.resolve("backup/AiTrader 2026-03-14 09.00.zip.1a2b3c4d.part")));
    }

    @Test void anotherFoldersStatesAreNotOverwritten() throws Exception {
        Path shared = Files.createDirectories(folder.resolve("shared"));
        ZipBackupStore there = store(folder.resolve("other"));
        there.save(there.settings().withFolder(shared));
        write(folder.resolve("other"), "drawings.json", "{\"lines\":99}");
        BackupState theirs = there.write(Reason.DAILY, NOW, Map.of());
        ZipBackupStore here = store(home);
        BackupState ours = here.write(Reason.DAILY, NOW, Map.of());
        assertEquals(theirs.file().getFileName(), ours.file().getFileName());
        here.copyInto(ours, shared);
        here.copyInto(ours, shared);
        assertEquals("{\"lines\":99}", text(theirs.file(), "data/drawings.json"));
        assertEquals("{\"lines\":3}", text(shared.resolve("AiTrader 2026-03-16 09.12 (2).zip"), "data/drawings.json"));
        assertEquals(2, there.states().size(), "the same state is there once");
    }

    @Test void anotherComputersStatesAreKnownAsSuch() {
        Path shared = folder.resolve("shared");
        ZipBackupStore here = store(home);
        ZipBackupStore there = store(folder.resolve("other"));
        assertTrue(shared.toFile().mkdirs());
        here.save(here.settings().withFolder(shared));
        there.save(there.settings().withFolder(shared));
        here.write(Reason.DAILY, NOW, Map.of());
        there.write(Reason.DAILY, NOW.plusSeconds(60), Map.of());
        assertEquals(List.of(false, true), here.states().stream().map(BackupState::own).toList());
        assertEquals(List.of(true, false), there.states().stream().map(BackupState::own).toList());
    }

    @Test void demoAndRealDataDoNotMix() {
        ZipBackupStore demo = new ZipBackupStore(folder.resolve("demo"), true, Optional.empty(), live, "1.2.3", BERLIN);
        BackupState invented = demo.write(Reason.ASKED, NOW, Map.of());
        assertTrue(invented.file().getFileName().toString().startsWith("AiTrader-Demo "));
        assertTrue(assertThrows(BackupException.class, () -> store(home).read(invented.file())).getMessage().contains("Demo-Modus"));
        BackupState real = store(home).write(Reason.ASKED, NOW, Map.of());
        assertThrows(BackupException.class, () -> demo.read(real.file()));
    }

    @Test void aCopyForAnotherPlaceIsComplete() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.ASKED, NOW, Map.of());
        Path target = folder.resolve("Umzug.zip");
        Files.writeString(target, "an older one");
        store.copy(state, target);
        assertEquals(state.contents(), store.read(target).contents());
        assertThrows(BackupException.class, () -> store.copy(state, folder.resolve("nowhere/Umzug.zip")));
    }

    // ── What is refused ───────────────────────────────────────

    @Test void onlyStatesOfThisProgramAreRead() throws Exception {
        ZipBackupStore store = store(home);
        Path text = Files.writeString(folder.resolve("a.zip"), "text");
        assertTrue(assertThrows(BackupException.class, () -> store.read(text)).getMessage().contains("keine Sicherung"));
        Path other = zip(folder.resolve("b.zip"), Map.of("readme.txt", "hello"));
        assertTrue(assertThrows(BackupException.class, () -> store.read(other)).getMessage().contains("keine Sicherung"));
        Path newer = zip(folder.resolve("c.zip"), Map.of("backup.json", "{\"application\":\"AiTrader\",\"format\":99}"));
        assertTrue(assertThrows(BackupException.class, () -> store.read(newer)).getMessage().contains("neueren Programmversion"));
        Path damaged = zip(folder.resolve("d.zip"), Map.of("backup.json", "{\"application\":"));
        assertTrue(assertThrows(BackupException.class, () -> store.read(damaged)).getMessage().contains("beschädigt"));
        assertTrue(assertThrows(BackupException.class, () -> store.read(folder.resolve("gone.zip"))).getMessage().contains("nicht mehr"));
    }

    @Test void aDamagedStateIsNoticedBeforeAnythingIsChanged() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.ASKED, NOW, Map.of());
        try (FileSystem zip = FileSystems.newFileSystem(state.file())) {
            Files.writeString(zip.getPath("data/drawings.json"), "{\"lines\":99}");
        }
        assertTrue(assertThrows(BackupException.class, () -> store.prepareRestore(state, EnumSet.of(BackupPart.DRAWINGS)))
                .getMessage().contains("beschädigt"));
        assertTrue(store(home).restorePrepared(CLOCK, AT_ONCE).isEmpty());
        assertEquals("{\"lines\":3}", read(home, "drawings.json"));
    }

    @Test void nothingIsUnpackedOutsideTheDataFolderAndNoKeyIsPlanted() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.ASKED, NOW, Map.of());
        Path crafted = folder.resolve("crafted.zip");
        Files.copy(state.file(), crafted);
        ObjectNode list = (ObjectNode) VersionedJsonFile.mapper().readTree(text(crafted, "backup.json"));
        try (FileSystem zip = FileSystems.newFileSystem(crafted)) {
            for (String entry : List.of("data/../../escaped.txt", "data/keepass/pairing.key", "data/mcp-token.txt", "outside.txt")) {
                byte[] content = "planted".getBytes(StandardCharsets.UTF_8);
                list.withArray("files").addObject().put("entry", entry).put("bytes", content.length).put("changed", NOW.toString())
                        .put("digest", java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content)));
                if (!entry.contains("..")) {
                    if (entry.contains("keepass")) Files.createDirectories(zip.getPath("data/keepass"));
                    Files.write(zip.getPath(entry), content);
                }
            }
            Files.writeString(zip.getPath("backup.json"), VersionedJsonFile.mapper().writeValueAsString(list));
        }
        BackupState read = store.read(crafted);
        assertEquals(state.contents(), read.contents(), "what is not accepted is not even counted");
        assertEquals(5, StateFile.unpack(crafted, EnumSet.allOf(BackupPart.class), folder.resolve("out")).size());
        assertFalse(Files.exists(folder.resolve("escaped.txt")));
        assertFalse(Files.exists(folder.resolve("out/keepass")));
    }

    // ── Bringing back ─────────────────────────────────────────

    @Test void anEmptyComputerShowsTheSameStateAgain() throws Exception {
        BackupState state = store(home).write(Reason.ASKED, NOW, Map.of());
        Path fresh = folder.resolve("fresh");
        Memory theirs = new Memory();
        store(fresh, theirs).prepareRestore(state, EnumSet.allOf(BackupPart.class));
        assertFalse(Files.exists(fresh.resolve("watchlists.xml")), "nothing changes while the program runs");

        ZipBackupStore restarted = store(fresh, theirs);
        RestoreResult result = restarted.restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertEquals("", result.problem());
        assertEquals(NOW, result.state());
        assertEquals(files(home), files(fresh));
        assertEquals("Dark", theirs.node("demo/ui/fx/theme").get("name", ""));
        assertEquals("comdirect", theirs.node("com/aresstack/aitrader/login").get("entry", ""));
        assertEquals(state.contents().keySet(), restarted.present().keySet());
        state.contents().forEach((part, content) -> assertTrue(content.sameAs(restarted.present().get(part)), part.label()));
        assertFalse(Files.exists(fresh.resolve("restore")));
        assertFalse(Files.exists(fresh.resolve("keepass")));
        assertTrue(store(fresh, theirs).restorePrepared(CLOCK, AT_ONCE).isEmpty(), "once is enough");
    }

    @Test void onlyTheChosenPartsComeBackAndItCanBeUndone() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "drawings.json", "{\"lines\":7}");
        write(home, "drawings.json.bak", "{\"lines\":6}");
        write(home, "watchlists.xml", "<watchlists>later</watchlists>");
        write(home, "whiteboard/whiteboard.svg", "<svg/>");
        settings.node("demo/ui/fx/theme").put("name", "Metallic");
        store.prepareRestore(state, EnumSet.of(BackupPart.DRAWINGS));

        ZipBackupStore restarted = store(home);
        RestoreResult result = restarted.restorePrepared(Clock.offset(CLOCK, Duration.ofDays(1)), AT_ONCE).orElseThrow();
        assertTrue(result.worked());
        assertEquals("{\"lines\":3}", read(home, "drawings.json"));
        assertFalse(Files.exists(home.resolve("drawings.json.bak")), "a store must not fall back to what was replaced");
        assertFalse(Files.exists(home.resolve("whiteboard/whiteboard.svg")), "it did not exist then");
        assertEquals("<watchlists>later</watchlists>", read(home, "watchlists.xml"));
        assertEquals("Metallic", settings.node("demo/ui/fx/theme").get("name", ""));

        BackupState before = restarted.read(result.before().orElseThrow());
        assertEquals(Reason.BEFORE_RESTORE, before.reason());
        restarted.prepareRestore(before, EnumSet.of(BackupPart.DRAWINGS));
        assertTrue(store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow().worked());
        assertEquals("{\"lines\":7}", read(home, "drawings.json"));
        assertEquals("<svg/>", read(home, "whiteboard/whiteboard.svg"));
    }

    @Test void theSettingsComeBackAsAWhole() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        settings.node("demo/ui/fx/theme").put("name", "Metallic");
        settings.node("demo/ui/fx/sound").put("on", "true");
        settings.node("another/program").put("theirs", "changed");
        store.prepareRestore(state, EnumSet.of(BackupPart.SETTINGS));
        assertTrue(store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow().worked());
        assertEquals("Dark", settings.node("demo/ui/fx/theme").get("name", ""));
        assertNull(settings.node("demo/ui/fx/sound").get("on", null), "not set then");
        assertEquals("changed", settings.node("another/program").get("theirs", ""));
    }

    @Test void whenAFileCannotBeExchangedAllStayAsTheyWere() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "drawings.json", "{\"lines\":7}");
        write(home, "watchlists.xml", "<watchlists>later</watchlists>");
        store.prepareRestore(state, EnumSet.allOf(BackupPart.class));
        settings.refuse = true;
        RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertFalse(result.worked());
        assertTrue(result.problem().contains("unverändert"), result.problem());
        assertEquals("{\"lines\":7}", read(home, "drawings.json"));
        assertEquals("<watchlists>later</watchlists>", read(home, "watchlists.xml"));
        assertFalse(Files.exists(home.resolve("restore")), "it is not tried again at every start");
    }

    @Test void withoutTheChosenFolderTheStateFromBeforeIsKeptInTheUsualOne() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        store.save(store.settings().withFolder(folder.resolve("Stick")));
        store.prepareRestore(state, EnumSet.of(BackupPart.DRAWINGS));
        RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertTrue(result.worked());
        assertEquals(home.resolve("backup"), result.before().orElseThrow().getParent());
    }

    @Test void aRestoreThatWasCutOffIsFinishedAtTheNextStart() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "drawings.json", "{\"lines\":7}");
        store.prepareRestore(state, EnumSet.of(BackupPart.DRAWINGS));
        // As after a power cut: the state from before is made and the old file is gone already.
        BackupState before = store.write(Reason.BEFORE_RESTORE, NOW.plusSeconds(60), Map.of());
        Path order = home.resolve("restore/order.json");
        ObjectNode wanted = (ObjectNode) VersionedJsonFile.mapper().readTree(order.toFile());
        VersionedJsonFile.mapper().writeValue(order.toFile(), wanted.put("before", before.file().toString()));
        Files.delete(home.resolve("drawings.json"));
        RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertEquals(before.file(), result.before().orElseThrow());
        assertEquals("{\"lines\":3}", read(home, "drawings.json"));
    }

    @Test void whatIsReplacedIsInTheStateFromBeforeHoweverLargeItIs() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        large("research/alerts/huge.bin");
        store.prepareRestore(state, EnumSet.of(BackupPart.ALERTS));
        ZipBackupStore restarted = store(home);
        RestoreResult result = restarted.restorePrepared(Clock.offset(CLOCK, Duration.ofDays(1)), AT_ONCE).orElseThrow();
        assertTrue(result.worked());
        assertEquals(Optional.empty(), result.aside());
        assertFalse(Files.exists(home.resolve("research/alerts/huge.bin")), "it did not exist then");
        BackupState before = restarted.read(result.before().orElseThrow());
        assertTrue(before.leftOut().isEmpty());
        restarted.prepareRestore(before, EnumSet.of(BackupPart.ALERTS));
        assertTrue(store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow().worked());
        assertEquals(StateFile.LARGEST_FILE + 1, Files.size(home.resolve("research/alerts/huge.bin")));
    }

    @Test void whatTheStateFromBeforeCannotHoldIsKept() throws Exception {
        ZipBackupStore store = store(home);
        write(home, "research/insight/analysis.mv.db", "then");
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "research/insight/analysis.mv.db", "damaged since");
        write(home, "research/insight/analysis.trace.db", "why");
        write(home, "drawings.json", "{\"lines\":7}");
        unreadable("research/insight/analysis.mv.db");
        store.prepareRestore(state, EnumSet.allOf(BackupPart.class));
        RestoreResult result = store(home).restorePrepared(Clock.offset(CLOCK, Duration.ofDays(1)), AT_ONCE).orElseThrow();
        assertTrue(result.worked());
        assertEquals("then", read(home, "research/insight/analysis.mv.db"));
        assertEquals("{\"lines\":3}", read(home, "drawings.json"));
        Path aside = result.aside().orElseThrow();
        assertEquals(home.resolve("backup/AiTrader 2026-03-17 09.12 nicht lesbar"), aside);
        assertEquals("damaged since", read(aside, "research/insight/analysis.mv.db"));
        assertEquals("why", read(aside, "research/insight/analysis.trace.db"));
        assertFalse(Files.exists(aside.resolve("drawings.json")), "that one is in the state from before");
    }

    @Test void whenItFailsWhatCannotBeReadGoesBackToo() throws Exception {
        ZipBackupStore store = store(home);
        write(home, "research/insight/analysis.mv.db", "then");
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "research/insight/analysis.mv.db", "damaged since");
        unreadable("research/insight/analysis.mv.db");
        store.prepareRestore(state, EnumSet.allOf(BackupPart.class));
        settings.refuse = true;
        RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertFalse(result.worked());
        assertEquals("damaged since", read(home, "research/insight/analysis.mv.db"));
        assertEquals(Optional.empty(), result.aside());
    }

    @Test void anAttemptAfterOneThatWasCutOffStartsFromHowThingsWere() throws Exception {
        ZipBackupStore store = store(home);
        write(home, "research/insight/analysis.mv.db", "then");
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        // As after a power cut: made safe, the old files gone aside, the first new ones in their places.
        unreadable("research/insight/analysis.mv.db");
        write(home, "research/insight/analysis.mv.db", "damaged since");
        BackupState before = store.write(Reason.BEFORE_RESTORE, NOW.plusSeconds(60), Map.of());
        for (boolean refused : new boolean[]{true, false}) {
            settings.refuse = false;
            store.prepareRestore(state, EnumSet.allOf(BackupPart.class));
            Path order = home.resolve("restore/order.json");
            ObjectNode wanted = (ObjectNode) VersionedJsonFile.mapper().readTree(order.toFile());
            wanted.put("before", before.file().toString()).putArray("unread").add("research/insight/analysis.mv.db");
            VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
            write(home, "restore/old/drawings.json", "{\"lines\":7}");
            write(home, "backup/AiTrader 2026-03-16 09.13 nicht lesbar/research/insight/analysis.mv.db", "damaged since");
            write(home, "drawings.json", "{\"lines\":3}");
            write(home, "research/insight/analysis.mv.db", "then");
            settings.refuse = refused;
            RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
            assertEquals(!refused, result.worked());
            assertEquals(refused ? "{\"lines\":7}" : "{\"lines\":3}", read(home, "drawings.json"));
            assertEquals(refused ? "damaged since" : "then", read(home, "research/insight/analysis.mv.db"));
            assertEquals(!refused, result.aside().isPresent());
        }
        assertEquals("damaged since", read(home, "backup/AiTrader 2026-03-16 09.13 nicht lesbar/research/insight/analysis.mv.db"));
    }

    @Test void aProgramThatStillRunsIsNotDisturbed() throws Exception {
        ZipBackupStore store = store(home);
        BackupState state = store.write(Reason.DAILY, NOW, Map.of());
        write(home, "drawings.json", "{\"lines\":7}");
        store.prepareRestore(state, EnumSet.of(BackupPart.DRAWINGS));
        Process other = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-version").start();
        Path order = home.resolve("restore/order.json");
        ObjectNode wanted = (ObjectNode) VersionedJsonFile.mapper().readTree(order.toFile());
        // The process above ends by itself; the parent of this test does not.
        ProcessHandle parent = ProcessHandle.current().parent().orElseThrow();
        wanted.put("process", parent.pid());
        parent.info().startInstant().ifPresent(started -> wanted.put("started", started.toString()));
        VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
        RestoreResult result = store(home).restorePrepared(CLOCK, AT_ONCE).orElseThrow();
        assertTrue(result.problem().contains("noch einmal geöffnet"), result.problem());
        assertEquals("{\"lines\":7}", read(home, "drawings.json"));
        wanted.put("process", other.pid());
        wanted.remove("started");
        VersionedJsonFile.mapper().writeValue(order.toFile(), wanted);
        assertTrue(store(home).restorePrepared(CLOCK, Duration.ofSeconds(30)).orElseThrow().worked());
        assertEquals("{\"lines\":3}", read(home, "drawings.json"));
    }

    // ── Helpers ───────────────────────────────────────────────

    private static void write(Path root, String path, String text) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(3600)));
    }

    /** A file above the limit that takes no room on the disk. */
    private void large(String path) throws IOException {
        Files.createDirectories(home.resolve(path).getParent());
        try (var file = new java.io.RandomAccessFile(home.resolve(path).toFile(), "rw")) {
            file.setLength(StateFile.LARGEST_FILE + 1);
        }
    }

    private void unreadable(String path) {
        live.add(path, new LiveFiles.LiveFile() {
            @Override public void copyTo(Path target) throws IOException { throw new IOException("unreadable"); }
            @Override public String fingerprint() { return ""; }
        });
    }

    private static String read(Path root, String path) throws IOException {
        return Files.readString(root.resolve(path));
    }

    /** What a state is about: the user's files with their text. */
    private static Map<String, String> files(Path root) throws IOException {
        Map<String, String> files = new TreeMap<>();
        for (Map.Entry<String, Path> file : OwnData.below(root).entrySet()) files.put(file.getKey(), Files.readString(file.getValue()));
        assertNotEquals(0, files.size());
        return files;
    }

    private static List<String> entries(Path zip) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile()); Stream<? extends ZipEntry> entries = file.stream()) {
            return entries.map(ZipEntry::getName).sorted().toList();
        }
    }

    private static String text(Path zip, String entry) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return new String(file.getInputStream(file.getEntry(entry)).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Path zip(Path file, Map<String, String> entries) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return file;
    }

    /** Java preferences that live in memory; they can be made to refuse a change. */
    private static final class Memory extends AbstractPreferences {
        private final Map<String, String> values = new TreeMap<>();
        private final Map<String, Memory> children = new TreeMap<>();
        private boolean refuse;

        Memory() {
            super(null, "");
        }

        private Memory(Memory parent, String name) {
            super(parent, name);
        }

        private boolean refuses() {
            for (var node = (AbstractPreferences) this; node != null; node = (AbstractPreferences) node.parent()) {
                if (((Memory) node).refuse) return true;
            }
            return false;
        }

        @Override protected void putSpi(String key, String value) {
            if (refuses()) throw new IllegalStateException("refused");
            values.put(key, value);
        }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { }
        @Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
        @Override protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }
        @Override protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, child -> new Memory(this, child));
        }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }
}
