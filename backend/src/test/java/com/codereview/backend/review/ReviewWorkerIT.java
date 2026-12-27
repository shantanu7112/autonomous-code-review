package com.codereview.backend.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codereview.backend.testutil.ContainerIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Workers are built here with short timings; the application's own worker is off because it has no processor. */
class ReviewWorkerIT extends ContainerIntegrationTest {

    private static final AtomicInteger IDS = new AtomicInteger(900_000);
    private static final Duration LONG = Duration.ofMinutes(5);

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired ApplicationEventPublisher events;
    @Autowired ReviewSessionRepository sessions;
    @Autowired RedisConnectionFactory redisFactory;
    @Autowired ReviewWorker applicationWorker;

    private final List<ReviewWorker> started = new ArrayList<>();
    private UUID pullRequest;

    @BeforeEach
    void emptyQueue() {
        jdbc.update("UPDATE review_sessions SET status = 'SUPERSEDED' WHERE status IN ('QUEUED', 'RUNNING')");
        try (var connection = redisFactory.getConnection()) {
            connection.serverCommands().flushDb();
        }
        int id = IDS.incrementAndGet();
        UUID installation = jdbc.queryForObject("INSERT INTO github_installations (installation_id, account_login) "
            + "VALUES (?, 'octo') RETURNING id", UUID.class, id);
        UUID repository = jdbc.queryForObject("INSERT INTO repositories (installation_id, github_repo_id, full_name) "
            + "VALUES (?, ?, 'octo/app') RETURNING id", UUID.class, installation, id);
        pullRequest = jdbc.queryForObject("INSERT INTO pull_requests (repository_id, number, head_sha, state) "
            + "VALUES (?, 1, 'sha', 'OPEN') RETURNING id", UUID.class, repository);
    }

    @AfterEach
    void stopWorkers() {
        started.forEach(ReviewWorker::stop);
    }

    private static ReviewWorkerProperties timing(int concurrency, Duration poll, Duration lease, Duration maxRuntime,
            int maxAttempts, Duration retryDelay) {
        return new ReviewWorkerProperties(concurrency, poll, lease, maxRuntime, maxAttempts, retryDelay, LONG);
    }

    private static ReviewWorkerProperties fast(Duration lease, Duration maxRuntime, int maxAttempts) {
        return timing(1, Duration.ofMillis(50), lease, maxRuntime, maxAttempts, Duration.ofMillis(20));
    }

    private ReviewJobQueue queue(ReviewWorkerProperties properties) {
        ReviewJobQueue target = new ReviewJobQueue(sessions, properties);
        // Built by hand, so it needs its transactions applied by hand.
        return new ReviewJobQueue(sessions, properties) {
            @Override public java.util.Optional<ReviewJob> claim(String worker) {
                return transactions.execute(s -> target.claim(worker));
            }
            @Override public boolean renew(ReviewJob job) {
                return transactions.execute(s -> target.renew(job));
            }
            @Override public boolean complete(ReviewJob job) {
                return transactions.execute(s -> target.complete(job));
            }
            @Override public boolean fail(ReviewJob job, Throwable cause) {
                return transactions.execute(s -> target.fail(job, cause));
            }
            @Override public boolean supersede(ReviewJob job) {
                return transactions.execute(s -> target.supersede(job));
            }
            @Override public int recoverAbandoned() {
                return transactions.execute(s -> target.recoverAbandoned());
            }
        };
    }

    private ReviewWorker start(ReviewWorkerProperties properties, ReviewProcessor processor) {
        return start(properties, new ReviewJobSignal(redisFactory), processor);
    }

    private ReviewWorker start(ReviewWorkerProperties properties, ReviewJobSignal signal, ReviewProcessor processor) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("processor", processor));
        ReviewWorker worker =
            new ReviewWorker(queue(properties), signal, properties, beans.getBeanProvider(ReviewProcessor.class));
        started.add(worker);
        worker.start();
        return worker;
    }

    private UUID addJob(String sha) {
        return jdbc.queryForObject("INSERT INTO review_sessions (pull_request_id, commit_sha) VALUES (?, ?) RETURNING id",
            UUID.class, pullRequest, sha);
    }

    private Map<String, Object> job(UUID id) {
        return jdbc.queryForMap("SELECT * FROM review_sessions WHERE id = ?", id);
    }

    private void awaitStatus(UUID id, String status) throws InterruptedException {
        await(() -> status.equals(job(id).get("status")));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "Timed out");
            Thread.sleep(20);
        }
    }

    @Test
    void applicationWorkerIsOffWithoutAProcessor() {
        assertFalse(applicationWorker.isRunning());
    }

    @Test
    void completesAJob() throws Exception {
        UUID id = addJob("a");
        start(fast(LONG, LONG, 3), job -> { });
        awaitStatus(id, "COMPLETED");
        assertEquals(1, job(id).get("attempts"));
        assertNotNull(job(id).get("finished_at"));
        assertNull(job(id).get("locked_by"));
    }

    @Test
    void redisWakesTheWorkerLongBeforeItsNextPoll() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        start(timing(1, LONG, LONG, LONG, 3, LONG), job -> done.countDown());
        Thread.sleep(500); // let the worker find the queue empty and start waiting

        transactions.executeWithoutResult(s -> {
            addJob("a");
            events.publishEvent(new ReviewQueuedEvent());
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
    }

    @Test
    void jobsStillRunWhenRedisIsDown() throws Exception {
        LettuceConnectionFactory unreachable = new LettuceConnectionFactory("localhost", 1);
        unreachable.afterPropertiesSet();
        unreachable.start();
        try {
            ReviewJobSignal signal = new ReviewJobSignal(unreachable);
            signal.onQueued(new ReviewQueuedEvent()); // must not throw
            start(fast(LONG, LONG, 3), signal, job -> { });
            Thread.sleep(200);
            awaitStatus(addJob("a"), "COMPLETED");
            started.forEach(ReviewWorker::stop);
        } finally {
            unreachable.destroy();
        }
    }

    @Test
    void parallelWorkersRunEachJobOnce() throws Exception {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            ids.add(addJob("sha" + i));
        }
        ConcurrentLinkedQueue<UUID> runs = new ConcurrentLinkedQueue<>();
        ReviewWorkerProperties properties = timing(4, Duration.ofMillis(50), LONG, LONG, 3, LONG);
        start(properties, runs::add);
        start(properties, runs::add);
        for (UUID id : ids) {
            awaitStatus(id, "COMPLETED");
        }
        assertEquals(ids.size(), runs.size());
        assertEquals(new HashSet<>(ids), new HashSet<>(runs));
    }

    @Test
    void retriesUntilItSucceeds() throws Exception {
        UUID id = addJob("a");
        AtomicInteger runs = new AtomicInteger();
        start(fast(LONG, LONG, 3), job -> {
            if (runs.incrementAndGet() < 3) {
                throw new IllegalStateException("GitHub is down");
            }
        });
        awaitStatus(id, "COMPLETED");
        assertEquals(3, job(id).get("attempts"));
        assertNull(job(id).get("last_error"));
    }

    @Test
    void givesUpAfterTheLastAttempt() throws Exception {
        UUID id = addJob("a");
        start(fast(LONG, LONG, 2), job -> {
            throw new StackOverflowError("bad job"); // an Error, which must not stop the worker
        });
        awaitStatus(id, "FAILED");
        assertEquals(2, job(id).get("attempts"));
        assertTrue(((String) job(id).get("last_error")).contains("bad job"));
        assertNotNull(job(id).get("finished_at"));
        awaitStatus(addJob("b"), "FAILED");
    }

    @Test
    void processorCanEndAJobEarlyOrDelayItsRetry() throws Exception {
        UUID permanent = addJob("a");
        UUID superseded = addJob("b");
        UUID limited = addJob("c");
        start(fast(LONG, LONG, 5), job -> {
            if (job.equals(permanent)) {
                throw new PermanentJobException("gone");
            }
            if (job.equals(superseded)) {
                throw new JobSupersededException("newer commit");
            }
            throw new RetryLaterException("rate limit", Duration.ofMinutes(30));
        });
        awaitStatus(permanent, "FAILED");
        assertEquals(1, job(permanent).get("attempts"));
        awaitStatus(superseded, "SUPERSEDED");
        await(() -> job(limited).get("last_error") != null);
        assertEquals("QUEUED", job(limited).get("status"));
        Double delay = jdbc.queryForObject("SELECT extract(epoch FROM next_attempt_at - updated_at)::float8 "
            + "FROM review_sessions WHERE id = ?", Double.class, limited);
        assertEquals(1800, delay, 1);
    }

    @Test
    void retryDelayDoublesUpToTheLimit() {
        ReviewWorkerProperties properties = new ReviewWorkerProperties(1, LONG, LONG, LONG, 10,
            Duration.ofSeconds(100), Duration.ofSeconds(300));
        ReviewJobQueue queue = queue(properties);
        UUID id = addJob("a");
        for (int expected : new int[] {100, 200, 300, 300}) {
            queue.fail(queue.claim("w").orElseThrow(), new RuntimeException("x"));
            assertTrue(queue.claim("w").isEmpty(), "must not run before the delay is over");
            Double delay = jdbc.queryForObject("SELECT extract(epoch FROM next_attempt_at - updated_at)::float8 "
                + "FROM review_sessions WHERE id = ?", Double.class, id);
            assertEquals(expected, delay, 0.5);
            jdbc.update("UPDATE review_sessions SET next_attempt_at = now() WHERE id = ?", id);
        }
    }

    @Test
    void crashedWorkersJobIsRunAgainAndItsLateResultIsDiscarded() throws Exception {
        UUID id = addJob("a");
        ReviewJobQueue crashed = queue(fast(Duration.ofMillis(200), LONG, 3));
        ReviewJob lost = crashed.claim("crashed").orElseThrow(); // and never heard from again

        start(fast(LONG, LONG, 3), job -> { });
        awaitStatus(id, "COMPLETED");
        assertEquals(2, job(id).get("attempts"));

        assertFalse(crashed.fail(lost, new RuntimeException("late")));
        assertFalse(crashed.complete(lost));
        assertFalse(crashed.renew(lost));
        assertEquals("COMPLETED", job(id).get("status"));
    }

    @Test
    void jobThatKeepsCrashingWorkersEventuallyFails() throws Exception {
        UUID id = addJob("a");
        ReviewJobQueue queue = queue(fast(Duration.ofMillis(1), LONG, 2));
        for (int i = 0; i < 2; i++) {
            queue.claim("crashing").orElseThrow();
            Thread.sleep(20);
            assertEquals(1, queue.recoverAbandoned());
        }
        assertEquals("FAILED", job(id).get("status"));
        assertEquals("Worker stopped responding", job(id).get("last_error"));
    }

    @Test
    void heartbeatKeepsALongJobFromBeingTakenOver() throws Exception {
        UUID id = addJob("a");
        AtomicInteger runs = new AtomicInteger();
        ReviewWorkerProperties properties = fast(Duration.ofMillis(900), LONG, 3);
        ReviewProcessor slow = job -> {
            runs.incrementAndGet();
            Thread.sleep(2500);
        };
        start(properties, slow);
        start(properties, slow);
        awaitStatus(id, "COMPLETED");
        assertEquals(1, runs.get());
    }

    @Test
    void supersededJobIsInterruptedAndStaysSuperseded() throws Exception {
        UUID id = addJob("a");
        CountDownLatch running = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        start(fast(Duration.ofMillis(300), LONG, 3), job -> {
            running.countDown();
            try {
                Thread.sleep(8000);
            } catch (InterruptedException e) {
                interrupted.set(true);
                throw e;
            }
        });
        assertTrue(running.await(5, TimeUnit.SECONDS));
        jdbc.update("UPDATE review_sessions SET status = 'SUPERSEDED', locked_by = NULL WHERE id = ?", id);
        await(interrupted::get);
        awaitStatus(addJob("b"), "RUNNING"); // the worker moved on
        assertEquals("SUPERSEDED", job(id).get("status"));
        jdbc.update("UPDATE review_sessions SET status = 'SUPERSEDED' WHERE status = 'RUNNING'");
    }

    @Test
    void jobRunningTooLongIsInterruptedAndFailed() throws Exception {
        UUID id = addJob("a");
        start(fast(Duration.ofMillis(300), Duration.ofMillis(300), 1), job -> Thread.sleep(8000));
        awaitStatus(id, "FAILED");
        assertTrue(((String) job(id).get("last_error")).contains("Interrupted"));
    }

    @Test
    void stoppingWaitsForTheCurrentJob() throws Exception {
        UUID id = addJob("a");
        CountDownLatch running = new CountDownLatch(1);
        ReviewWorker worker = start(fast(LONG, LONG, 3), job -> {
            running.countDown();
            Thread.sleep(500);
        });
        assertTrue(running.await(5, TimeUnit.SECONDS));
        worker.stop();
        assertEquals("COMPLETED", job(id).get("status"));
    }
}
