package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for (int total : new int[]{300, 301, 420, 1000}) {
            for (int hostLimit : new int[]{1, 2, 3, 10, 30, 50, 53, 100, 300, 1000})
                verifyPlaylist(total, hostLimit);
        }
        var firstPage = CatalogPagination.window(50, 51, true, false, true);
        if (!firstPage.equals(CatalogPagination.window(100, 51, true, false, true)))
            throw new AssertionError("Prefetch changed an already full playlist page");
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
        System.out.println("PASS: 300–1000 ordered tracks and stable prefetch with host limits up to 1000");
        System.out.println("PASS: refresh waits through rapid scroll and resumes after the range settles");
    }

    private static void verifyPlaylist(int total, int hostLimit) {
        int detailLimit = Math.min(hostLimit, CatalogPagination.DETAIL_ROW_LIMIT);
        int controls = detailLimit >= 3 ? 2 : 0;
        int budget = detailLimit - controls;
        int start = 0, loaded = 50;
        boolean[] seen = new boolean[total];
        while (start < total) {
            var window = CatalogPagination.window(loaded - start, budget, loaded < total, false, true);
            int shown = window.tracks();
            int footer = window.hasNextPage() && budget > 1 ? 1 : 0;
            if (shown < 1 || shown > 50 || shown + controls + footer > detailLimit)
                throw new AssertionError("Invalid number of rows for host limit " + hostLimit);

            if (CatalogPagination.shouldPrefetch(shown + controls, controls, shown, loaded - start - shown, loaded < total)) {
                loaded = Math.min(total, loaded + 50);
                var withPrefetch = CatalogPagination.window(loaded - start, budget, loaded < total, false, true);
                if (withPrefetch.tracks() < shown) throw new AssertionError("Prefetch removed visible songs");
                if (!window.hasNextPage() && shown < budget) continue;
            }
            if (!window.hasNextPage() && start + shown != total)
                throw new AssertionError("Continuation unavailable before last song");
            for (int i = start; i < start + shown; i++) {
                if (seen[i]) throw new AssertionError("Track already visited");
                seen[i] = true;
            }
            start += shown;
        }
        for (boolean visited : seen) if (!visited) throw new AssertionError("Missing track");
    }
}

