package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.backup.LiveFiles;
import com.aresstack.aitrader.application.insight.CountryLinkStore;
import com.aresstack.aitrader.application.insight.HypothesisStore;
import com.aresstack.aitrader.application.insight.ObservationStore;
import com.aresstack.aitrader.application.insight.ReportStore;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportRef;
import com.aresstack.aitrader.domain.insight.ReportSection;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The analysis data store in one H2 database file. Three logically separate areas share it: what sources
 * delivered and what was computed from it ({@code observation}, told apart by its layer), the hypotheses, and
 * the reports with the reports they rest on, plus the entered connections between companies and countries. Rows
 * are only ever added: a corrected value, a reworded hypothesis and a newer report each get a new row next to
 * the old one, and a replaced or withdrawn country link is marked as retired, not erased.
 *
 * <p>One connection, used by one thread at a time. The file is locked while the application runs, so a second
 * process cannot open it at the same time.
 */
public final class H2Warehouse implements ReportStore, HypothesisStore, ObservationStore, CountryLinkStore, LiveFiles.LiveFile, AutoCloseable {
    /** The database's file in the folder it was opened in. */
    public static final String FILE = "analysis.mv.db";
    private static final int SCHEMA = 2;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Connection connection;

    private H2Warehouse(Connection connection) {
        this.connection = connection;
    }

    /**
     * Opens the store in the given folder and creates it when it is not there yet.
     *
     * @throws IllegalStateException with a message for the user when the file cannot be opened, e.g. because
     *                               another running instance holds it
     */
    public static H2Warehouse open(Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return connect("jdbc:h2:file:" + folder.toAbsolutePath().resolve("analysis").toString().replace('\\', '/'));
    }

    /** A store that lives in memory under the given name, for tests. */
    public static H2Warehouse inMemory(String name) {
        return connect("jdbc:h2:mem:" + name);
    }

    private static H2Warehouse connect(String url) {
        try {
            Connection connection = DriverManager.getConnection(url, "sa", "");
            H2Warehouse warehouse = new H2Warehouse(connection);
            warehouse.createSchema();
            return warehouse;
        } catch (SQLException failure) {
            throw new IllegalStateException("Der Analysespeicher lässt sich nicht öffnen: " + failure.getMessage(), failure);
        }
    }

    private void createSchema() throws SQLException {
        int existing;
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS schema_version (version INT NOT NULL)");
            try (ResultSet found = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
                found.next();
                int version = found.getInt(1);
                if (version > SCHEMA) {
                    throw new IllegalStateException("Der Analysespeicher stammt von einer neueren Programmversion (Schema "
                            + version + ") und wird nicht angefasst.");
                }
                if (version == SCHEMA) return;
                existing = version;
            }
            if (existing < 1) {
            statement.execute("CREATE TABLE data_source (id VARCHAR(80) PRIMARY KEY, label VARCHAR(200) NOT NULL, "
                    + "content VARCHAR(1000) NOT NULL, terms VARCHAR(1000) NOT NULL)");
            statement.execute("CREATE TABLE observation (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                    + "source_id VARCHAR(80) NOT NULL, layer VARCHAR(16) NOT NULL, subject VARCHAR(200) NOT NULL, "
                    + "metric VARCHAR(300) NOT NULL, number_value DECIMAL(38, 10), text_value VARCHAR(4000) NOT NULL, "
                    + "unit VARCHAR(60) NOT NULL, observed_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "published_at TIMESTAMP WITH TIME ZONE, imported_at TIMESTAMP WITH TIME ZONE NOT NULL)");
            statement.execute("CREATE INDEX observation_series ON observation (subject, metric, observed_at)");
            statement.execute("CREATE INDEX observation_source ON observation (source_id, imported_at)");
            statement.execute("CREATE TABLE hypothesis (id VARCHAR(40) NOT NULL, version INT NOT NULL, title VARCHAR(400) NOT NULL, "
                    + "state VARCHAR(20) NOT NULL, changed_at TIMESTAMP WITH TIME ZONE NOT NULL, body CLOB NOT NULL, "
                    + "PRIMARY KEY (id, version))");
            statement.execute("CREATE TABLE report (id VARCHAR(300) NOT NULL, version INT NOT NULL, kind VARCHAR(20) NOT NULL, "
                    + "subject VARCHAR(200) NOT NULL, hypothesis_id VARCHAR(40) NOT NULL, title VARCHAR(600) NOT NULL, "
                    + "created_at TIMESTAMP WITH TIME ZONE NOT NULL, period_from DATE, period_to DATE, "
                    + "data_as_of TIMESTAMP WITH TIME ZONE, method_id VARCHAR(80) NOT NULL, method_version VARCHAR(20) NOT NULL, "
                    + "summary VARCHAR(4000) NOT NULL, body CLOB NOT NULL, PRIMARY KEY (id, version))");
            statement.execute("CREATE INDEX report_hypothesis ON report (hypothesis_id)");
            statement.execute("CREATE TABLE report_basis (report_id VARCHAR(300) NOT NULL, report_version INT NOT NULL, "
                    + "basis_id VARCHAR(300) NOT NULL, basis_version INT NOT NULL, "
                    + "PRIMARY KEY (report_id, report_version, basis_id))");
            }
            if (existing < 2) {
                statement.execute("CREATE TABLE country_link (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                        + "subject VARCHAR(200) NOT NULL, country VARCHAR(2) NOT NULL, kind VARCHAR(20) NOT NULL, "
                        + "share_percent DECIMAL(7, 3), note VARCHAR(1000) NOT NULL, source VARCHAR(1000) NOT NULL, "
                        + "origin VARCHAR(20) NOT NULL, recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                        + "retired_at TIMESTAMP WITH TIME ZONE)");
                statement.execute("CREATE INDEX country_link_subject ON country_link (subject)");
                statement.execute("CREATE INDEX country_link_country ON country_link (country)");
            }
            statement.execute("DELETE FROM schema_version");
            statement.execute("INSERT INTO schema_version VALUES (" + SCHEMA + ")");
        }
    }

    // ---- reports ----

    @Override public synchronized Report save(Report draft) {
        try {
            connection.setAutoCommit(false);
            int version = 1;
            try (PreparedStatement next = connection.prepareStatement("SELECT MAX(version) FROM report WHERE id = ?")) {
                next.setString(1, draft.id());
                try (ResultSet found = next.executeQuery()) {
                    if (found.next()) version = found.getInt(1) + 1;
                }
            }
            Report stored = draft.numbered(version);
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO report (id, version, kind, subject, "
                    + "hypothesis_id, title, created_at, period_from, period_to, data_as_of, method_id, method_version, summary, body) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                insert.setString(1, stored.id());
                insert.setInt(2, stored.version());
                insert.setString(3, stored.kind().name());
                insert.setString(4, stored.subject());
                insert.setString(5, stored.hypothesisId());
                insert.setString(6, cut(stored.title(), 600));
                insert.setObject(7, stored.createdAt().atOffset(java.time.ZoneOffset.UTC));
                insert.setObject(8, stored.from(), Types.DATE);
                insert.setObject(9, stored.to(), Types.DATE);
                insert.setObject(10, stored.dataAsOf() == null ? null : stored.dataAsOf().atOffset(java.time.ZoneOffset.UTC));
                insert.setString(11, stored.methodId());
                insert.setString(12, stored.methodVersion());
                insert.setString(13, cut(stored.summary(), 4000));
                insert.setString(14, body(stored));
                insert.executeUpdate();
            }
            try (PreparedStatement basis = connection.prepareStatement("MERGE INTO report_basis KEY (report_id, report_version, basis_id) VALUES (?, ?, ?, ?)")) {
                for (ReportRef ref : stored.basedOn()) {
                    basis.setString(1, stored.id());
                    basis.setInt(2, stored.version());
                    basis.setString(3, ref.reportId());
                    basis.setInt(4, ref.version());
                    basis.executeUpdate();
                }
            }
            connection.commit();
            return stored;
        } catch (SQLException failure) {
            rollback();
            throw failed("Der Bericht konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    @Override public synchronized Optional<Report> latest(String reportId) {
        return reports("SELECT * FROM report WHERE id = ? ORDER BY version DESC LIMIT 1", reportId).stream().findFirst();
    }

    @Override public synchronized Optional<Report> version(String reportId, int version) {
        return reports("SELECT * FROM report WHERE id = ? AND version = ?", reportId, version).stream().findFirst();
    }

    @Override public synchronized List<Report> history(String reportId) {
        return reports("SELECT * FROM report WHERE id = ? ORDER BY version DESC", reportId);
    }

    @Override public synchronized List<Report> latest() {
        return reports("SELECT r.* FROM report r WHERE r.version = (SELECT MAX(o.version) FROM report o WHERE o.id = r.id) "
                + "ORDER BY r.created_at DESC");
    }

    private List<Report> reports(String sql, Object... arguments) {
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            for (int index = 0; index < arguments.length; index++) select.setObject(index + 1, arguments[index]);
            List<Report> result = new ArrayList<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) result.add(report(row));
            }
            return result;
        } catch (SQLException | IOException failure) {
            throw failed("Die Berichte konnten nicht gelesen werden", failure);
        }
    }

    private static Report report(ResultSet row) throws SQLException, IOException {
        JsonNode body = JSON.readTree(row.getString("body"));
        Map<String, String> parameters = new LinkedHashMap<>();
        body.path("parameters").properties().forEach(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
        List<String> sources = new ArrayList<>();
        body.path("sources").forEach(node -> sources.add(node.asText()));
        List<ReportRef> basedOn = new ArrayList<>();
        body.path("basedOn").forEach(node -> basedOn.add(new ReportRef(node.path("id").asText(), node.path("version").asInt())));
        List<ReportSection> sections = new ArrayList<>();
        for (JsonNode section : body.path("sections")) {
            List<Finding> findings = new ArrayList<>();
            for (JsonNode finding : section.path("findings")) {
                findings.add(new Finding(Finding.Kind.valueOf(finding.path("kind").asText()),
                        Finding.Signal.valueOf(finding.path("signal").asText("NONE")), finding.path("text").asText(),
                        finding.path("source").asText("")));
            }
            sections.add(new ReportSection(section.path("title").asText(), findings));
        }
        return new Report(row.getString("id"), row.getInt("version"), ReportKind.valueOf(row.getString("kind")),
                row.getString("subject"), row.getString("hypothesis_id"), row.getString("title"), instant(row, "created_at"),
                row.getObject("period_from", LocalDate.class), row.getObject("period_to", LocalDate.class),
                instant(row, "data_as_of"), row.getString("method_id"), row.getString("method_version"), parameters, sources,
                basedOn, row.getString("summary"), sections);
    }

    private static String body(Report report) {
        ObjectNode body = JSON.createObjectNode();
        ObjectNode parameters = body.putObject("parameters");
        report.parameters().forEach(parameters::put);
        ArrayNode sources = body.putArray("sources");
        report.sources().forEach(sources::add);
        ArrayNode basedOn = body.putArray("basedOn");
        for (ReportRef ref : report.basedOn()) basedOn.addObject().put("id", ref.reportId()).put("version", ref.version());
        ArrayNode sections = body.putArray("sections");
        for (ReportSection section : report.sections()) {
            ObjectNode node = sections.addObject().put("title", section.title());
            ArrayNode findings = node.putArray("findings");
            for (Finding finding : section.findings()) {
                findings.addObject().put("kind", finding.kind().name()).put("signal", finding.signal().name())
                        .put("text", finding.text()).put("source", finding.source());
            }
        }
        return body.toString();
    }

    // ---- hypotheses ----

    @Override public synchronized Hypothesis save(Hypothesis draft) {
        try {
            connection.setAutoCommit(false);
            String id = draft.id();
            int version = 1;
            if (id.isEmpty()) {
                try (Statement statement = connection.createStatement();
                     ResultSet found = statement.executeQuery("SELECT COUNT(DISTINCT id) FROM hypothesis")) {
                    found.next();
                    int number = found.getInt(1) + 1;
                    while (!wordings("h-" + number).isEmpty()) number++;
                    id = "h-" + number;
                }
            } else {
                version = wordings(id).stream().mapToInt(Hypothesis::version).max().orElse(0) + 1;
            }
            Hypothesis stored = draft.numbered(id, version);
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO hypothesis (id, version, title, state, changed_at, body) VALUES (?, ?, ?, ?, ?, ?)")) {
                insert.setString(1, stored.id());
                insert.setInt(2, stored.version());
                insert.setString(3, cut(stored.title(), 400));
                insert.setString(4, stored.state().name());
                insert.setObject(5, stored.changedAt().atOffset(java.time.ZoneOffset.UTC));
                insert.setString(6, body(stored));
                insert.executeUpdate();
            }
            connection.commit();
            return stored;
        } catch (SQLException failure) {
            rollback();
            throw failed("Die Hypothese konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    @Override public synchronized List<Hypothesis> all() {
        return hypotheses("SELECT h.* FROM hypothesis h WHERE h.version = (SELECT MAX(o.version) FROM hypothesis o WHERE o.id = h.id) "
                + "ORDER BY h.changed_at DESC");
    }

    @Override public synchronized Optional<Hypothesis> find(String id) {
        return hypotheses("SELECT * FROM hypothesis WHERE id = ? ORDER BY version DESC LIMIT 1", id).stream().findFirst();
    }

    @Override public synchronized List<Hypothesis> wordings(String id) {
        return hypotheses("SELECT * FROM hypothesis WHERE id = ? ORDER BY version DESC", id);
    }

    private List<Hypothesis> hypotheses(String sql, Object... arguments) {
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            for (int index = 0; index < arguments.length; index++) select.setObject(index + 1, arguments[index]);
            List<Hypothesis> result = new ArrayList<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) {
                    JsonNode body = JSON.readTree(row.getString("body"));
                    List<Hypothesis.Security> securities = new ArrayList<>();
                    for (JsonNode node : body.path("instruments")) {
                        securities.add(new Hypothesis.Security(node.path("isin").asText(""), node.path("instrumentId").asText(""),
                                node.path("name").asText("")));
                    }
                    result.add(new Hypothesis(row.getString("id"), row.getInt("version"), row.getString("title"),
                            body.path("statement").asText(""), Hypothesis.Direction.valueOf(body.path("direction").asText("OPEN")),
                            texts(body.path("countries")), texts(body.path("sectors")), securities, body.path("horizon").asText(""),
                            texts(body.path("refutation")), Hypothesis.State.valueOf(row.getString("state")),
                            Hypothesis.Origin.valueOf(body.path("origin").asText("MANUAL")), instant(row, "changed_at")));
                }
            }
            return result;
        } catch (SQLException | IOException failure) {
            throw failed("Die Hypothesen konnten nicht gelesen werden", failure);
        }
    }

    private static List<String> texts(JsonNode array) {
        List<String> result = new ArrayList<>();
        array.forEach(node -> result.add(node.asText()));
        return result;
    }

    private static String body(Hypothesis hypothesis) {
        ObjectNode body = JSON.createObjectNode();
        body.put("statement", hypothesis.statement()).put("direction", hypothesis.direction().name())
                .put("horizon", hypothesis.horizon()).put("origin", hypothesis.origin().name());
        ArrayNode countries = body.putArray("countries");
        hypothesis.countries().forEach(countries::add);
        ArrayNode sectors = body.putArray("sectors");
        hypothesis.sectors().forEach(sectors::add);
        ArrayNode refutation = body.putArray("refutation");
        hypothesis.refutation().forEach(refutation::add);
        ArrayNode instruments = body.putArray("instruments");
        for (Hypothesis.Security security : hypothesis.instruments()) {
            instruments.addObject().put("isin", security.isin()).put("instrumentId", security.instrumentId()).put("name", security.name());
        }
        return body.toString();
    }

    // ---- observations ----

    @Override public synchronized void register(DataSource source) {
        try (PreparedStatement merge = connection.prepareStatement("MERGE INTO data_source KEY (id) VALUES (?, ?, ?, ?)")) {
            merge.setString(1, source.id());
            merge.setString(2, cut(source.label(), 200));
            merge.setString(3, cut(source.content(), 1000));
            merge.setString(4, cut(source.terms(), 1000));
            merge.executeUpdate();
        } catch (SQLException failure) {
            throw failed("Die Datenquelle konnte nicht eingetragen werden", failure);
        }
    }

    @Override public synchronized int record(List<Observation> observations) {
        if (observations.isEmpty()) return 0;
        int written = 0;
        try (PreparedStatement current = connection.prepareStatement("SELECT number_value, text_value FROM observation "
                + "WHERE source_id = ? AND subject = ? AND metric = ? AND observed_at = ? ORDER BY id DESC LIMIT 1");
             PreparedStatement insert = connection.prepareStatement("INSERT INTO observation (source_id, layer, subject, metric, "
                     + "number_value, text_value, unit, observed_at, published_at, imported_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            connection.setAutoCommit(false);
            for (Observation observation : observations) {
                current.setString(1, observation.sourceId());
                current.setString(2, observation.subject());
                current.setString(3, cut(observation.metric(), 300));
                current.setObject(4, observation.observedAt().atOffset(java.time.ZoneOffset.UTC));
                try (ResultSet row = current.executeQuery()) {
                    if (row.next()) {
                        java.math.BigDecimal number = row.getBigDecimal(1);
                        boolean same = (number == null ? observation.number() == null
                                : observation.number() != null && number.compareTo(observation.number()) == 0)
                                && row.getString(2).equals(cut(observation.text(), 4000));
                        if (same) continue;
                    }
                }
                insert.setString(1, observation.sourceId());
                insert.setString(2, observation.layer().name());
                insert.setString(3, observation.subject());
                insert.setString(4, cut(observation.metric(), 300));
                insert.setBigDecimal(5, observation.number());
                insert.setString(6, cut(observation.text(), 4000));
                insert.setString(7, cut(observation.unit(), 60));
                insert.setObject(8, observation.observedAt().atOffset(java.time.ZoneOffset.UTC));
                insert.setObject(9, observation.publishedAt() == null ? null : observation.publishedAt().atOffset(java.time.ZoneOffset.UTC));
                insert.setObject(10, observation.importedAt().atOffset(java.time.ZoneOffset.UTC));
                insert.executeUpdate();
                written++;
            }
            connection.commit();
            return written;
        } catch (SQLException failure) {
            rollback();
            throw failed("Die Werte konnten nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    @Override public synchronized List<Observation> read(String subject, String metric, Instant from, Instant to) {
        String sql = "SELECT o.* FROM observation o WHERE o.subject = ? AND o.metric = ? "
                + "AND o.id = (SELECT MAX(n.id) FROM observation n WHERE n.source_id = o.source_id AND n.subject = o.subject "
                + "AND n.metric = o.metric AND n.observed_at = o.observed_at) "
                + (from == null ? "" : "AND o.observed_at >= ? ") + (to == null ? "" : "AND o.observed_at <= ? ")
                + "ORDER BY o.observed_at";
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            int index = 1;
            select.setString(index++, subject);
            select.setString(index++, metric);
            if (from != null) select.setObject(index++, from.atOffset(java.time.ZoneOffset.UTC));
            if (to != null) select.setObject(index, to.atOffset(java.time.ZoneOffset.UTC));
            List<Observation> result = new ArrayList<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) {
                    result.add(new Observation(row.getString("source_id"), Observation.Layer.valueOf(row.getString("layer")),
                            row.getString("subject"), row.getString("metric"), row.getBigDecimal("number_value"),
                            row.getString("text_value"), row.getString("unit"), instant(row, "observed_at"),
                            instant(row, "published_at"), instant(row, "imported_at")));
                }
            }
            return result;
        } catch (SQLException failure) {
            throw failed("Die Werte konnten nicht gelesen werden", failure);
        }
    }

    @Override public synchronized List<DataSource> sources() {
        try (Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("SELECT s.id, s.label, s.content, s.terms, COUNT(o.id), MAX(o.imported_at) "
                     + "FROM data_source s LEFT JOIN observation o ON o.source_id = s.id GROUP BY s.id, s.label, s.content, s.terms ORDER BY s.label")) {
            List<DataSource> result = new ArrayList<>();
            while (row.next()) {
                java.time.OffsetDateTime last = row.getObject(6, java.time.OffsetDateTime.class);
                result.add(new DataSource(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getLong(5),
                        last == null ? null : last.toInstant()));
            }
            return result;
        } catch (SQLException failure) {
            throw failed("Der Quellenkatalog konnte nicht gelesen werden", failure);
        }
    }

    // ---- country links ----

    @Override public synchronized void save(CountryLink link) {
        try {
            connection.setAutoCommit(false);
            retireRows(link.subject(), link.country(), link.kind(), link.recordedAt());
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO country_link (subject, country, kind, "
                    + "share_percent, note, source, origin, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                insert.setString(1, link.subject());
                insert.setString(2, link.country());
                insert.setString(3, link.kind().name());
                insert.setBigDecimal(4, link.sharePercent());
                insert.setString(5, cut(link.note(), 1000));
                insert.setString(6, cut(link.source(), 1000));
                insert.setString(7, link.origin().name());
                insert.setObject(8, link.recordedAt().atOffset(java.time.ZoneOffset.UTC));
                insert.executeUpdate();
            }
            connection.commit();
        } catch (SQLException failure) {
            rollback();
            throw failed("Der Länderbezug konnte nicht gespeichert werden", failure);
        } finally {
            autoCommit();
        }
    }

    @Override public synchronized void retire(String subject, String country, CountryLink.Kind kind, Instant at) {
        try {
            retireRows(subject, country, kind, at);
        } catch (SQLException failure) {
            throw failed("Der Länderbezug konnte nicht zurückgezogen werden", failure);
        }
    }

    private void retireRows(String subject, String country, CountryLink.Kind kind, Instant at) throws SQLException {
        try (PreparedStatement retire = connection.prepareStatement("UPDATE country_link SET retired_at = ? "
                + "WHERE subject = ? AND country = ? AND kind = ? AND retired_at IS NULL")) {
            retire.setObject(1, at.atOffset(java.time.ZoneOffset.UTC));
            retire.setString(2, subject);
            retire.setString(3, country);
            retire.setString(4, kind.name());
            retire.executeUpdate();
        }
    }

    @Override public synchronized Instant changed(String subject) {
        try (PreparedStatement select = connection.prepareStatement("SELECT MAX(recorded_at), MAX(retired_at) FROM country_link WHERE subject = ?")) {
            select.setString(1, subject);
            try (ResultSet row = select.executeQuery()) {
                row.next();
                java.time.OffsetDateTime recorded = row.getObject(1, java.time.OffsetDateTime.class);
                java.time.OffsetDateTime retired = row.getObject(2, java.time.OffsetDateTime.class);
                if (recorded == null) return null;
                return retired != null && retired.isAfter(recorded) ? retired.toInstant() : recorded.toInstant();
            }
        } catch (SQLException failure) {
            throw failed("Die Länderbezüge konnten nicht gelesen werden", failure);
        }
    }

    @Override public synchronized List<CountryLink> of(String subject) {
        return links("SELECT * FROM country_link WHERE subject = ? AND retired_at IS NULL ORDER BY id", subject);
    }

    @Override public synchronized List<CountryLink> to(String country) {
        return links("SELECT * FROM country_link WHERE country = ? AND retired_at IS NULL ORDER BY id", country);
    }

    private List<CountryLink> links(String sql, String argument) {
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            select.setString(1, argument);
            List<CountryLink> result = new ArrayList<>();
            try (ResultSet row = select.executeQuery()) {
                while (row.next()) {
                    result.add(new CountryLink(row.getString("subject"), row.getString("country"),
                            CountryLink.Kind.valueOf(row.getString("kind")), row.getBigDecimal("share_percent"), row.getString("note"),
                            row.getString("source"), CountryLink.Origin.valueOf(row.getString("origin")), instant(row, "recorded_at")));
                }
            }
            return result;
        } catch (SQLException failure) {
            throw failed("Die Länderbezüge konnten nicht gelesen werden", failure);
        }
    }

    // ---- helpers ----

    private static Instant instant(ResultSet row, String column) throws SQLException {
        java.time.OffsetDateTime value = row.getObject(column, java.time.OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }

    private void rollback() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // the original failure is the one to report
        }
    }

    private void autoCommit() {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            // the next statement reports a broken connection
        }
    }

    private static IllegalStateException failed(String what, Exception failure) {
        return new IllegalStateException(what + ": " + failure.getMessage(), failure);
    }

    // ---- a copy while it is open ----

    @Override public synchronized void copyTo(Path target) throws IOException {
        Path packed = Files.createTempFile("aitrader-", ".zip");
        try (Statement statement = connection.createStatement()) {
            // The database's own way to a complete copy while it is in use: its file, packed.
            statement.execute("BACKUP TO '" + packed.toAbsolutePath().toString().replace("'", "''") + "'");
            try (ZipInputStream files = new ZipInputStream(Files.newInputStream(packed))) {
                for (ZipEntry entry = files.getNextEntry(); entry != null; entry = files.getNextEntry()) {
                    if (!entry.getName().endsWith(FILE)) continue;
                    Files.copy(files, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
            throw new IOException("The copy holds no " + FILE + ".");
        } catch (SQLException failure) {
            throw new IOException("Der Analysespeicher lässt sich nicht kopieren.", failure);
        } finally {
            Files.deleteIfExists(packed);
        }
    }

    /** Rows are only added, apart from links that are marked as retired, so counting them tells every change. */
    @Override public synchronized String fingerprint() throws IOException {
        try (Statement statement = connection.createStatement();
             ResultSet counted = statement.executeQuery("SELECT (SELECT COUNT(*) FROM report), (SELECT COUNT(*) FROM hypothesis), "
                     + "(SELECT COUNT(*) FROM observation), (SELECT COUNT(*) FROM country_link), "
                     + "(SELECT COUNT(*) FROM country_link WHERE retired_at IS NOT NULL)")) {
            counted.next();
            return "analysis/" + SCHEMA + ":" + counted.getLong(1) + ":" + counted.getLong(2) + ":" + counted.getLong(3) + ":"
                    + counted.getLong(4) + ":" + counted.getLong(5);
        } catch (SQLException failure) {
            throw new IOException("Der Analysespeicher lässt sich nicht lesen.", failure);
        }
    }

    @Override public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // closing the application must not fail on the store
        }
    }
}
