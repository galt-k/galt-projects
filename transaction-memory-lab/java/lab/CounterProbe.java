package lab;

import java.lang.management.ManagementFactory;
import java.lang.management.GarbageCollectorMXBean;

// Independent diagnostic entry point; the JMH benchmark is unchanged.
public final class CounterProbe {
    private static native long[] snapshot();
    private static volatile long sink;
    private static final int ROWS = 5_000_000;
    private static final long EXPECTED = 187_552_406_054L;

    private static long gcCount() {
        long count=0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long n=gc.getCollectionCount();
            if (n < 0) return -1;
            count += n;
        }
        return count;
    }

    private static long compilationMs() {
        var compiler=ManagementFactory.getCompilationMXBean();
        return compiler!=null && compiler.isCompilationTimeMonitoringSupported()
            ? compiler.getTotalCompilationTime() : -1;
    }

    private static void scans(Scan scan, int count) {
        for (int i=0; i<count; i++) {
            long value=scan.scan();
            if (value != EXPECTED) throw new AssertionError("wrong total: " + value);
            sink=value; // Observable consumption after each full scan.
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4 || !("J1".equals(args[0]) || "J2".equals(args[0])))
            throw new IllegalArgumentException("J1|J2 warmupScans intervals scansPerInterval");
        int warm=Integer.parseInt(args[1]), windows=Integer.parseInt(args[2]), count=Integer.parseInt(args[3]);
        if (warm<=0 || windows<=0 || count<=0) throw new IllegalArgumentException("positive counts required");
        System.loadLibrary("transaction_counters");
        Scan scan=new Scan();
        scan.layout=args[0];
        scan.input=Integer.toString(ROWS);
        scan.load();
        // Initialize management interfaces and native bridge before warmup.
        snapshot(); gcCount(); compilationMs();
        long start=System.nanoTime();
        scans(scan,warm);
        System.err.printf("Warmup: %d scans, %.3f s%n",warm,(System.nanoTime()-start)/1e9);
        String[] fields={"cycles","instructions","user_ns","system_ns","thread_cpu_ns",
            "physical_footprint_bytes","resident_bytes","pageins"};
        System.out.print("layout,pid,interval,scans,rows_per_scan,elapsed_ns,expected_cents,gc_before,gc_after,jit_ms_before,jit_ms_after");
        for (String field:fields) System.out.print(","+field+"_before,"+field+"_after");
        System.out.println();
        long pid=ProcessHandle.current().pid();
        for (int i=1; i<=windows; i++) {
            long gc0=gcCount(), jit0=compilationMs();
            long[] before=snapshot();
            long t0=System.nanoTime();
            scans(scan,count);
            long elapsed=System.nanoTime()-t0;
            long[] after=snapshot();
            long gc1=gcCount(), jit1=compilationMs();
            System.out.printf("%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d",
                scan.layout,pid,i,count,ROWS,elapsed,sink,gc0,gc1,jit0,jit1);
            for(int k=0;k<fields.length;k++) System.out.printf(",%d,%d",before[k],after[k]);
            System.out.println();
        }
        scan.check();
    }
}
