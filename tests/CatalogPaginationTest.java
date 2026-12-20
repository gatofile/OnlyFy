package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for(int hostLimit=5;hostLimit<=100;hostLimit++) {
            int budget=hostLimit-2; // Play and Shuffle
            int total=420, next=0;
            boolean[] seen=new boolean[total];
            while(next<total){
                int end=Math.min(total,next+budget);
                int rows=2+(end-next);
                if(rows>hostLimit||end<=next)throw new AssertionError("Invalid page size");
                if(CatalogPagination.reachedTail(0,rows-1,2,end-next,true))throw new AssertionError("Advanced early");
                if(!CatalogPagination.reachedTail(1,rows,2,end-next,true))throw new AssertionError("Tail did not advance");
                for(int i=next;i<end;i++)seen[i]=true;
                next=end;
            }
            for(boolean value:seen)if(!value)throw new AssertionError("Missing track");
        }
        if(!CatalogPagination.reachedTail(0,7,2,5,false))throw new AssertionError("A short visible batch cannot append");
        if(CatalogPagination.reachedTail(0,7,2,5,true))throw new AssertionError("A full window must wait for scrolling");
        System.out.println("PASS: all 420 tracks reachable as the visible range reaches the end");
    }
}

