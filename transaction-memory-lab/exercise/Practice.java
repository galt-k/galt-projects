import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

// Independent practice. Run from the project root with java exercise/Practice.java
public class Practice {
    static long aggregate(long[] cents, byte[] statuses, long threshold) {
        // Implement J1. Status 1 means success. Threshold is exclusive.
        throw new UnsupportedOperationException("Replace this line with your scan");
    }
    public static void main(String[] args) throws Exception {
        for (String file : new String[]{"empty","failed","boundary","wide","all",
                "10000","100000","1000000","5000000"}) {
            var b = ByteBuffer.wrap(Files.readAllBytes(Path.of("data",file+".bin")))
                    .order(ByteOrder.LITTLE_ENDIAN);
            b.position(8);
            int n = Math.toIntExact(b.getLong());
            long limit=b.getLong(), expected=b.getLong();
            var amounts=new long[n];
            var statuses=new byte[n];
            for (int i=0; i<n; i++) {
                amounts[i]=b.getLong(32+21*i+8);
                statuses[i]=b.get(32+21*i+16);
            }
            long actual=aggregate(amounts,statuses,limit);
            if (actual!=expected) throw new AssertionError(file+" expected "+expected+" got "+actual);
            System.out.println(file+" passed");
        }
    }
}
