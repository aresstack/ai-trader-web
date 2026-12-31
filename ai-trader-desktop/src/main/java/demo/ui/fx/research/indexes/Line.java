package demo.ui.fx.research.indexes;

/** A line of one of the lists of indexes. */
sealed interface Line {
    /** Above the indexes of a country, or above the lines of business of a place. */
    record Heading(String name) implements Line {
    }

    /**
     * An index.
     *
     * @param name what it is called there; below "Branchen USA" it need not say its country again
     */
    record Entry(IndexRow index, String name) implements Line {
    }

    /**
     * A line of business; the indexes that stand for it are the entries below it.
     *
     * @param told what it is measured by, in a few words
     * @param open whether its indexes are shown
     */
    record Business(BranchRow branch, String told, boolean open) implements Line {
    }

    /** Brings what a heading does not show at first, or takes it away again. */
    record More(String heading, int count, boolean open) implements Line {
    }

    /** What stands there with a price; null for a heading and for "9 weitere". */
    default Quoted row() {
        return switch (this) {
            case Entry entry -> entry.index();
            case Business business -> business.branch();
            case Heading heading -> null;
            case More more -> null;
        };
    }
}
