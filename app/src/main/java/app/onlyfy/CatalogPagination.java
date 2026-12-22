package app.onlyfy;

/** Android Auto reports the end of the visible range as an exclusive index. */
final class CatalogPagination {
    private CatalogPagination() {}
    static int visibleTracks(int available, int rowBudget, boolean hasCursor) {
        boolean needsNextPage = available > rowBudget || (hasCursor && available == rowBudget);
        return Math.min(available, needsNextPage && rowBudget > 1 ? rowBudget - 1 : rowBudget);
    }

    static boolean shouldPrefetch(int last, int controls, int visible, int buffered, boolean hasCursor) {
        int lead = Math.min(10, Math.max(1, visible / 4));
        return hasCursor && visible > 0 && buffered < lead && last >= controls + visible - lead + buffered;
    }
}
