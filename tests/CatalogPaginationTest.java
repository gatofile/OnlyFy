package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        verifySizes();
        System.out.println("PASS: list sizes of 10 to 100 songs and the whole list");
    }

    private static void verifySizes() {
        if (CatalogPagination.LAST_POSITION != 19) throw new AssertionError("Expected 10 to 100 in steps of 5, then the whole list");
        for (int position = 0; position < 19; position++) {
            int size = CatalogPagination.sizeAt(position);
            if (size != 10 + 5 * position || CatalogPagination.positionOf(size) != position || CatalogPagination.pageSize(size) != size)
                throw new AssertionError("Wrong list size at position " + position + ": " + size);
        }
        if (CatalogPagination.sizeAt(19) != CatalogPagination.WHOLE_LIST || CatalogPagination.positionOf(CatalogPagination.WHOLE_LIST) != 19)
            throw new AssertionError("The last position is not the whole list");
        if (CatalogPagination.pageSize(-3) != 10 || CatalogPagination.pageSize(150) != 100 || CatalogPagination.pageSize(23) != 25)
            throw new AssertionError("An unknown saved size was not corrected");
        if (CatalogPagination.DEFAULT_PAGE != CatalogPagination.WHOLE_LIST) throw new AssertionError("Lists should start whole");
    }
}
