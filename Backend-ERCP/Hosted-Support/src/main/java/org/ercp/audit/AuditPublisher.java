package org.ercp.audit;

import org.ercp.hosted.HostedActivityWindow;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;
import java.util.function.Consumer;

/** Acknowledges only a committed batch. A failed acknowledgement is safe to replay. */
public abstract class AuditPublisher {
    private final Consumer<List<AuditPoint>> deliver;
    private final ObjectProvider<HostedActivityWindow> activity;

    protected AuditPublisher(Consumer<List<AuditPoint>> deliver, ObjectProvider<HostedActivityWindow> activity) {
        this.deliver = deliver;
        this.activity = activity;
    }

    protected abstract List<AuditPoint> pending();
    protected abstract void acknowledge(List<AuditPoint> points);

    @Scheduled(fixedDelayString = "${ercp.audit.poll-ms:5000}", initialDelay = 10000)
    public void publish() {
        var window = activity.getIfAvailable();
        if (window != null && !window.active()) return;
        var points = pending();
        if (points.isEmpty()) return;
        try {
            deliver.accept(points);
            acknowledge(points);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(getClass()).warn("Audit batch pending for retry ({})", failure.getClass().getSimpleName());
        }
    }
}
