package app.onlyfy;

/** The template reserves rows for paging controls; the remaining rows display tracks. */
final class CatalogPagination {
    private CatalogPagination() {}
    static int pageSize(int availableRows,boolean hasMore){
        return Math.max(0,availableRows-(hasMore?1:0));
    }
}
