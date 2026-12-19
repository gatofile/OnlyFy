package app.onlyfy;

/** The template reserves rows for paging controls; the remaining rows display tracks. */
final class CatalogPagination {
    private CatalogPagination() {}
    static int pageSize(int availableRows,boolean paged){
        return Math.max(1,availableRows-(paged?2:0));
    }
}
