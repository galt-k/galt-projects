package lab;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;
import lab.Queries.Tx;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations=3, time=1)
@Measurement(iterations=5, time=1)
@Threads(1)
@Fork(value=1, jvmArgsAppend={"-Xms1g","-Xmx1g","-XX:+UseG1GC"})
public class Scan {
    @Param({"J1","J2","J3"}) public String layout;
    @Param({"10000","100000","1000000","5000000"}) public String input;
    private long[] ids, amounts;
    private byte[] statuses;
    private Tx[] records;
    private long limit, answer;
    private int n;
    private static final int HEADER = 32, ROW = 21;

    @Setup(Level.Trial)
    public void load() throws Exception {
        var file = Path.of("data", input + ".bin");
        var b = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
        byte[] tag = new byte[8];
        b.get(tag);
        n = Math.toIntExact(b.getLong());
        limit = b.getLong();
        answer = b.getLong();
        if (!Arrays.equals(tag, "TXSCAN01".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
            || n < 0 || b.remaining() != (long)n*ROW) throw new IllegalArgumentException("input header");

        if ("J1".equals(layout)) {
            ids = new long[n]; amounts = new long[n]; statuses = new byte[n];
            for (int i=0; i<n; i++) {
                int p = HEADER + ROW*i;
                ids[i]=b.getLong(p); amounts[i]=b.getLong(p+8); statuses[i]=b.get(p+16);
            }
        } else if ("J2".equals(layout) || "J3".equals(layout)) {
            // Construct in slot order. Every scan still visits logical rows 0..n-1.
            int[] rowAtSlot = new int[n];
            Arrays.fill(rowAtSlot,-1);
            for (int i=0; i<n; i++) {
                int slot = layout.equals("J3") ? b.getInt(HEADER + ROW*i + 17) : i;
                if (rowAtSlot[slot] != -1) throw new IllegalArgumentException("duplicate slot");
                rowAtSlot[slot] = i;
            }
            records = new Tx[n];
            for (int i : rowAtSlot) {
                int p = HEADER + ROW*i;
                records[i] = new Tx(b.getLong(p), b.getLong(p+8), b.get(p+16));
            }
        } else throw new IllegalArgumentException(layout);

        // Compare every field in logical order, independently of the query result.
        for (int i=0; i<n; i++) {
            int p = HEADER + ROW*i;
            long id = records == null ? ids[i] : records[i].id();
            long cents = records == null ? amounts[i] : records[i].cents();
            byte s = records == null ? statuses[i] : records[i].status();
            if (id != b.getLong(p) || cents != b.getLong(p+8) || s != b.get(p+16))
                throw new AssertionError("row " + i);
        }
        check();
    }

    @Benchmark
    public long scan() {
        return records == null ? Queries.columns(amounts, statuses, limit)
                               : Queries.objects(records, limit);
    }

    @TearDown(Level.Trial)
    public void check() {
        if (scan() != answer) throw new AssertionError(layout + " sum mismatch " + input);
    }

    public static void main(String[] args) throws Exception {
        for (String file : args) {
            for (String name : new String[]{"J1","J2","J3"}) {
                Scan s = new Scan();
                s.input=file; s.layout=name;
                s.load();
                System.out.printf("%s,%s,%d,%d%n", name,file,s.n,s.scan());
            }
        }
    }
}
