package app.onlyfy;

/** How many songs a list shows in the car, and how many are read at once. */
final class CatalogPagination {
    static final int DEFAULT_BATCH = 50;
    /** The most songs the page reads for one request. */
    static final int MAX_BATCH = 200;
    // A playlist or album can show this many songs at a time, between Previous songs
    // and Next songs. The person chooses the size.
    static final int MIN_PAGE = 10, MAX_PAGE = 100, PAGE_STEP = 5;
    /** Stands for the whole list; far above any list, but safe to add to an index. */
    static final int WHOLE_LIST = 1_000_000;
    /** The car's letters only know the songs of the open page, so lists start whole. */
    static final int DEFAULT_PAGE = WHOLE_LIST;

    private CatalogPagination() {}

    /** A size this app offers: 10 to 100 in steps of 5, or the whole list. */
    static int pageSize(int wanted) {
        if (wanted >= WHOLE_LIST) return WHOLE_LIST;
        int size = Math.max(MIN_PAGE, Math.min(MAX_PAGE, wanted));
        return MIN_PAGE + Math.round((size - MIN_PAGE) / (float) PAGE_STEP) * PAGE_STEP;
    }

    /** Positions on the size slider: every step, then the whole list. */
    static final int LAST_POSITION = (MAX_PAGE - MIN_PAGE) / PAGE_STEP + 1;

    static int sizeAt(int position) {
        return position >= LAST_POSITION ? WHOLE_LIST : pageSize(MIN_PAGE + position * PAGE_STEP);
    }

    static int positionOf(int size) {
        return size >= WHOLE_LIST ? LAST_POSITION : (pageSize(size) - MIN_PAGE) / PAGE_STEP;
    }
}
