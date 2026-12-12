package bdsm.integration.validation;

import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.integration.support.Await;
import bdsm.integration.support.Broker;
import bdsm.integration.support.RetryProbe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RedeliveryIT {

    private static final Duration ALL_RETRIES = Duration.ofSeconds(60);
    private static final int ATTEMPTS_WITH_FIVE_REDELIVERIES = 6;
    private static final String GROUP = "validation-redelivery";
    private static final String QUEUE = "Consumer." + GROUP + ".VirtualTopic.RetryProbe";

    @BeforeEach
    void emptyTheDeadLetterQueue() throws Exception {
        Broker.drain(Broker.DEAD_LETTER_QUEUE);
    }

    @AfterEach
    void removeTheProbeQueue() throws Exception {
        Broker.destroyQueue(QUEUE);
    }

    @Test
    void theBrokerRedeliversAFailingEventFiveTimesBeforeTheDeadLetterQueue() throws Exception {
        int probe = 999003;
        List<Long> attempts = new CopyOnWriteArrayList<>();

        try (EventBus bus = Broker.bus()) {
            bus.subscribe(RetryProbe.class, GROUP, 1, (event, publisher) -> {
                attempts.add(System.nanoTime());
                throw new IllegalStateException("always fails");
            });
            bus.publish(new RetryProbe(probe));

            Await.until("the event is in " + Broker.DEAD_LETTER_QUEUE, ALL_RETRIES, () -> deadLetters().stream()
                    .anyMatch(message -> message.contains("\"probe_id\":" + probe)));
        }

        assertEquals(ATTEMPTS_WITH_FIVE_REDELIVERIES, attempts.size(),
                "a broker without the redelivery plugin of docker/activemq/activemq.xml sends failing events straight to the dead-letter queue");
    }

    private static List<String> deadLetters() {
        try {
            return Broker.browse(Broker.DEAD_LETTER_QUEUE);
        } catch (Exception e) {
            throw new AssertionError("The dead-letter queue could not be read: " + e, e);
        }
    }
}
