package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.domain.model.LockoutPolicy;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Failed sign-ins for emails that have no account, counted with the same lockout policy as real accounts. Without it,
 * a registered email answers ACCOUNT_LOCKED after a few wrong passwords while an unknown one never does, and that
 * difference tells anyone which emails are registered.
 * <p>
 * Kept in memory: losing the counts on a restart costs nothing, and with several instances each one counts its own
 * share, as the rate limiter does.
 */
final class UnknownEmailLockouts {

    // Bounds memory when someone tries many made-up emails; an entry dropped early only lets that email be tried again
    private static final int MAX_TRACKED = 100_000;

    private final LockoutPolicy policy;
    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    private record Attempts(int failed, Instant lockedUntil, Instant lastAttempt) {
    }

    UnknownEmailLockouts(LockoutPolicy policy) {
        this.policy = policy;
    }

    boolean isLocked(String rawEmail, Instant now) {
        Attempts found = attempts.get(key(rawEmail));
        return found != null && found.lockedUntil() != null && now.isBefore(found.lockedUntil());
    }

    /** Counts a wrong password the way {@code User.recordFailedLogin} does: the last allowed one locks. */
    void recordFailure(String rawEmail, Instant now) {
        if (attempts.size() >= MAX_TRACKED) {
            prune(now);
        }
        attempts.compute(key(rawEmail), (email, current) -> {
            int failed = (current == null ? 0 : current.failed()) + 1;
            if (failed >= policy.maxFailedAttempts()) {
                return new Attempts(0, now.plus(policy.duration()), now);
            }
            return new Attempts(failed, current == null ? null : current.lockedUntil(), now);
        });
    }

    // Entries quiet for a whole lockout period are forgotten; if that is not enough, everything is
    private void prune(Instant now) {
        Instant quietSince = now.minus(policy.duration());
        attempts.values().removeIf(found -> found.lastAttempt().isBefore(quietSince)
                && (found.lockedUntil() == null || !now.isBefore(found.lockedUntil())));
        if (attempts.size() >= MAX_TRACKED) {
            attempts.clear();
        }
    }

    private static String key(String rawEmail) {
        return rawEmail == null ? "" : rawEmail.strip().toLowerCase(Locale.ROOT);
    }
}
