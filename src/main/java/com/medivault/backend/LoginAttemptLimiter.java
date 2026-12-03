package com.medivault.backend;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Slows password guessing: blocks a key after repeated failures. Held in memory, so it is per server. */
class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    private static final Duration LOCK_PERIOD = Duration.ofMinutes(15);
    private static final int MAX_TRACKED = 10_000;

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    LoginAttemptLimiter() {
        this(Clock.systemUTC());
    }

    LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    boolean isBlocked(String key) {
        Attempts current = attempts.get(key);
        if (current == null) return false;
        if (current.expiresAt().isBefore(clock.instant())) {
            attempts.remove(key);
            return false;
        }
        return current.failures() >= MAX_FAILURES;
    }

    void recordFailure(String key) {
        Instant now = clock.instant();
        if (attempts.size() >= MAX_TRACKED) {
            attempts.values().removeIf(value -> value.expiresAt().isBefore(now));
        }
        attempts.merge(key, new Attempts(1, now.plus(LOCK_PERIOD)), (old, fresh) ->
                old.expiresAt().isBefore(now) ? fresh : new Attempts(old.failures() + 1, fresh.expiresAt()));
    }

    void reset(String key) {
        attempts.remove(key);
    }

    private record Attempts(int failures, Instant expiresAt) {
    }
}
