package lab;

public final class Queries {
    public record Tx(long id, long cents, byte status) {}

    public static long columns(long[] amounts, byte[] statuses, long limit) {
        long total = 0;
        for (int i = 0; i < statuses.length; i++) {
            if (statuses[i] == 1 && amounts[i] > limit) total += amounts[i];
        }
        return total;
    }

    // J2 and J3 deliberately share this method.
    public static long objects(Tx[] records, long limit) {
        long total = 0;
        for (Tx tx : records) {
            if (tx.status() == 1 && tx.cents() > limit) total += tx.cents();
        }
        return total;
    }
}
