package app.onlyfy;

/** Android Auto reports the end of the visible range as an exclusive index. */
final class CatalogPagination {
    private CatalogPagination() {}

    static final class ScrollActivity {
        private static final long QUIET_MS = 250;
        private int first = -1, last = -1;
        private long quietAt;

        void observe(int first, int last, long now) {
            if (this.first == first && this.last == last) return;
            this.first = first;
            this.last = last;
            quietAt = now + QUIET_MS;
        }

        long remaining(long now) {
            return Math.max(0, quietAt - now);
        }

        void reset() {
            first = last = -1;
            quietAt = 0;
        }
    }

    static int visibleTracks(int available, int rowBudget, boolean hasCursor) {
        boolean needsNextPage = available > rowBudget || (hasCursor && available == rowBudget);
        return Math.min(available, needsNextPage && rowBudget > 1 ? rowBudget - 1 : rowBudget);
    }

    static boolean shouldPrefetch(int last, int controls, int visible, int buffered, boolean hasCursor) {
        int lead = Math.min(10, Math.max(1, visible / 4));
        return hasCursor && visible > 0 && buffered < lead && last >= controls + visible - lead + buffered;
    }
}
