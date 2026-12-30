package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.replay.InventedCourses;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** The invented companies that come with the program, {@code school/replay/verlaeufe.json}. */
final class ReplayCast {
    private static final String FILE = "/school/replay/verlaeufe.json";

    private ReplayCast() {
    }

    static InventedCourses.Cast bundled() {
        try (InputStream in = ReplayCast.class.getResourceAsStream(FILE)) {
            JsonNode root = VersionedJsonFile.mapper().readTree(in);
            List<InventedCourses.Share> shares = new ArrayList<>();
            for (JsonNode share : root.required("shares")) {
                shares.add(new InventedCourses.Share(share.required("id").asText(), share.required("name").asText(), texts(share, "good"), texts(share, "bad")));
            }
            return new InventedCourses.Cast(root.required("seed").asLong(), LocalDate.parse(root.required("first").asText()), root.required("days").asInt(), shares,
                    texts(root, "goodFigures"), texts(root, "badFigures"), texts(root, "marketFalls"));
        } catch (IOException | RuntimeException unreadable) {
            throw new IllegalStateException(FILE + " kann nicht gelesen werden.", unreadable);
        }
    }

    private static List<String> texts(JsonNode node, String field) {
        List<String> texts = new ArrayList<>();
        node.required(field).forEach(text -> texts.add(text.asText()));
        return texts;
    }
}
