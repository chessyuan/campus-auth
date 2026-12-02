package local.njmu.autologin;

final class WifiRecoveryWindow {
    static final long WAIT_MS = 60_000L;
    static final long COOLDOWN_MS = 15 * 60_000L;

    // A nonnegative delay schedules an attempt; -1 means this outage already had one.
    static long remaining(long now, long offlineSince, long lastAttempt) {
        long grace = Math.max(0L, WAIT_MS - (now - offlineSince));
        if (lastAttempt <= 0 || lastAttempt > now) return grace;
        if (lastAttempt >= offlineSince) return -1L;
        return Math.max(grace, COOLDOWN_MS - (now - lastAttempt));
    }
}
