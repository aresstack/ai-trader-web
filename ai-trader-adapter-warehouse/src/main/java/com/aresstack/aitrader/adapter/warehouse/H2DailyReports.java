package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The archive of the daily reports in an H2 database file of its own. What is asked for in a query stands in
 * columns, the words of a report among them, and the report itself in one JSON document. A report is written once
 * and never changed.
 *
 * <p>One connection, used by one thread at a time.
 */
public final class H2DailyReports implements DailyReportStore, LiveFiles.LiveFile, AutoCloseable {
    /** The database's file in the folder it was opened in. */
    public static final String FILE = "reports.mv.db";
    private static final int SCHEMA = 1;
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule()).registerModule(new Jdk8Module())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            // A record says a lot about itself in methods; only what it is made of is stored.
            .setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .setVisibility(PropertyAccessor.CREATOR, JsonAutoDetect.Visibility.ANY)
            .setDefaultPropertyInclusion(JsonInclude.Include.NON_ABSENT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL);

    private final Connection connection;

    private H2DailyReports(Connection connection) {
        this.connection = connection;
    }

    /**
     * Opens the archive in the given folder and creates it when it is not there yet.
     *
     * @throws IllegalStateException with a message for the user when the file cannot be opened, e.g. because
     *                               another running instance holds it
     */
    public static H2DailyReports open(Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        // Mostly text, a few reports a day over years: packed it takes a fraction of the room, in the daily backup as well.
        return connect("jdbc:h2:file:" + folder.toAbsolutePath().resolve("reports").toString().replace('\\', '/') + ";CACHE_SIZE=4096;COMPRESS=TRUE");
    }

    /** An archive that lives in memory under the given name, for tests. */
    public static H2DailyReports inMemory(String name) {
        return connect("jdbc:h2:mem:" + name);
    }

    private static H2DailyReports connect(String url) {
        try {
            H2DailyReports store = new H2DailyReports(DriverManager.getConnection(url, "sa", ""));
            store.createSchema();
            return store;
        } catch (SQLException failure) {
            throw new IllegalStateException("Das Archiv der Berichte lässt sich nicht öffnen: " + failure.getMessage(), failure);
        }
    }

    private void createSchema() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS schema_version (version INT NOT NULL)");
            try (ResultSet found = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
                found.next();
                int version = found.getInt(1);
                if (version > SCHEMA) {
                    throw new IllegalStateException("Das Archiv der Berichte stammt von einer neueren Programmversion (Schema " + version + ") und wird nicht angefasst.");
                }
                if (version == SCHEMA) return;
            }
            statement.execute("CREATE TABLE daily_report (id VARCHAR(80) PRIMARY KEY, kind VARCHAR(20) NOT NULL, on_day DATE NOT NULL, "
                    + "created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL, words CLOB NOT NULL, body CLOB NOT NULL)");
            statement.execute("CREATE INDEX daily_report_day ON daily_report (on_day, kind)");
            statement.execute("CREATE INDEX daily_report_created ON daily_report (created_at)");
            statement.execute("DELETE FROM schema_version");
            statement.execute("INSERT INTO schema_version VALUES (" + SCHEMA + ")");
        }
    }

    @Override public synchronized void save(DailyReport report) {
        try (PreparedStatement merge = connection.prepareStatement("MERGE INTO daily_report (id, kind, on_day, created_at, words, body) KEY (id) VALUES (?, ?, ?, ?, ?, ?)")) {
            merge.setString(1, report.id());
            merge.setString(2, report.kind().id());
            merge.setObject(3, report.day());
            merge.setObject(4, report.createdAt().atOffset(ZoneOffset.UTC));
            merge.setString(5, DailyReportStore.searched(report));
            merge.setString(6, JSON.writeValueAsString(report));
            merge.executeUpdate();
        } catch (SQLException | JsonProcessingException failure) {
            throw new IllegalStateException("Der Bericht konnte nicht gespeichert werden: " + failure.getMessage(), failure);
        }
    }

    @Override public synchronized Optional<DailyReport> find(String id) {
        return reports("SELECT body FROM daily_report WHERE id = ?", List.of(id)).stream().findFirst();
    }

    @Override public synchronized List<DailyReport> list(Query query) {
        StringBuilder sql = new StringBuilder("SELECT body FROM daily_report WHERE TRUE");
        List<Object> values = new ArrayList<>();
        if (query.kind() != null) {
            sql.append(" AND kind = ?");
            values.add(query.kind().id());
        }
        if (query.from() != null) {
            sql.append(" AND on_day >= ?");
            values.add(query.from());
        }
        if (query.to() != null) {
            sql.append(" AND on_day <= ?");
            values.add(query.to());
        }
        for (String word : query.words()) {
            sql.append(" AND LOCATE(?, words) > 0");
            values.add(word);
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        values.add(query.most());
        return reports(sql.toString(), values);
    }

    private List<DailyReport> reports(String sql, List<Object> values) {
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.size(); i++) select.setObject(i + 1, values.get(i));
            List<DailyReport> found = new ArrayList<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) parse(row.getString(1)).ifPresent(found::add);
            }
            return found;
        } catch (SQLException failure) {
            throw new IllegalStateException("Das Archiv der Berichte konnte nicht gelesen werden: " + failure.getMessage(), failure);
        }
    }

    /** Empty for a report of another version that can no longer be read; the rest of the archive stays usable. */
    private static Optional<DailyReport> parse(String body) {
        try {
            return Optional.of(JSON.readValue(body, DailyReport.class));
        } catch (JsonProcessingException unreadable) {
            System.getLogger(H2DailyReports.class.getName()).log(System.Logger.Level.WARNING, "Ein Bericht des Archivs ist nicht lesbar.", unreadable);
            return Optional.empty();
        }
    }

    // ---- a copy while it is open

    @Override public synchronized void copyTo(Path target) throws IOException {
        DatabaseCopy.write(connection, FILE, target);
    }

    @Override public synchronized String fingerprint() throws IOException {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery("SELECT COUNT(*), MAX(created_at) FROM daily_report")) {
            row.next();
            return "reports/" + SCHEMA + ":" + row.getLong(1) + ":" + row.getString(2);
        } catch (SQLException failure) {
            throw new IOException("Das Archiv der Berichte lässt sich nicht lesen.", failure);
        }
    }

    @Override public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException alreadyClosed) {
            // Nothing is left to be written.
        }
    }
}
