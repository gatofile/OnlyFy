package app.onlyfy;

/** Android Auto reports the end of the visible range as an exclusive index. */
final class CatalogPagination {
    private CatalogPagination() {}
    static boolean reachedTail(int first,int last,int controls,int tracks){
        return tracks>0&&last>=tracks+controls&&(first>0||tracks<3);
    }
}
