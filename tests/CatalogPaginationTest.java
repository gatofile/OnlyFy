package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for(int hostLimit=5;hostLimit<=100;hostLimit++) {
            int budget=hostLimit-2; // Play and Shuffle
            int total=420, next=0;
            boolean[] seen=new boolean[total];
            while(next<total){
                boolean more=total-next>budget;
                int end=Math.min(total,next+CatalogPagination.pageSize(budget,more));
                int rows=2+(end-next)+(more?1:0);
                if(rows>hostLimit||end<=next)throw new AssertionError("Invalid page size");
                for(int i=next;i<end;i++)seen[i]=true;
                next=end;
            }
            for(boolean value:seen)if(!value)throw new AssertionError("Missing track");
        }
        System.out.println("PASS: all 420 tracks reachable with More within each host row budget");
    }
}

