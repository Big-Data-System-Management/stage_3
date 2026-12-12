package bdsm.common.infrastructure.adapters.broker;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookDownloaded;
import bdsm.common.architecture.model.events.BookIndexed;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.model.events.BookRequested;
import bdsm.common.architecture.model.events.IndexResyncCompleted;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.infrastructure.config.Config;
import bdsm.common.infrastructure.json.Json;
import jakarta.jms.Connection;
import jakarta.jms.Message;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.region.policy.RedeliveryPolicyMap;
import org.apache.activemq.broker.util.RedeliveryPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventBusTest {

    private static final String URL = "vm://test?create=false";
    private static final int BROKER_REDELIVERIES = 2;
    private static final long FIRST_REDELIVERY_MS = 2000;

    private BrokerService broker;
    private EventBus bus;

    @BeforeEach
    void startBroker() throws Exception {
        broker = new BrokerService();
        broker.setBrokerName("test");
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.setSchedulerSupport(true);
        broker.setPlugins(new BrokerPlugin[]{redeliveryPlugin()});
        broker.start();
        broker.waitUntilStarted();
        bus = new EventBus(URL);
    }

    @AfterEach
    void stopBroker() throws Exception {
        bus.close();
        broker.stop();
        broker.waitUntilStopped();
    }

    @Test
    void everyGroupReceivesItsOwnCopyOfAnEvent() throws Exception {
        CountDownLatch received = new CountDownLatch(2);
        List<String> groups = new CopyOnWriteArrayList<>();
        bus.subscribe(BookIndexed.class, "first", 1, (event, publisher) -> {
            groups.add("first:" + event.bookId());
            received.countDown();
        });
        bus.subscribe(BookIndexed.class, "second", 1, (event, publisher) -> {
            groups.add("second:" + event.bookId());
            received.countDown();
        });

        bus.publish(new BookIndexed(5));

        assertTrue(received.await(5, TimeUnit.SECONDS));
        assertTrue(groups.containsAll(List.of("first:5", "second:5")));
    }

    @Test
    void aFailedEventIsRedeliveredByTheBrokerAndItsPublicationsDiscarded() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch indexed = new CountDownLatch(1);
        List<Integer> published = new CopyOnWriteArrayList<>();
        bus.subscribe(BookIndexed.class, "listener", 1, (event, publisher) -> {
            published.add(event.bookId());
            indexed.countDown();
        });
        bus.subscribe(BookDownloaded.class, "indexing", 1, (event, publisher) -> {
            publisher.publish(new BookIndexed(event.bookId()));
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("first attempt fails");
        });

        bus.publish(new BookDownloaded(7, "datalake/20261028/10"));

        assertTrue(indexed.await(FIRST_REDELIVERY_MS + 5000, TimeUnit.MILLISECONDS));
        Thread.sleep(300);
        assertEquals(2, attempts.get());
        assertEquals(List.of(7), published);
    }

    @Test
    void theBrokerRetriesWithDoublingDelaysAndThenMovesTheEventToTheDeadLetterQueue() throws Exception {
        List<Long> attempts = new CopyOnWriteArrayList<>();
        bus.subscribe(BookDownloaded.class, "indexing", 1, (event, publisher) -> {
            attempts.add(System.nanoTime());
            throw new IllegalStateException("always fails");
        });

        bus.publish(new BookDownloaded(1, "20261029/10", "pc1"));

        assertEquals("{\"book_id\":1,\"path\":\"20261029/10\",\"node\":\"pc1\"}", receiveFromDeadLetterQueue(15_000));
        assertEquals(1 + BROKER_REDELIVERIES, attempts.size());
        for (int retry = 1; retry < attempts.size(); retry++) {
            long gapMs = (attempts.get(retry) - attempts.get(retry - 1)) / 1_000_000;
            long expectedMs = FIRST_REDELIVERY_MS << (retry - 1);
            assertTrue(gapMs >= expectedMs - 50 && gapMs < expectedMs + 1500, "retry " + retry + " after " + gapMs + " ms");
        }
    }

    @Test
    void eventsWaitingForRedeliveryDoNotBlockTheNextOnes() throws Exception {
        CountDownLatch goodProcessed = new CountDownLatch(1);
        bus.subscribe(BookDownloaded.class, "indexing", 1, (event, publisher) -> {
            if (event.bookId() < 0) throw new IllegalStateException("always fails");
            goodProcessed.countDown();
        });

        bus.publish(new BookDownloaded(-1, "a"));
        bus.publish(new BookDownloaded(-2, "b"));
        bus.publish(new BookDownloaded(1, "c"));

        assertTrue(goodProcessed.await(FIRST_REDELIVERY_MS / 2, TimeUnit.MILLISECONDS));
    }

    @Test
    void aReplicaThatConnectsLaterStillGetsPartOfTheWork() throws Exception {
        int events = 20;
        CountDownLatch done = new CountDownLatch(events);
        AtomicInteger late = new AtomicInteger();
        bus.subscribe(BookDownloaded.class, "indexing", 1, (event, publisher) -> {
            Thread.sleep(50);
            done.countDown();
        });
        for (int book = 0; book < events; book++) bus.publish(new BookDownloaded(book, "p"));
        Thread.sleep(100);
        try (EventBus replica = new EventBus(URL)) {
            replica.subscribe(BookDownloaded.class, "indexing", 1, (event, publisher) -> {
                Thread.sleep(50);
                late.incrementAndGet();
                done.countDown();
            });

            assertTrue(done.await(10, TimeUnit.SECONDS));
        }
        assertTrue(late.get() >= events / 4, "the late replica processed " + late.get() + " of " + events);
    }

    @Test
    void everySearchNodeReceivesEveryProcessedBookWithItsTerms() throws Exception {
        BookProcessed book = new BookProcessed(11, "pc2",
                new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865), List.of("alice", "rabbit"));
        CountDownLatch received = new CountDownLatch(2);
        Map<String, BookProcessed> byNode = new ConcurrentHashMap<>();
        for (String node : List.of("pc1", "pc3")) {
            bus.subscribe(BookProcessed.class, "search-" + node, 1, (event, publisher) -> {
                byNode.put(node, event);
                received.countDown();
            });
        }

        bus.publish(book);

        assertTrue(received.await(5, TimeUnit.SECONDS));
        assertEquals(Map.of("pc1", book, "pc3", book), byNode);
    }

    @Test
    void thePublisherStampsItsNodeOnlyOnEventsWithoutOne() throws Exception {
        CountDownLatch received = new CountDownLatch(2);
        Map<Integer, String> nodes = new ConcurrentHashMap<>();
        bus.subscribe(BookIndexed.class, "nodes", 1, (event, publisher) -> {
            nodes.put(event.bookId(), event.node());
            received.countDown();
        });

        bus.publish(new BookIndexed(1));
        bus.publish(new BookIndexed(2, "pc7"));

        assertTrue(received.await(5, TimeUnit.SECONDS));
        assertEquals(Map.of(1, Config.nodeId(), 2, "pc7"), nodes);
    }

    @Test
    void aProcessedBookIsSentAsSnakeCaseJson() {
        BookProcessed book = new BookProcessed(11, "pc2",
                new BookMetadata(11, "Alice", "Lewis Carroll", "en", null), List.of("alice"));

        assertEquals("{\"book_id\":11,\"node\":\"pc2\",\"metadata\":{\"book_id\":11,\"title\":\"Alice\","
                + "\"author\":\"Lewis Carroll\",\"language\":\"en\"},\"terms\":[\"alice\"]}", Json.GSON.toJson(book));
    }

    @Test
    void theResyncEventsAreSentAsSnakeCaseJson() {
        assertEquals("{\"node\":\"pc1\",\"instance\":\"pc1-search-2\"}",
                Json.GSON.toJson(new IndexResyncRequested("pc1", "pc1-search-2")));
        assertEquals("{\"node\":\"pc2\",\"instances\":[\"pc1-search-2\",\"pc3-search-1\"]}",
                Json.GSON.toJson(new IndexResyncCompleted("pc2", List.of("pc1-search-2", "pc3-search-1"))));
        assertEquals(new IndexResyncCompleted("pc2", List.of("pc1-search-2")),
                Json.GSON.fromJson("{\"node\":\"pc2\",\"instances\":[\"pc1-search-2\"]}", IndexResyncCompleted.class));
    }

    @Test
    @Timeout(30)
    void aQueueIsNotEmptyWhileAnEventIsBeingHandled() throws Exception {
        CountDownLatch handling = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        bus.subscribe(BookRequested.class, "busy", 1, (event, publisher) -> {
            handling.countDown();
            release.await(20, TimeUnit.SECONDS);
        });
        try {
            assertTrue(bus.isQueueEmpty(BookRequested.class, "busy"));

            bus.publish(new BookRequested(1));
            assertTrue(handling.await(5, TimeUnit.SECONDS));

            assertFalse(bus.isQueueEmpty(BookRequested.class, "busy"));
        } finally {
            release.countDown();
        }
        assertTrue(becomesTrue(() -> bus.isQueueEmpty(BookRequested.class, "busy"), 5000));
    }

    @Test
    @Timeout(30)
    void aQueueIsNotEmptyWhileEventsWaitToBeHandled() throws Exception {
        CountDownLatch handling = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        bus.subscribe(BookRequested.class, "slow", 1, (event, publisher) -> {
            handling.countDown();
            release.await(20, TimeUnit.SECONDS);
        });
        try {
            bus.publish(new BookRequested(1));
            bus.publish(new BookRequested(2));
            bus.publish(new BookRequested(3));
            assertTrue(handling.await(5, TimeUnit.SECONDS));

            assertFalse(bus.isQueueEmpty(BookRequested.class, "slow"));
        } finally {
            release.countDown();
        }
        assertTrue(becomesTrue(() -> bus.isQueueEmpty(BookRequested.class, "slow"), 5000));
    }

    private interface Condition {
        boolean holds() throws Exception;
    }

    private static boolean becomesTrue(Condition condition, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.holds()) return true;
            Thread.sleep(20);
        }
        return condition.holds();
    }

    private static RedeliveryPlugin redeliveryPlugin() {
        RedeliveryPolicy policy = new RedeliveryPolicy();
        policy.setMaximumRedeliveries(BROKER_REDELIVERIES);
        policy.setInitialRedeliveryDelay(FIRST_REDELIVERY_MS);
        policy.setRedeliveryDelay(FIRST_REDELIVERY_MS);
        policy.setUseExponentialBackOff(true);
        policy.setBackOffMultiplier(2);
        RedeliveryPolicyMap policies = new RedeliveryPolicyMap();
        policies.setDefaultEntry(policy);
        RedeliveryPlugin plugin = new RedeliveryPlugin();
        plugin.setRedeliveryPolicyMap(policies);
        plugin.setFallbackToDeadLetter(true);
        plugin.setSendToDlqIfMaxRetriesExceeded(true);
        return plugin;
    }

    private static String receiveFromDeadLetterQueue(long timeoutMs) throws Exception {
        Connection connection = new ActiveMQConnectionFactory(URL).createConnection();
        try {
            connection.start();
            Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            Message message = session.createConsumer(session.createQueue("ActiveMQ.DLQ")).receive(timeoutMs);
            return message == null ? null : ((TextMessage) message).getText();
        } finally {
            connection.close();
        }
    }
}
