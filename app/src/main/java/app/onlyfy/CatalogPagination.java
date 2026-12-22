package app.onlyfy;

/** Android Auto reports the end of the visible range as an exclusive index. */
final class CatalogPagination {
    static final int DETAIL_TRACK_LIMIT = 50;
    // Play, Shuffle, Previous songs, and Next songs each need a row.
    static final int DETAIL_ROW_LIMIT = DETAIL_TRACK_LIMIT + 4;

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

    record Window(int tracks, boolean hasNextPage, boolean canRetry) {}

    static int nextDetailTracks(int hostLimit, boolean playableList) {
        int previous = hostLimit > 1 ? 1 : 0;
        int playback = playableList && hostLimit >= 4 ? 2 : 0;
        return window(Integer.MAX_VALUE, hostLimit - previous - playback, true, false, true).tracks();
    }

    static boolean canOpenPage(int buffered, int capacity, boolean hasCursor) {
        return buffered > 0 && (buffered >= capacity || !hasCursor);
    }

    /** A page still missing tracks that Spotify can supply is not ready to show. */
    static boolean needsMoreTracks(int buffered, int capacity, boolean hasCursor) {
        return hasCursor && buffered < capacity;
    }

    static Window window(int available, int rowBudget, boolean hasCursor, boolean failed, boolean detail) {
        int tracks = visibleTracks(available, rowBudget, hasCursor);
        if (detail) {
            int trackBudget = hasCursor && rowBudget > 1 ? rowBudget - 1 : rowBudget;
            tracks = Math.min(tracks, Math.min(DETAIL_TRACK_LIMIT, trackBudget));
        }
        boolean hasNextPage = available > tracks || hasCursor && (detail || available >= rowBudget);
        return new Window(tracks, hasNextPage, !hasNextPage && hasCursor && failed && tracks < rowBudget);
    }

    static boolean shouldPrefetch(int last, int controls, int visible, int buffered, boolean hasCursor) {
        int lead = Math.min(10, Math.max(1, visible / 4));
        return hasCursor && visible > 0 && buffered < lead && last >= controls + visible - lead + buffered;
    }
}
