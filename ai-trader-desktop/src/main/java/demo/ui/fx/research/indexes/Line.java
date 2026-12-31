package demo.ui.fx.research.indexes;

/** A line of the index list. */
sealed interface Line {
    /** Above the indexes of a country or a line of business. */
    record Heading(String name) implements Line {
    }

    /** @param name what the index is called there; below "Branchen USA" it need not say its country again */
    record Entry(IndexRow index, String name) implements Line {
    }

    /** Brings the indexes of a heading that are not shown at first, or takes them away again. */
    record More(String heading, int count, boolean open) implements Line {
    }
}
