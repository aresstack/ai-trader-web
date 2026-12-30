package com.aresstack.aitrader.application.backup;

import com.aresstack.aitrader.application.backup.BackupState.Reason;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One state a day, the last ten kept, and what is told about them. */
class BackupsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private Instant now = Instant.parse("2026-03-16T08:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final Folder store = new Folder();
    private final Backups backups = new Backups(store, clock, BERLIN);

    @Test void thereIsOneStateADay() {
        assertTrue(backups.daily().isPresent());
        now = now.plusSeconds(3600);
        assertTrue(backups.daily().isEmpty(), "the day has its state");
        // 23:30 UTC is already the next day in Berlin.
        now = Instant.parse("2026-03-16T23:30:00Z");
        assertEquals(Reason.DAILY, backups.daily().orElseThrow().reason());
        assertEquals(2, backups.states().size());
    }

    @Test void theDailyStateCanBeSwitchedOff() {
        backups.change(backups.settings().withDaily(false));
        assertTrue(backups.daily().isEmpty());
        assertTrue(backups.states().isEmpty());
        backups.save(Reason.ASKED);
        assertEquals(1, backups.states().size());
    }

    @Test void aStateTheUserAskedForIsTheOneOfTheDay() {
        backups.save(Reason.ASKED);
        assertTrue(backups.daily().isEmpty());
    }

    @Test void theStateFromBeforeARestoreIsNotTheOneOfTheDay() {
        backups.save(Reason.BEFORE_RESTORE);
        assertTrue(backups.daily().isPresent());
    }

    @Test void theLastTenAreKept() {
        for (int day = 0; day < 14; day++) {
            backups.daily();
            now = now.plusSeconds(24 * 3600);
        }
        List<BackupState> states = backups.states();
        assertEquals(Backups.KEPT, states.size());
        assertEquals(Instant.parse("2026-03-29T08:00:00Z"), states.getFirst().created());
        assertEquals(Instant.parse("2026-03-20T08:00:00Z"), states.getLast().created());
    }

    @Test void severalStatesOfOneDayDoNotPushOutTheDaysBefore() {
        for (int day = 0; day < 9; day++) {
            backups.daily();
            now = now.plusSeconds(24 * 3600);
        }
        for (int time = 0; time < 6; time++) {
            backups.save(Reason.ASKED);
            now = now.plusSeconds(60);
        }
        List<BackupState> states = backups.states();
        assertEquals(Backups.KEPT, states.size());
        assertEquals(Instant.parse("2026-03-16T08:00:00Z"), states.getLast().created(), "the oldest day is still there");
        assertEquals(1, states.stream().filter(state -> state.created().isAfter(Instant.parse("2026-03-25T00:00:00Z"))).count());
    }

    @Test void theStatesOfAnotherComputerAreLeftAlone() {
        for (int number = 0; number < 12; number++) store.add(now.minusSeconds(number), Reason.DAILY, false);
        assertTrue(backups.daily().isPresent(), "the other computer's state of today says nothing about this one");
        assertEquals(13, backups.states().size());
        assertTrue(store.deleted.isEmpty());
    }

    @Test void anotherFolderGetsTheOwnStatesAndTheOldOneKeepsThem() {
        backups.daily();
        store.add(now, Reason.DAILY, false);
        backups.moveTo(Path.of("neu"));
        assertEquals(List.of(Path.of("neu", "0.zip")), store.copies);
        assertEquals(Path.of("neu"), backups.settings().folder());
        assertTrue(store.deleted.isEmpty());
    }

    @Test void aFolderThatIsGoneCanBeReplaced() {
        store.unreachable = true;
        assertThrows(BackupException.class, backups::states);
        backups.moveTo(Path.of("neu"));
        assertEquals(Path.of("neu"), backups.settings().folder());
    }

    @Test void theUserReadsHowMuchThereIs() {
        backups.describe(BackupPart.WATCHLISTS, () -> " 3 Listen, 27 Werte ");
        backups.describe(BackupPart.ALERTS, () -> {
            throw new IllegalStateException("not ready");
        });
        backups.save(Reason.ASKED);
        assertEquals(Map.of(BackupPart.WATCHLISTS, "3 Listen, 27 Werte"), store.summaries);
        store.present.put(BackupPart.WATCHLISTS, new PartContent(1, 10, now, "", "a"));
        store.present.put(BackupPart.ALERTS, new PartContent(1, 10, now, "", "b"));
        assertEquals("3 Listen, 27 Werte", backups.present().get(BackupPart.WATCHLISTS).summary());
        assertEquals("", backups.present().get(BackupPart.ALERTS).summary());
    }

    @Test void changesAreToldAndNothingIsBroughtBackWithoutAChoice() {
        List<String> told = new ArrayList<>();
        var subscription = backups.onChange(() -> told.add("changed"));
        BackupState state = backups.save(Reason.ASKED);
        backups.change(backups.settings());
        assertEquals(1, told.size(), "the same settings are no change");
        backups.change(backups.settings().withDaily(false));
        assertEquals(2, told.size());
        subscription.close();
        backups.change(backups.settings().withDaily(true));
        assertEquals(2, told.size());
        assertThrows(BackupException.class, () -> backups.restoreAtNextStart(state, Set.of()));
        backups.restoreAtNextStart(state, EnumSet.of(BackupPart.DRAWINGS));
        assertEquals(Set.of(BackupPart.DRAWINGS), store.wanted);
    }

    @Test void contentIsComparedByItsFingerprint() {
        PartContent one = new PartContent(1, 10, now, "3 Listen", "a");
        assertTrue(one.sameAs(new PartContent(2, 11, now.plusSeconds(1), "", "a")));
        assertFalse(one.sameAs(new PartContent(1, 10, now, "3 Listen", "b")));
        assertFalse(one.sameAs(null));
        assertFalse(new PartContent(1, 1, now, "", "").sameAs(new PartContent(1, 1, now, "", "")), "unknown is not the same");
    }

    /** States that are only remembered. */
    private static final class Folder implements BackupStore {
        private final List<BackupState> states = new ArrayList<>();
        private final List<Path> deleted = new ArrayList<>();
        private final List<Path> copies = new ArrayList<>();
        private final Map<BackupPart, PartContent> present = new EnumMap<>(BackupPart.class);
        private BackupSettings settings = new BackupSettings(true, Path.of("alt"));
        private Map<BackupPart, String> summaries = Map.of();
        private Set<BackupPart> wanted = Set.of();
        private boolean unreachable;
        private int number;

        BackupState add(Instant created, Reason reason, boolean own) {
            BackupState state = new BackupState(settings.folder().resolve(number++ + ".zip"), created, reason, own, 1, Map.of(), List.of());
            states.add(state);
            states.sort(Comparator.comparing(BackupState::created).reversed());
            return state;
        }

        @Override public BackupSettings settings() { return settings; }
        @Override public void save(BackupSettings changed) { settings = changed; }
        @Override public Map<BackupPart, PartContent> present() { return present; }
        @Override public List<BackupState> states() {
            if (unreachable) throw new BackupException("Der Ordner ist nicht erreichbar.");
            return List.copyOf(states);
        }
        @Override public BackupState write(Reason reason, Instant now, Map<BackupPart, String> words) {
            summaries = words;
            return add(now, reason, true);
        }
        @Override public BackupState read(Path file) { throw new UnsupportedOperationException(); }
        @Override public void delete(BackupState state) {
            states.remove(state);
            deleted.add(state.file());
        }
        @Override public void copy(BackupState state, Path target) { copies.add(target); }
        @Override public void copyInto(BackupState state, Path folder) { copies.add(folder.resolve(state.file().getFileName())); }
        @Override public void prepareRestore(BackupState state, Set<BackupPart> parts) { wanted = parts; }
        @Override public Optional<RestoreResult> restored() { return Optional.empty(); }
    }
}
