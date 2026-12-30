package demo.ui.fx.ui;

import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How wide a text is drawn, without laying a control out. The results are kept: the figures of a table repeat their
 * shapes, and as all digits are equally wide, "98,31" and "97,85" are one entry. FX thread only.
 */
public final class TextWidths {
    private static final int KEPT = 3000;
    private static final Map<Font, Map<String, Double>> KNOWN = new HashMap<>();
    private static final Text RULER = new Text();

    private TextWidths() {
    }

    public static double of(String text, Font font) {
        if (text == null || text.isEmpty()) return 0;
        String shape = shape(text);
        Map<String, Double> known = KNOWN.computeIfAbsent(font, unused -> new LinkedHashMap<>(256, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Double> eldest) {
                return size() > KEPT;
            }
        });
        Double width = known.get(shape);
        if (width == null) {
            RULER.setFont(font);
            RULER.setText(shape);
            width = Math.ceil(RULER.getLayoutBounds().getWidth());
            known.put(shape, width);
        }
        return width;
    }

    private static String shape(String text) {
        char[] letters = null;
        for (int k = 0; k < text.length(); k++) {
            char letter = text.charAt(k);
            if (letter > '0' && letter <= '9') {
                if (letters == null) letters = text.toCharArray();
                letters[k] = '0';
            }
        }
        return letters == null ? text : new String(letters);
    }
}
