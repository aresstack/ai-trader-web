package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.application.backup.BackupPart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What belongs to a state of the user's data and what never does. */
class OwnDataTest {
    @TempDir Path home;

    @Test void everyKindOfDataHasItsName() {
        assertPart(BackupPart.WATCHLISTS, "watchlists.xml", "research/watchlist/standard.json");
        assertPart(BackupPart.DRAWINGS, "drawings.json", "whiteboard/whiteboard.svg");
        assertPart(BackupPart.ALERTS, "research/alerts/alerts.json");
        assertPart(BackupPart.PRACTICE, "practice/uebung-1.json", "practice/einstellungen.json", "practice/archiv/uebung-1-20260316-091200.json");
        assertPart(BackupPart.JOURNAL, "research/journal/2026.json");
        assertPart(BackupPart.IDEAS, "research/ideas/ideas.json", "research/insight/analysis.mv.db", "research/lab/12.json", "research/briefing/notes.json",
                "research/daily/reports.mv.db");
        assertPart(BackupPart.TRADING, "trading/fees/tariff.json", "trading/desktop/plans.json");
        assertPart(BackupPart.CONVERSATIONS, "assistant/conversations/nora.jsonl");
        assertPart(BackupPart.SCHOOL, "research/school/progress.json", "research/replay/results.json");
        assertPart(BackupPart.COMPANIES, "informer/analysts/DE0000000077/20260316T080000Z.json");
        assertPart(BackupPart.SETTINGS, "shortcuts.json", "perspectives.json", "assistant/models.json", "research/trader/profile.json",
                "research/news/symbols.json");
    }

    @Test void aNewFeatureIsPartOfItWithoutBeingNamed() {
        assertPart(BackupPart.WINDOWS, "research/something-new/state.json", "research/something-new/deep/er.json", "another/thing.json",
                "research/watchlist/recent.json");
    }

    @Test void nothingThatOpensSomethingIsEverPartOfIt() {
        assertLeftOut("keepass/pairing.key", "keepass/anything.json", "mcp-token.txt", "mcp-endpoint.txt", "launcher.properties",
                "research/new/api-token.json", "research/new/Secret.txt", "research/new/passwort.txt", "research/new/own.key",
                "database.kdbx", "research/new/credentials.json", "research/new/cert.p12");
    }

    @Test void whatTheProgramGetsAgainIsLeftOut() {
        assertLeftOut("logs/aitrader-0.log", "chart-memory/a.json", "sound/bank.sf2", "demo/watchlists.xml", "backup/a.zip",
                "restore/order.json", "backup.json", "informer/index-catalog.json", "informer/index-memberships/DE1/1.json",
                "informer/python/pyodide.js", "research/history/a.bars.gz", "research/evidence/evidence.mv.db",
                "research/something-new/cache/page.json", "research/etf/etf-pages.json",
                "research/briefing/headlines/demo.json", "trading/exchange-rates.json", "research/events/finviz-fetches.properties",
                "research/news/marketaux-budget.properties", "watchlists.xml.bak", "drawings.json.tmp", "research/insight/analysis.trace.db");
    }

    @Test void aStateNeverHoldsTheOnesBeforeIt() {
        assertLeftOut("snapshots/AiTrader 2026-03-16 09.12.zip", "snapshots/AiTrader-Demo 2026-03-16 09.12.31 (2).zip",
                "AiTrader Umzug 2026-03-16.zip", "berichte/AiTrader-Bericht-2026-03-16-0912.zip", "snapshots/AiTrader 2026-03-16 09.12.zip.1a2b3c4d.part");
    }

    @Test void onlyPathsBelowTheDataFolderAreAccepted() {
        assertLeftOut("", "/etc/passwd", "../watchlists.xml", "research/../../x.json", "C:/x.json", "research\\x.json", "a//b.json", "./x.json",
                "research/");
    }

    @Test void ofWhatIsCollectedAgainAndAgainTheNewestCounts() throws Exception {
        for (String file : List.of("research/screener/runs/momentum/20260310T080000Z.json", "research/screener/runs/momentum/20260316T080000Z.json",
                "research/screener/runs/value/20260301T080000Z.json", "research/screener/profiles.json",
                "informer/analysts/DE0000000077/20260110T080000Z.json", "informer/analysts/DE0000000077/20260120T080000Z.json",
                "informer/analysts/DE0000000077/20260302T080000Z.json", "logs/aitrader-0.log")) write(file);
        assertEquals(List.of("informer/analysts/DE0000000077/20260120T080000Z.json", "informer/analysts/DE0000000077/20260302T080000Z.json",
                "research/screener/profiles.json", "research/screener/runs/momentum/20260316T080000Z.json",
                "research/screener/runs/value/20260301T080000Z.json"), List.copyOf(OwnData.below(home).keySet()));
    }

    @Test void whatAStoreWouldFallBackToGoesToo() throws Exception {
        for (String file : List.of("watchlists.xml", "watchlists.xml.bak", "drawings.json", "drawings.json.bak", "drawings.json.tmp",
                "keepass/pairing.key", "research/insight/analysis.mv.db", "research/insight/analysis.trace.db",
                "informer/analysts/DE0000000077/20260110T080000Z.json", "research/screener/runs/value/20260301T080000Z.json")) write(file);
        assertEquals(List.of("drawings.json", "drawings.json.bak", "drawings.json.tmp"),
                List.copyOf(OwnData.replacedBy(home, EnumSet.of(BackupPart.DRAWINGS)).keySet()));
        // What was collected over time only ever gets more.
        assertEquals(List.of("research/insight/analysis.mv.db", "research/insight/analysis.trace.db"),
                List.copyOf(OwnData.replacedBy(home, EnumSet.of(BackupPart.IDEAS, BackupPart.COMPANIES, BackupPart.WINDOWS)).keySet()));
    }

    @Test void aMissingFolderIsEmpty() throws Exception {
        assertEquals(0, OwnData.below(home.resolve("new")).size());
    }

    private void write(String path) throws Exception {
        Path file = home.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, path);
    }

    private static void assertPart(BackupPart part, String... paths) {
        for (String path : paths) assertEquals(Optional.of(part), OwnData.partOf(path), path);
    }

    private static void assertLeftOut(String... paths) {
        for (String path : paths) assertEquals(Optional.empty(), OwnData.partOf(path), path);
    }
}
