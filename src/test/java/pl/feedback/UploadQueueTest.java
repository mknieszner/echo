package pl.feedback;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UploadQueueTest {
    @Test void releasesReservationOnlyWhenJiraConfirms() throws Exception {
        var jira = mock(Jira.class);
        var data = new byte[]{1,2};
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            assertTrue(release.await(5,TimeUnit.SECONDS));
            return null;
        }).when(jira).upload("test.enc",data);
        try (var queue = new UploadQueue(jira)) {
            for (int i=0;i<300;i++) assertTrue(queue.reserve());
            assertFalse(queue.reserve());
            var result = queue.submit("test.enc",data);
            assertFalse(queue.reserve());
            release.countDown();
            assertTrue(result.get(5,TimeUnit.SECONDS));
            assertTrue(queue.reserve());
            assertFalse(queue.reserve());
        }
    }

    @Test void failedUploadKeepsItsReservationForRetry() throws Exception {
        var jira = mock(Jira.class);
        var data = new byte[]{3};
        doThrow(new IllegalStateException()).when(jira).upload("retry.enc",data);
        try (var queue = new UploadQueue(jira)) {
            for (int i=0;i<300;i++) assertTrue(queue.reserve());
            assertFalse(queue.submit("retry.enc",data).get(5,TimeUnit.SECONDS));
            assertFalse(queue.reserve());
        }
    }
}
