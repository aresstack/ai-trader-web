package com.aresstack.aitrader.adapter.comdirect.informer;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Looks for the words with which a page defines when a forecast counts as come true. They may stand in the text, in a
 * hidden hint or in an attribute of an icon. Sentences that only say that forecasts are no promise do not count, and
 * without a definition there is none: the program must not make one up.
 */
final class Explanation {
    private static final int LONGEST = 600;
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern COUNTED = Pattern.compile("eingetroffen|eintreff|eintritt|eingetreten|trefferquote", FLAGS);
    private static final Pattern FORECAST = Pattern.compile("prognos|kursziel|einschätzung|empfehlung|analyse", FLAGS);
    private static final Pattern DEFINES = Pattern.compile("\\b(?:gilt|gelten|gewertet|wertet|gezählt|zählt|zählen|berechnet|ermittelt|anteil|innerhalb|erreicht|wenn|sobald|falls|bezeichnet|bedeutet"
            + "|verhältnis|misst|gibt an)\\b", FLAGS);
    private static final Pattern DISCLAIMS = Pattern.compile("garantie|gewähr|haft(?:ung|et)|verlässlich|zuverlässig|zukünftige wertentwicklung|risik", FLAGS);

    private Explanation() {
    }

    /** @param report text of the page that is about the share and explains nothing */
    static String of(InformerPage page, String report) {
        for (String text : candidates(page.document())) {
            List<String> sentences = List.of(text.split("(?<=[.!?])\\s+(?=\\p{Lu})"));
            List<String> found = new ArrayList<>();
            for (String sentence : sentences) {
                boolean continues = !found.isEmpty() && FORECAST.matcher(sentence).find() && DEFINES.matcher(sentence).find();
                boolean defines = COUNTED.matcher(sentence).find() && FORECAST.matcher(sentence).find() && DEFINES.matcher(sentence).find();
                if ((defines || continues) && !DISCLAIMS.matcher(sentence).find() && sentence.split("\\s+").length >= 6 && !report.contains(sentence)
                        && !page.customer().personal(sentence)) {
                    found.add(sentence);
                } else if (!found.isEmpty()) {
                    break;
                }
            }
            String words = String.join(" ", found);
            if (!words.isEmpty()) return words.length() > LONGEST ? words.substring(0, LONGEST).strip() + " …" : words;
        }
        return "";
    }

    /** Every piece of the page that speaks of forecasts come true, the shortest around the words first. */
    private static Set<String> candidates(Document document) {
        Set<String> texts = new LinkedHashSet<>();
        for (Element element : document.getAllElements()) {
            for (Attribute attribute : element.attributes()) {
                String value = attribute.getValue();
                if (value.length() < 40 || !COUNTED.matcher(value).find()) continue;
                texts.add(clean(Jsoup.parse(value).text()));
            }
            if (element.tagName().matches("script|style|html|body|head") || !COUNTED.matcher(element.ownText()).find()) continue;
            // A word in between may be a link or bold; the paragraph holds the whole sentence.
            Element block = element;
            while (block.parent() != null && !InformerPage.BLOCKS.contains(block.tagName()) && !block.tagName().matches("td|th|body")) block = block.parent();
            texts.add(clean(block.text()));
        }
        return texts;
    }

    private static String clean(String text) {
        return text.replace("\u00ad", "").replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }
}
