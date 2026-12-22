package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.Finding;

import java.util.List;

/**
 * What a file would import, shown before anything is stored. Nothing is uploaded anywhere.
 *
 * @param columns        column headings the reader found, in file order
 * @param rows           rows the reader understood
 * @param alreadyImported rows of this file that the store already holds
 * @param problems       missing or unknown columns, unreadable lines, ambiguous signs; a blocking
 *                       finding means the file must not be committed
 */
public record ImportPreview(ImportSource source, List<String> columns, List<ImportedTrade> rows, int skippedLines,
                            int alreadyImported, List<Finding> problems) {
    public ImportPreview {
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null ? List.of() : List.copyOf(rows);
        problems = problems == null ? List.of() : List.copyOf(problems);
    }

    public boolean committable() {
        return !Finding.anyBlocks(problems);
    }
}
