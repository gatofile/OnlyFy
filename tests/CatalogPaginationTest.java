package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for (int total : new int[]{300, 301, 420, 1000}) {
            for (int hostLimit : new int[]{1, 2, 3, 4, 10, 30, 50, 100, 103, 104, 300, 1000})
                verifyPlaylist(total, hostLimit);
        }
        var firstPage = CatalogPagination.window(50, 52, true, false, true);
        var laterPage = CatalogPagination.window(50, 51, true, false, true);
        if (firstPage.tracks() != 50 || !firstPage.equals(laterPage))
            throw new AssertionError("Previous songs displaced a song on a full-size page");
        if (!CatalogPagination.window(25, 51, true, false, true).hasNextPage())
            throw new AssertionError("A partial page needs a Next songs button without prefetch");
        int nextCapacity = CatalogPagination.nextDetailTracks(54, true);
        if (nextCapacity != 50 || CatalogPagination.canOpenPage(25, nextCapacity, true)
                || !CatalogPagination.canOpenPage(50, nextCapacity, true)
                || !CatalogPagination.canOpenPage(20, nextCapacity, false)
                || CatalogPagination.canOpenPage(0, nextCapacity, false))
            throw new AssertionError("Next songs must await a full page unless the playlist ends");
        if (CatalogPagination.nextDetailTracks(30, true) != 26)
            throw new AssertionError("Page readiness did not account for the car's row limit");
        if (!CatalogPagination.needsMoreTracks(12, 50, true) || CatalogPagination.needsMoreTracks(50, 50, true)
                || CatalogPagination.needsMoreTracks(12, 50, false))
            throw new AssertionError("The first page must fill up unless the playlist ends");
        if (CatalogPagination.shouldPrefetch(41, 2, 50, 0, true))
            throw new AssertionError("Fetched more than ten rows before the end");
        if (!CatalogPagination.shouldPrefetch(42, 2, 50, 0, true))
            throw new AssertionError("Did not prefetch ahead of the end");
        if (CatalogPagination.shouldPrefetch(52, 2, 50, 50, true))
            throw new AssertionError("Prefetched despite having another batch cached");
        CatalogPagination.ScrollActivity scroll = new CatalogPagination.ScrollActivity();
        for (int first = 0; first <= 45; first += 5) {
            long now = first * 15L;
            scroll.observe(first, first + 5, now);
            if (scroll.remaining(now + 75) == 0)
                throw new AssertionError("A refresh could redraw rows mid-fling");
        }
        scroll.observe(45, 50, 900);
        if (scroll.remaining(925) != 0)
            throw new AssertionError("An unchanged range delayed the settled refresh");
        scroll.observe(39, 44, 950);
        if (scroll.remaining(1000) == 0)
            throw new AssertionError("A reverse fling was treated as idle");
        scroll.reset();
        if (scroll.remaining(1000) != 0)
            throw new AssertionError("A new page inherited the previous scroll delay");
        System.out.println("PASS: up to 1000 ordered tracks and no more than 50 retained at each page boundary");
        System.out.println("PASS: refresh waits through rapid scroll and resumes after the range settles");
    }

    private static void verifyPlaylist(int total, int hostLimit) {
        int detailLimit = Math.min(hostLimit, CatalogPagination.DETAIL_ROW_LIMIT);
        int start = 0, loaded = 50;
        boolean[] seen = new boolean[total];
        while (start < total) {
            boolean previous = start > 0 && detailLimit >= 2;
            int controls = (detailLimit >= (previous ? 4 : 3) ? 2 : 0) + (previous ? 1 : 0);
            int budget = detailLimit - controls;
            var window = CatalogPagination.window(loaded - start, budget, loaded < total, false, true);
            int shown = window.tracks();
            int footer = window.hasNextPage() && budget > 1 ? 1 : 0;
            if (shown < 1 || shown > 50 || loaded - start > 50 || shown + controls + footer > detailLimit)
                throw new AssertionError("Invalid number of rows for host limit " + hostLimit);
            if (!window.hasNextPage() && start + shown != total)
                throw new AssertionError("Continuation unavailable before last song");
            for (int i = start; i < start + shown; i++) {
                if (seen[i]) throw new AssertionError("Track already visited");
                seen[i] = true;
            }
            start += shown;
            if (window.hasNextPage()) {
                int capacity = CatalogPagination.nextDetailTracks(detailLimit, true);
                loaded = Math.min(total, Math.max(loaded, start + capacity));
            }
        }
        for (boolean visited : seen) if (!visited) throw new AssertionError("Missing track");
    }
}

