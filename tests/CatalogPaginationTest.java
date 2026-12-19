package app.onlyfy;

public final class CatalogPaginationTest {
    public static void main(String[] args) {
        for(int hostLimit=5;hostLimit<=24;hostLimit++) {
            int budget=Math.min(hostLimit,7)-2; // Play and Shuffle
            int size=CatalogPagination.pageSize(budget,true);
            int total=350, next=0;
            boolean[] seen=new boolean[total];
            while(next<total){
                int end=Math.min(total,next+size);
                int rows=2+(end-next)+(next>0?1:0)+(end<total?1:0);
                if(rows>Math.min(hostLimit,7))throw new AssertionError("Exceeded host limit");
                for(int i=next;i<end;i++)seen[i]=true;
                next=end;
            }
            for(boolean value:seen)if(!value)throw new AssertionError("Missing track");
        }
        System.out.println("PASS: all 350 tracks reachable within each host row budget");
    }
}

