package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.evidence.EvidenceResults;
import com.aresstack.aitrader.application.evidence.EvidenceStore;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The measured track record of patterns and signals in an H2 database file of its own. The outcomes are
 * plain rows, one per signal, situation and number of days, so they can be queried like any other table;
 * the days of the signals are packed per share, because nobody but the measurement reads them.
 *
 * <p>One connection, used by one thread at a time. Everything in here can be computed again from the daily
 * prices, so a file of an unknown layout is emptied and not converted.
 */
public final class H2EvidenceStore implements EvidenceStore {
    /** Name of the file in the folder given to {@link #open}. */
    public static final String FILE = "evidence.mv.db";

    private static final int SCHEMA = 2;
    /** What came with the second layout; empty until the next measurement. */
    private static final String WARRANT = "warrant_cases INT, warrant_mean DOUBLE PRECISION, warrant_gains DOUBLE PRECISION, "
            + "warrant_usual_mean DOUBLE PRECISION, warrant_usual_gains DOUBLE PRECISION";

    private final Connection connection;

    private H2EvidenceStore(Connection connection) {
        this.connection = connection;
    }

    /**
     * Opens the store in the given folder and creates it when it is not there yet.
     *
     * @throws IllegalStateException with a message for the user when the file cannot be opened, e.g. because
     *                               another running instance holds it
     */
    public static H2EvidenceStore open(Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        // Read from start to end once and then answered from memory, so a small cache will do.
        return connect(H2File.in(folder, FILE) + ";CACHE_SIZE=8192");
    }

    /** A store that lives in memory under the given name, for tests. */
    public static H2EvidenceStore inMemory(String name) {
        return connect("jdbc:h2:mem:" + name);
    }

    private static H2EvidenceStore connect(String url) {
        try {
            H2EvidenceStore store = new H2EvidenceStore(DriverManager.getConnection(url, "sa", ""));
            store.createSchema();
            return store;
        } catch (SQLException failure) {
            throw new IllegalStateException("Der Speicher der gemessenen Signale lässt sich nicht öffnen: " + failure.getMessage(), failure);
        }
    }

    private void createSchema() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS schema_version (version INT NOT NULL)");
            int version;
            try (ResultSet found = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
                found.next();
                version = found.getInt(1);
            }
            if (version == SCHEMA) return;
            if (version == 1) {
                // Working through all shares again would take minutes, and the old results are good until the new ones are there.
                statement.execute("ALTER TABLE outcome ADD (" + WARRANT + ")");
                statement.execute("UPDATE schema_version SET version = " + SCHEMA);
                return;
            }
            for (String table : List.of("share", "measurement", "market_phase", "subject", "report", "outcome")) {
                statement.execute("DROP TABLE IF EXISTS " + table);
            }
            statement.execute("CREATE TABLE share (share_key VARCHAR(40) PRIMARY KEY, isin VARCHAR(20) NOT NULL, name VARCHAR(300) NOT NULL, "
                    + "market VARCHAR(10) NOT NULL, stamp BIGINT NOT NULL, rules VARCHAR(40) NOT NULL, first_day DATE, last_day DATE, "
                    + "sessions INT NOT NULL, content BINARY VARYING(1000000) NOT NULL)");
            statement.execute("CREATE TABLE measurement (rules VARCHAR(40) NOT NULL, measured_at TIMESTAMP(6) WITH TIME ZONE NOT NULL, "
                    + "securities INT NOT NULL, newest_day DATE NOT NULL)");
            statement.execute("CREATE TABLE market_phase (market VARCHAR(10) PRIMARY KEY, phase VARCHAR(20) NOT NULL)");
            statement.execute("CREATE TABLE subject (id VARCHAR(120) PRIMARY KEY, position INT NOT NULL, family VARCHAR(20) NOT NULL, "
                    + "label VARCHAR(300) NOT NULL, expectation VARCHAR(20) NOT NULL, rule VARCHAR(2000) NOT NULL)");
            statement.execute("CREATE TABLE report (subject_id VARCHAR(120) NOT NULL, market VARCHAR(10) NOT NULL, trend VARCHAR(20) NOT NULL, "
                    + "phase VARCHAR(20) NOT NULL, securities INT NOT NULL, from_day DATE NOT NULL, check_from DATE NOT NULL, to_day DATE NOT NULL, "
                    + "costs DOUBLE PRECISION NOT NULL, PRIMARY KEY (subject_id, market, trend, phase))");
            statement.execute("CREATE TABLE outcome (subject_id VARCHAR(120) NOT NULL, market VARCHAR(10) NOT NULL, trend VARCHAR(20) NOT NULL, "
                    + "phase VARCHAR(20) NOT NULL, trading_days INT NOT NULL, cases INT NOT NULL, dates INT NOT NULL, mean DOUBLE PRECISION NOT NULL, "
                    + "median DOUBLE PRECISION NOT NULL, higher DOUBLE PRECISION NOT NULL, usual_mean DOUBLE PRECISION NOT NULL, "
                    + "usual_higher DOUBLE PRECISION NOT NULL, low DOUBLE PRECISION NOT NULL, high DOUBLE PRECISION NOT NULL, "
                    + "any_day DOUBLE PRECISION NOT NULL, check_cases INT NOT NULL, check_advantage DOUBLE PRECISION NOT NULL, "
                    + "verdict VARCHAR(20) NOT NULL, " + WARRANT + ", PRIMARY KEY (subject_id, market, trend, phase, trading_days))");
            statement.execute("DELETE FROM schema_version");
            statement.execute("INSERT INTO schema_version VALUES (" + SCHEMA + ")");
        }
    }

    // ---- shares ----

    @Override public synchronized Map<String, Long> stamps(String rules) {
        try (PreparedStatement select = connection.prepareStatement("SELECT share_key, stamp FROM share WHERE rules = ?")) {
            select.setString(1, rules);
            Map<String, Long> stamps = new HashMap<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) stamps.put(row.getString(1), row.getLong(2));
            }
            return stamps;
        } catch (SQLException failure) {
            throw failed("Die gemessenen Aktien konnten nicht gelesen werden", failure);
        }
    }

    @Override public void save(String rules, ShareSignals share) {
        // Packing takes longer than writing, so it stays outside of the lock.
        byte[] content = PackedSignals.pack(share);
        synchronized (this) {
            try (PreparedStatement merge = connection.prepareStatement("MERGE INTO share (share_key, isin, name, market, stamp, rules, "
                    + "first_day, last_day, sessions, content) KEY (share_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                merge.setString(1, share.key());
                merge.setString(2, share.isin());
                merge.setString(3, cut(share.name(), 300));
                merge.setString(4, share.market());
                merge.setLong(5, share.stamp());
                merge.setString(6, rules);
                merge.setObject(7, share.size() == 0 ? null : LocalDate.ofEpochDay(share.days()[0]));
                merge.setObject(8, share.size() == 0 ? null : LocalDate.ofEpochDay(share.days()[share.size() - 1]));
                merge.setInt(9, share.size());
                merge.setBytes(10, content);
                merge.executeUpdate();
            } catch (SQLException failure) {
                throw failed("Die Signale einer Aktie konnten nicht gespeichert werden", failure);
            }
        }
    }

    @Override public void read(String rules, Consumer<ShareSignals> reader) {
        // One share at a time: all of them together would be a heavy load to hold.
        for (String key : stamps(rules).keySet()) share(rules, key).ifPresent(reader);
    }

    @Override public Optional<ShareSignals> share(String rules, String key) {
        String isin, name, market;
        long stamp;
        byte[] content;
        synchronized (this) {
            try (PreparedStatement select = connection.prepareStatement("SELECT isin, name, market, stamp, content FROM share WHERE share_key = ? AND rules = ?")) {
                select.setString(1, key);
                select.setString(2, rules);
                try (ResultSet row = select.executeQuery()) {
                    if (!row.next()) return Optional.empty();
                    isin = row.getString(1);
                    name = row.getString(2);
                    market = row.getString(3);
                    stamp = row.getLong(4);
                    content = row.getBytes(5);
                }
            } catch (SQLException failure) {
                throw failed("Die Signale einer Aktie konnten nicht gelesen werden", failure);
            }
        }
        return Optional.of(PackedSignals.unpack(isin, name, market, stamp, content));
    }

    @Override public synchronized void forget(String rules, Set<String> keys) {
        try (PreparedStatement older = connection.prepareStatement("DELETE FROM share WHERE rules <> ?");
             PreparedStatement one = connection.prepareStatement("DELETE FROM share WHERE share_key = ?")) {
            older.setString(1, rules);
            older.executeUpdate();
            for (String key : keys) {
                one.setString(1, key);
                one.addBatch();
            }
            if (!keys.isEmpty()) one.executeBatch();
        } catch (SQLException failure) {
            throw failed("Überholte Signale konnten nicht entfernt werden", failure);
        }
    }

    // ---- results ----

    @Override public synchronized void publish(EvidenceResults results) {
        try {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                for (String table : List.of("measurement", "market_phase", "subject", "report", "outcome")) statement.execute("DELETE FROM " + table);
            }
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO measurement VALUES (?, ?, ?, ?)")) {
                insert.setString(1, results.rules());
                insert.setObject(2, results.measuredAt().atOffset(ZoneOffset.UTC));
                insert.setInt(3, results.securities());
                insert.setObject(4, results.newestDay());
                insert.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO market_phase VALUES (?, ?)")) {
                for (Map.Entry<Situation.Market, Situation.Phase> entry : results.phases().entrySet()) {
                    insert.setString(1, entry.getKey().name());
                    insert.setString(2, entry.getValue().name());
                    insert.executeUpdate();
                }
            }
            Map<String, EvidenceSubject> subjects = new LinkedHashMap<>();
            for (EvidenceReport report : results.reports()) subjects.putIfAbsent(report.subject().id(), report.subject());
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO subject VALUES (?, ?, ?, ?, ?, ?)")) {
                int position = 0;
                for (EvidenceSubject subject : subjects.values()) {
                    insert.setString(1, subject.id());
                    insert.setInt(2, position++);
                    insert.setString(3, subject.family().name());
                    insert.setString(4, cut(subject.label(), 300));
                    insert.setString(5, subject.expectation().name());
                    insert.setString(6, cut(subject.rule(), 2000));
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            try (PreparedStatement head = connection.prepareStatement("INSERT INTO report VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
                 PreparedStatement row = connection.prepareStatement("INSERT INTO outcome VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (EvidenceReport report : results.reports()) {
                    situation(head, report);
                    head.setInt(5, report.securities());
                    head.setObject(6, report.from());
                    head.setObject(7, report.checkFrom());
                    head.setObject(8, report.to());
                    head.setDouble(9, report.costs());
                    head.addBatch();
                    for (Outcome outcome : report.outcomes()) {
                        situation(row, report);
                        row.setInt(5, outcome.days());
                        row.setInt(6, outcome.cases());
                        row.setInt(7, outcome.dates());
                        row.setDouble(8, outcome.mean());
                        row.setDouble(9, outcome.median());
                        row.setDouble(10, outcome.higher());
                        row.setDouble(11, outcome.usualMean());
                        row.setDouble(12, outcome.usualHigher());
                        row.setDouble(13, outcome.low());
                        row.setDouble(14, outcome.high());
                        row.setDouble(15, outcome.anyDay());
                        row.setInt(16, outcome.checkCases());
                        row.setDouble(17, outcome.checkAdvantage());
                        row.setString(18, outcome.verdict().name());
                        warrant(row, outcome.warrant().orElse(null));
                        row.addBatch();
                    }
                }
                head.executeBatch();
                row.executeBatch();
            }
            connection.commit();
        } catch (SQLException failure) {
            rollback();
            throw failed("Die Messung konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    private static void warrant(PreparedStatement row, WarrantOutcome warrant) throws SQLException {
        row.setObject(19, warrant == null ? null : warrant.cases());
        row.setObject(20, warrant == null ? null : warrant.mean());
        row.setObject(21, warrant == null ? null : warrant.gains());
        row.setObject(22, warrant == null ? null : warrant.usualMean());
        row.setObject(23, warrant == null ? null : warrant.usualGains());
    }

    private static Optional<WarrantOutcome> warrant(ResultSet row) throws SQLException {
        int cases = row.getInt(19);
        return row.wasNull() ? Optional.empty()
                : Optional.of(new WarrantOutcome(cases, row.getDouble(20), row.getDouble(21), row.getDouble(22), row.getDouble(23)));
    }

    private static void situation(PreparedStatement insert, EvidenceReport report) throws SQLException {
        insert.setString(1, report.subject().id());
        insert.setString(2, report.situation().market().name());
        insert.setString(3, report.situation().trend().name());
        insert.setString(4, report.situation().phase().name());
    }

    @Override public synchronized Optional<EvidenceResults> results() {
        try (Statement statement = connection.createStatement()) {
            String rules;
            Instant measuredAt;
            int securities;
            LocalDate newestDay;
            try (ResultSet row = statement.executeQuery("SELECT rules, measured_at, securities, newest_day FROM measurement")) {
                if (!row.next()) return Optional.empty();
                rules = row.getString(1);
                measuredAt = row.getObject(2, OffsetDateTime.class).toInstant();
                securities = row.getInt(3);
                newestDay = row.getObject(4, LocalDate.class);
            }
            Map<Situation.Market, Situation.Phase> phases = new EnumMap<>(Situation.Market.class);
            try (ResultSet row = statement.executeQuery("SELECT market, phase FROM market_phase")) {
                while (row.next()) phases.put(Situation.Market.valueOf(row.getString(1)), Situation.Phase.valueOf(row.getString(2)));
            }
            Map<String, EvidenceSubject> subjects = new LinkedHashMap<>();
            try (ResultSet row = statement.executeQuery("SELECT id, family, label, expectation, rule FROM subject ORDER BY position")) {
                while (row.next()) {
                    subjects.put(row.getString(1), new EvidenceSubject(row.getString(1), EvidenceFamily.valueOf(row.getString(2)), row.getString(3),
                            Expectation.valueOf(row.getString(4)), row.getString(5)));
                }
            }
            Map<String, Map<Situation, List<Outcome>>> outcomes = new HashMap<>();
            try (ResultSet row = statement.executeQuery("SELECT subject_id, market, trend, phase, trading_days, cases, dates, mean, median, higher, "
                    + "usual_mean, usual_higher, low, high, any_day, check_cases, check_advantage, verdict, warrant_cases, warrant_mean, warrant_gains, "
                    + "warrant_usual_mean, warrant_usual_gains FROM outcome")) {
                while (row.next()) {
                    outcomes.computeIfAbsent(row.getString(1), id -> new HashMap<>()).computeIfAbsent(situation(row), situation -> new ArrayList<>())
                            .add(new Outcome(row.getInt(5), row.getInt(6), row.getInt(7), row.getDouble(8), row.getDouble(9), row.getDouble(10),
                                    row.getDouble(11), row.getDouble(12), row.getDouble(13), row.getDouble(14), row.getDouble(15), row.getInt(16),
                                    row.getDouble(17), Verdict.valueOf(row.getString(18)), warrant(row)));
                }
            }
            List<EvidenceReport> reports = new ArrayList<>();
            try (ResultSet row = statement.executeQuery("SELECT subject_id, market, trend, phase, securities, from_day, check_from, to_day, costs FROM report")) {
                while (row.next()) {
                    EvidenceSubject subject = subjects.get(row.getString(1));
                    Situation situation = situation(row);
                    List<Outcome> found = outcomes.getOrDefault(row.getString(1), Map.of()).get(situation);
                    if (subject == null || found == null) continue;
                    reports.add(new EvidenceReport(subject, situation, row.getInt(5), row.getObject(6, LocalDate.class),
                            row.getObject(7, LocalDate.class), row.getObject(8, LocalDate.class), row.getDouble(9), found));
                }
            }
            return Optional.of(new EvidenceResults(rules, measuredAt, securities, newestDay, phases, reports));
        } catch (SQLException failure) {
            throw failed("Die gespeicherte Messung konnte nicht gelesen werden", failure);
        }
    }

    private static Situation situation(ResultSet row) throws SQLException {
        return new Situation(Situation.Market.valueOf(row.getString(2)), Situation.Trend.valueOf(row.getString(3)),
                Situation.Phase.valueOf(row.getString(4)));
    }

    @Override public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // The application is ending; what was committed is safe.
        }
    }

    private void rollback() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The failure that led here is reported.
        }
    }

    private void autoCommit() {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            // The next statement fails with its own message.
        }
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }

    private static IllegalStateException failed(String message, SQLException failure) {
        return new IllegalStateException(message + ": " + failure.getMessage(), failure);
    }
}
