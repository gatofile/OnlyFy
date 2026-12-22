package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for (int total : new int[]{300, 301, 420, 1000}) {
            for (int hostLimit : new int[]{1, 2, 3, 4, 10, 30, 50, 100, 103, 104, 300, 1000})
                verifyPlaylist(total, hostLimit);
        }
        var whole = CatalogPagination.window(420, Integer.MAX_VALUE - 2, false, false);
        if (whole.tracks() != 420 || whole.hasNextPage() || whole.canRetry())
            throw new AssertionError("A loaded playlist must be one list without Next songs");
        var partial = CatalogPagination.window(200, Integer.MAX_VALUE - 2, true, true);
        if (partial.tracks() != 200 || partial.hasNextPage() || !partial.canRetry())
            throw new AssertionError("A playlist that stopped loading must offer Retry loading");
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
        if (scroll.remaining(1200) != 0 || scroll.remaining(1200, CatalogPagination.ScrollActivity.COSMETIC_QUIET_MS) == 0)
            throw new AssertionError("A cover change redrew the list right after scrolling");
        scroll.reset();
        if (scroll.remaining(1000) != 0)
            throw new AssertionError("A new page inherited the previous scroll delay");
        System.out.println("PASS: up to 1000 ordered tracks in one list, or split only by the car's row limit");
        System.out.println("PASS: refresh waits through rapid scroll and resumes after the range settles");
    }

    private static void verifyPlaylist(int total, int hostLimit) {
        int start = 0;
        boolean[] seen = new boolean[total];
        while (start < total) {
            int controls = (hostLimit >= (start > 0 ? 4 : 3) ? 2 : 0) + (start > 0 && hostLimit >= 2 ? 1 : 0);
            int budget = hostLimit - controls;
            var window = CatalogPagination.window(total - start, budget, false, false);
            int shown = window.tracks();
            int footer = window.hasNextPage() && budget > 1 ? 1 : 0;
            if (shown < 1 || shown + controls + footer > hostLimit)
                throw new AssertionError("Invalid number of rows for host limit " + hostLimit);
            if (window.hasNextPage() != (start + shown < total))
                throw new AssertionError("Wrong continuation for host limit " + hostLimit);
            if (total + 2 <= hostLimit && shown != total)
                throw new AssertionError("The list was split although the car allows all of it");
            for (int i = start; i < start + shown; i++) {
                if (seen[i]) throw new AssertionError("Track already visited");
                seen[i] = true;
            }
            start += shown;
        }
        for (boolean visited : seen) if (!visited) throw new AssertionError("Missing track");
    }
}
