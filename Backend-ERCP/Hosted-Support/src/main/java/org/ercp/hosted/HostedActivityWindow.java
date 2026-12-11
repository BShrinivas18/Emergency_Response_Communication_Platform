package org.ercp.hosted;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Lets a free test environment stop background retries after the last user request. */
public final class HostedActivityWindow {
    private final long idleNanos;
    private final LongSupplier clock;
    private volatile long lastRequest;

    public HostedActivityWindow(Duration idleAfter) {
        this(idleAfter, System::nanoTime);
    }

    HostedActivityWindow(Duration idleAfter, LongSupplier clock) {
        this.idleNanos = idleAfter.toNanos();
        this.clock = clock;
        this.lastRequest = clock.getAsLong();
    }

    public void recordRequest() {
        lastRequest = clock.getAsLong();
    }

    public boolean active() {
        return clock.getAsLong() - lastRequest < idleNanos;
    }
}
