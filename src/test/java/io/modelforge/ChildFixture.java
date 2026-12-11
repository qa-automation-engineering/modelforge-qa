package io.modelforge;

/** Test-only owned process: exercises deadlines and log budgets without external programs. */
public final class ChildFixture {
    private ChildFixture(){}
    public static void main(String[] args)throws Exception{
        switch(args[0]){
            case "ok"->System.out.println("{\"ok\":true}");
            case "overflow"->{String line="x".repeat(8192);for(int i=0;i<1024;i++)System.out.println(line);}
            case "wait"->Thread.sleep(60000);
            default->throw new IllegalArgumentException("Unknown owned test mode");
        }
    }
}
