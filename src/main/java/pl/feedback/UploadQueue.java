package pl.feedback;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;

@Component
@Profile("collector")
final class UploadQueue implements AutoCloseable {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(UploadQueue.class);
    // Reserve capacity at admission so an active interview can always finish.
    private final Semaphore capacity = new Semaphore(300);
    private final ScheduledThreadPoolExecutor workers = new ScheduledThreadPoolExecutor(4);
    private final Jira jira;

    UploadQueue(Jira jira) {
        this.jira = jira;
        workers.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    boolean reserve() {
        return capacity.tryAcquire();
    }

    CompletableFuture<Boolean> submit(String filename, byte[] ciphertext) {
        var firstAttempt = new CompletableFuture<Boolean>();
        workers.execute(() -> upload(filename, ciphertext, firstAttempt));
        return firstAttempt;
    }

    private void upload(String filename, byte[] ciphertext, CompletableFuture<Boolean> firstAttempt) {
        try {
            jira.upload(filename, ciphertext);
            capacity.release();
            firstAttempt.complete(true);
        } catch (Exception ex) {
            log.warn("Pending upload, retry in 30 seconds ({})", ex.getClass().getSimpleName());
            firstAttempt.complete(false);
            workers.schedule(() -> upload(filename, ciphertext, firstAttempt), 30, TimeUnit.SECONDS);
        }
    }

    public void close() {
        workers.shutdown();
    }
}
