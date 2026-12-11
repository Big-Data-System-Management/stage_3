package bdsm.common.infrastructure.adapters.broker;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.model.events.BookIndexed;
import jakarta.jms.JMSException;
import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventBusReconnectionTest {

    private BrokerService broker;

    @AfterEach
    void stopBroker() throws Exception {
        if (broker != null) {
            broker.stop();
            broker.waitUntilStopped();
        }
    }

    @Test
    void aPlainTcpUrlReconnectsAfterTheFirstConnection() {
        assertEquals("failover:(tcp://localhost:61616)?startupMaxReconnectAttempts=5",
                EventBus.reconnecting("tcp://localhost:61616"));
    }

    @Test
    void urlsThatAlreadyChooseTheirTransportOrParametersAreKept() {
        for (String url : List.of("failover:(tcp://a:61616,tcp://b:61616)", "vm://test?create=false",
                "tcp://localhost:61616?soTimeout=1000")) {
            assertEquals(url, EventBus.reconnecting(url));
        }
    }

    @Test
    void consumersKeepReceivingEventsAfterTheBrokerRestarts() throws Exception {
        int port = freePort();
        broker = startBroker(port);
        CountDownLatch received = new CountDownLatch(1);
        List<Integer> books = new CopyOnWriteArrayList<>();
        try (EventBus bus = new EventBus("tcp://localhost:" + port)) {
            bus.subscribe(BookIndexed.class, "listener", 1, (event, publisher) -> {
                books.add(event.bookId());
                received.countDown();
            });

            broker.stop();
            broker.waitUntilStopped();
            broker = startBroker(port);
            bus.publish(new BookIndexed(11));

            assertTrue(received.await(30, TimeUnit.SECONDS), "no event received after the broker restarted");
        }
        assertEquals(List.of(11), books);
    }

    @Test
    void theBrokerCheckFollowsTheConnection() throws Exception {
        int port = freePort();
        broker = startBroker(port);
        try (EventBus bus = new EventBus("tcp://localhost:" + port)) {
            BrokerReadinessCheck check = new BrokerReadinessCheck(bus::isConnected);
            assertEquals(Readiness.ok(), check.check());

            broker.stop();
            broker.waitUntilStopped();
            awaitConnected(bus, false);
            assertEquals(Readiness.notReady("broker not connected"), check.check());

            broker = startBroker(port);
            awaitConnected(bus, true);
            assertEquals(Readiness.ok(), check.check());
        }
    }

    @Test
    void aClosedBusIsNotConnected() throws Exception {
        int port = freePort();
        broker = startBroker(port);
        EventBus bus = new EventBus("tcp://localhost:" + port);
        assertTrue(bus.isConnected());

        bus.close();

        assertFalse(bus.isConnected());
    }

    private static void awaitConnected(EventBus bus, boolean expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (bus.isConnected() != expected && System.nanoTime() < deadline) Thread.sleep(50);
        assertEquals(expected, bus.isConnected());
    }

    @Test
    void startingWithoutABrokerStillFailsQuickly() throws Exception {
        int port = freePort();
        long start = System.nanoTime();

        assertThrows(JMSException.class, () -> new EventBus("tcp://localhost:" + port).close());

        assertTrue((System.nanoTime() - start) / 1_000_000_000 < 10, "the start-up waited too long for a broker");
    }

    private static BrokerService startBroker(int port) throws Exception {
        BrokerService service = new BrokerService();
        service.setBrokerName("reconnection");
        service.setPersistent(false);
        service.setUseJmx(false);
        service.addConnector("tcp://localhost:" + port);
        service.start();
        service.waitUntilStarted();
        return service;
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
