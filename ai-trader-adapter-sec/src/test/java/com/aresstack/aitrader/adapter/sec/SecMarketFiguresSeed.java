package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Not a test: writes the figures the application is shipped with. Run it by hand from the project folder when they have
 * become old; the running application reads the companies that have reported since anyway. Takes about ten minutes.
 */
public final class SecMarketFiguresSeed {
    private SecMarketFiguresSeed() {
    }

    public static void main(String[] arguments) throws IOException {
        Path target = Path.of(arguments.length > 0 ? arguments[0]
                : "ai-trader-adapter-sec/src/main/resources/com/aresstack/aitrader/adapter/sec/us-figures.tsv");
        List<String> isins = StockSectors.shipped().stream().filter(share -> !share.symbol().isEmpty()).map(StockSectors.Classified::isin).sorted().toList();
        Map<String, StockFigures> figures = new TreeMap<>();
        new SecMarketFigures(new SecHttp(() -> ""), Clock.systemUTC()).load(isins, Map.of(), one -> figures.put(one.isin(), one));
        Files.write(target, lines(figures), StandardCharsets.UTF_8);
        System.out.println(figures.size() + " of " + isins.size() + " shares -> " + target);
        isins.stream().filter(isin -> !figures.containsKey(isin)).forEach(isin -> System.out.println("missing " + isin));
    }

    static List<String> lines(Map<String, StockFigures> figures) {
        List<String> lines = new ArrayList<>();
        lines.add("# Figures of the US shares in the markets the application offers, from the companies' reports to the SEC (public).");
        lines.add("# Written by SecMarketFiguresSeed on " + LocalDate.now(Clock.systemUTC()) + "; read by SecMarketFigures until the current ones are loaded.");
        lines.add(SecFigureRows.HEADER);
        figures.values().forEach(line -> lines.add(SecFigureRows.write(line)));
        return lines;
    }
}
