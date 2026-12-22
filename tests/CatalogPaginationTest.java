package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        int total = 420;
        for (int hostLimit = 1; hostLimit <= 100; hostLimit++) {
            int controls = hostLimit >= 3 ? 2 : 0;
            int budget = hostLimit - controls;
            int start = 0, loaded = 50;
            while (start < total) {
                int available = loaded - start;
                boolean hasCursor = loaded < total;
                int shown = CatalogPagination.visibleTracks(available, budget, hasCursor);
                boolean nextPage = available > shown || hasCursor && available >= budget;
                int footer = nextPage && budget > 1 ? 1 : 0;
                if (shown <= 0 || shown + controls + footer > hostLimit)
                    throw new AssertionError("Invalid number of rows for host limit " + hostLimit);

                if (CatalogPagination.shouldPrefetch(shown + controls, controls, shown, available - shown, hasCursor)) {
                    loaded = Math.min(total, loaded + 50);
                    int afterFetch = CatalogPagination.visibleTracks(loaded - start, budget, loaded < total);
                    if (afterFetch < shown) throw new AssertionError("Prefetch removed visible songs");
                }
                if (nextPage || loaded == total) start += shown;
            }
            if (start != total) throw new AssertionError("Missing tracks for host limit " + hostLimit);
        }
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
        System.out.println("PASS: 420 ordered tracks, early prefetch and valid page sizes at host limits 1–100");
        System.out.println("PASS: refresh waits through rapid scroll and resumes after the range settles");
    }
}

