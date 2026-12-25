package pw.thedrhax.mosmetro.services;

final class RetryDelay {
    static int millis(int seconds, int retry, boolean adaptive) {
        long base = Math.max(0L, seconds) * 1000L;
        long delay = base;
        if (adaptive) {
            delay = Math.min(Math.max(60000L, base), base << Math.min(6, Math.max(0, retry - 1)));
        }
        return (int) Math.min(Integer.MAX_VALUE, delay);
    }
}
