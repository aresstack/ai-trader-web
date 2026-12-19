package com.aresstack.aitrader.adapter.comdirect.informer;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Developer probe: print the markup around sorting, paging and the criteria line of a result page. */
@EnabledIfEnvironmentVariable(named = "AITRADER_LIVE_PROBE", matches = "1")
class InformerProbeTest {
    @Test void printResultPageStructure() {
        try (BrowserBridge browser = new PlaywrightBrowserBridge()) {
            browser.navigate("https://www.comdirect.de/inf/optionsscheine/selector/trefferliste.html?FORM_NAME=DerivativesSelectorOptionsscheineForm"
                    + "&PRESELECTION=CALL&UNDERLYING_TYPE=VORDEFINIERT&PREDEFINED_UNDERLYING=DAX&ID_GROUP_ISSUER=53881&GEARING_COMPARATOR=gt&GEARING_VALUE=10");
            Document document = Jsoup.parse(browser.content(), browser.currentUrl());
            Element table = document.selectFirst("table:has(input[name=SELECTED_VALUE])");
            System.out.println("=== THEAD ===");
            System.out.println(table.selectFirst("thead").outerHtml().replaceAll("\\s+", " ").substring(0, Math.min(6000, table.selectFirst("thead").outerHtml().replaceAll("\\s+", " ").length())));
            System.out.println("=== SORT LINKS anywhere ===");
            document.select("a[href*=SORT=]").stream().limit(12).forEach(link -> System.out.println(link.text() + " -> " + link.attr("href")));
            document.select("[name=SORT], select[name*=SORT], option[value*=SORT]").stream().limit(5).forEach(e -> System.out.println("SORT control: " + e.outerHtml().replaceAll("\\s+", " ").substring(0, Math.min(800, e.outerHtml().replaceAll("\\s+", " ").length()))));
            System.out.println("=== PAGINATION ===");
            Element pagination = document.selectFirst(".pagination");
            if (pagination != null) System.out.println(pagination.outerHtml().replaceAll("\\s+", " ").substring(0, Math.min(3000, pagination.outerHtml().replaceAll("\\s+", " ").length())));
            System.out.println("=== TREFFER CONTEXT ===");
            for (Element element : document.getElementsContainingOwnText("Treffer")) {
                Element parent = element.parent();
                System.out.println("elem <" + element.tagName() + " class=" + element.className() + "> own='" + element.ownText() + "'");
                if (parent != null) System.out.println("parent <" + parent.tagName() + " class=" + parent.className() + "> text='" + parent.text().substring(0, Math.min(400, parent.text().length())) + "'");
                if (parent != null && parent.parent() != null) System.out.println("grand <" + parent.parent().tagName() + " class=" + parent.parent().className() + "> text='" + parent.parent().text().substring(0, Math.min(500, parent.parent().text().length())) + "'");
            }
            System.out.println("=== FORM LABEL SAMPLE (finder page) ===");
            browser.navigate("https://www.comdirect.de/inf/zertifikate/finder/hebel.html");
            Document form = Jsoup.parse(browser.content(), browser.currentUrl());
            for (String id : new String[] {"aktion", "bull", "knock_out_von", "restlaufzeit_von", "gearingAsk-input-0", "volltextsuche", "emittent-0"}) {
                Element control = form.getElementById(id);
                if (control == null) {
                    System.out.println("#" + id + " missing");
                    continue;
                }
                Element label = form.selectFirst("label[for=" + id + "]");
                System.out.println("#" + id + " label[for]=" + (label == null ? "none" : label.outerHtml().replaceAll("\\s+", " ").substring(0, Math.min(400, label.outerHtml().replaceAll("\\s+", " ").length()))));
                Element row = control.parent();
                for (int i = 0; i < 3 && row != null; i++) row = row.parent();
                if (row != null) System.out.println("   row(3 up) <" + row.tagName() + " class=" + row.className() + "> text='" + row.text().substring(0, Math.min(200, row.text().length())) + "'");
            }
            Element toggle = form.getElementById("toggle1");
            System.out.println("toggle1: " + (toggle == null ? "none" : toggle.outerHtml().replaceAll("\\s+", " ").substring(0, Math.min(500, toggle.outerHtml().replaceAll("\\s+", " ").length()))));
            Element gearing = form.getElementById("gearingAsk-input-0");
            Element cursor = gearing;
            for (int i = 0; i < 8 && cursor != null; i++) {
                System.out.println("ancestor " + i + ": <" + cursor.tagName() + " id=" + cursor.id() + " class=" + cursor.className() + " style=" + cursor.attr("style") + ">");
                cursor = cursor.parent();
            }
        }
    }
}
