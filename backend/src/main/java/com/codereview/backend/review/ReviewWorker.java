package com.codereview.backend.review;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Runs review jobs in the background, with a heartbeat that keeps each job's lease alive. */
@Component
public class ReviewWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ReviewWorker.class);
    /** Below Spring's default 30 second shutdown limit. */
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(20);

    private final ReviewJobQueue queue;
    private final ReviewJobSignal signal;
    private final ReviewWorkerProperties properties;
    private final ReviewProcessor processor;
    private final String name = "worker-" + UUID.randomUUID();

    private volatile boolean running;
    private ExecutorService workers;
    private ScheduledExecutorService heartbeats;

    public ReviewWorker(ReviewJobQueue queue, ReviewJobSignal signal, ReviewWorkerProperties properties,
            ObjectProvider<ReviewProcessor> processor) {
        this.queue = queue;
        this.signal = signal;
        this.properties = properties;
        this.processor = processor.getIfAvailable();
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        if (processor == null) {
            log.info("Review worker is off because no ReviewProcessor is configured; jobs will stay queued");
            return;
        }
        running = true;
        heartbeats = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("review-heartbeat").factory());
        workers = Executors.newFixedThreadPool(properties.concurrency(),
            Thread.ofPlatform().name("review-worker-", 1).factory());
        for (int i = 0; i < properties.concurrency(); i++) {
            workers.execute(this::runLoop);
        }
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        workers.shutdown();
        try {
            if (!workers.awaitTermination(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                // Interrupted jobs are retried. If even that fails, their leases expire.
                workers.shutdownNow();
                workers.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            heartbeats.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void runLoop() {
        while (running) {
            try {
                int recovered = queue.recoverAbandoned();
                if (recovered > 0) {
                    log.warn("Recovered {} abandoned review job(s)", recovered);
                }
                Optional<ReviewJob> job = queue.claim(name);
                if (job.isPresent()) {
                    run(job.get());
                } else {
                    signal.await(properties.pollInterval(), () -> running);
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                log.error("Review worker could not reach the job queue, will try again", e);
                if (!pause()) {
                    return;
                }
            }
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(properties.pollInterval().toMillis());
            return true;
        } catch (InterruptedException e) {
            return false;
        }
    }

    private void run(ReviewJob job) {
        Execution execution = new Execution(job);
        long interval = Math.max(1, properties.lease().toMillis() / 3);
        ScheduledFuture<?> heartbeat =
            heartbeats.scheduleAtFixedRate(execution::beat, interval, interval, TimeUnit.MILLISECONDS);
        Throwable failure = null;
        try {
            processor.process(job.id());
        } catch (Throwable t) { // an Error must not kill the worker thread either
            failure = t;
        } finally {
            execution.finish();
        }

        try {
            if (failure instanceof JobSupersededException) {
                queue.supersede(job);
                log.info("Review job {} is out of date: {}", job.id(), failure.getMessage());
                return;
            }
            boolean recorded = failure == null ? queue.complete(job) : queue.fail(job, failure);
            if (!recorded) {
                log.info("Discarded result of review job {}: it was superseded or its lease expired", job.id());
            } else if (failure == null) {
                log.info("Completed review job {}", job.id());
            } else {
                log.warn("Review job {} failed", job.id(), failure);
            }
        } finally {
            heartbeat.cancel(false);
        }
    }

    /** Keeps one job's lease alive, and interrupts the job if it should no longer be running. */
    private final class Execution {
        private final ReviewJob job;
        private final Thread thread = Thread.currentThread();
        private final long deadline = System.nanoTime() + properties.maxRuntime().toNanos();
        private boolean finished;

        Execution(ReviewJob job) {
            this.job = job;
        }

        void beat() {
            try {
                // Past the deadline the lease is left to expire, in case the job ignores the interrupt.
                if (System.nanoTime() - deadline > 0 || !queue.renew(job)) {
                    interrupt();
                }
            } catch (RuntimeException e) {
                log.warn("Could not renew the lease of review job {}: {}", job.id(), e.getMessage());
            }
        }

        private synchronized void interrupt() {
            if (!finished) {
                thread.interrupt();
            }
        }

        /** After this no interrupt can arrive, and one already received is cleared so the result can be saved. */
        synchronized void finish() {
            finished = true;
            Thread.interrupted();
        }
    }
}
