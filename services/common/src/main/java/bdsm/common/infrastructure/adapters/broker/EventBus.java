package bdsm.common.infrastructure.adapters.broker;

import bdsm.common.architecture.ports.EventHandler;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.config.Config;
import bdsm.common.infrastructure.json.Json;
import com.google.gson.JsonElement;
import jakarta.jms.Connection;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.QueueBrowser;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.ActiveMQMessageConsumer;
import org.apache.activemq.RedeliveryPolicy;
import org.apache.activemq.transport.TransportListener;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class EventBus implements Publisher, AutoCloseable {

    private static final String TOPIC_PREFIX = "VirtualTopic.";
    private static final int DEFAULT_QUEUE_PREFETCH = 1;
    private static final int STARTUP_CONNECT_ATTEMPTS = 5;
    private static final String NODE_FIELD = "node";

    private final String node = Config.nodeId();
    private final ActiveMQConnection connection;
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final Session publishSession;
    private final MessageProducer producer;
    private final Map<String, List<ActiveMQMessageConsumer>> consumersByQueue = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> handlingByQueue = new ConcurrentHashMap<>();

    public EventBus(String brokerUrl) throws JMSException {
        this(brokerUrl, DEFAULT_QUEUE_PREFETCH);
    }

    public EventBus(String brokerUrl, int queuePrefetch) throws JMSException {
        ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory(reconnecting(brokerUrl));
        factory.getPrefetchPolicy().setQueuePrefetch(queuePrefetch);
        factory.getPrefetchPolicy().setQueueBrowserPrefetch(1);
        RedeliveryPolicy policy = factory.getRedeliveryPolicy();
        policy.setMaximumRedeliveries(0);
        policy.setInitialRedeliveryDelay(0);
        policy.setRedeliveryDelay(0);
        policy.setUseExponentialBackOff(false);
        factory.setNonBlockingRedelivery(true);
        connection = (ActiveMQConnection) factory.createConnection();
        connection.addTransportListener(new ConnectionState(connected));
        connection.start();
        publishSession = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
        producer = createProducer(publishSession);
        connected.set(true);
    }

    static String reconnecting(String brokerUrl) {
        if (!brokerUrl.startsWith("tcp://") || brokerUrl.contains("?")) return brokerUrl;
        return "failover:(" + brokerUrl + ")?startupMaxReconnectAttempts=" + STARTUP_CONNECT_ATTEMPTS;
    }

    public static EventBus fromConfig() throws JMSException {
        return new EventBus(
                Config.get("BROKER_URL", "tcp://localhost:61616"),
                Config.getInt("QUEUE_PREFETCH", DEFAULT_QUEUE_PREFETCH));
    }

    public boolean isConnected() {
        return connected.get() && !connection.isClosed() && !connection.isTransportFailed();
    }

    @Override
    public synchronized void publish(Object event) throws JMSException {
        send(publishSession, producer, event);
    }

    public boolean isQueueEmpty(Class<?> type, String group) throws JMSException {
        String queue = queueName(type, group);
        if (hasQueuedMessages(queue) || handling(queue).get() > 0) return false;
        for (ActiveMQMessageConsumer consumer : consumers(queue)) {
            if (consumer.getMessageSize() > 0) return false;
        }
        return handling(queue).get() == 0;
    }

    public <T> void subscribe(Class<T> type, String group, int workers, EventHandler<T> handler) throws JMSException {
        String queue = queueName(type, group);
        AtomicInteger handling = handling(queue);
        for (int worker = 0; worker < workers; worker++) {
            Session session = connection.createSession(true, Session.SESSION_TRANSACTED);
            MessageProducer sessionProducer = createProducer(session);
            Publisher transactional = event -> send(session, sessionProducer, event);
            MessageConsumer consumer = session.createConsumer(session.createQueue(queue));
            consumers(queue).add((ActiveMQMessageConsumer) consumer);
            consumer.setMessageListener(message -> {
                handling.incrementAndGet();
                try {
                    dispatch(session, message, type, handler, transactional);
                } finally {
                    handling.decrementAndGet();
                }
            });
        }
    }

    private boolean hasQueuedMessages(String queue) throws JMSException {
        Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
        try (QueueBrowser browser = session.createBrowser(session.createQueue(queue))) {
            return browser.getEnumeration().hasMoreElements();
        } finally {
            session.close();
        }
    }

    private List<ActiveMQMessageConsumer> consumers(String queue) {
        return consumersByQueue.computeIfAbsent(queue, key -> new CopyOnWriteArrayList<>());
    }

    private AtomicInteger handling(String queue) {
        return handlingByQueue.computeIfAbsent(queue, key -> new AtomicInteger());
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (JMSException e) {
            System.err.println("[Events] Error closing the broker connection: " + e.getMessage());
        }
    }

    private record ConnectionState(AtomicBoolean connected) implements TransportListener {

        @Override
        public void onCommand(Object command) {
        }

        @Override
        public void onException(IOException error) {
            connected.set(false);
        }

        @Override
        public void transportInterupted() {
            connected.set(false);
        }

        @Override
        public void transportResumed() {
            connected.set(true);
        }
    }

    private static String queueName(Class<?> type, String group) {
        return "Consumer." + group + "." + TOPIC_PREFIX + type.getSimpleName();
    }

    private static MessageProducer createProducer(Session session) throws JMSException {
        MessageProducer producer = session.createProducer(null);
        producer.setDeliveryMode(DeliveryMode.PERSISTENT);
        return producer;
    }

    private void send(Session session, MessageProducer producer, Object event) throws JMSException {
        String topic = TOPIC_PREFIX + event.getClass().getSimpleName();
        producer.send(session.createTopic(topic), session.createTextMessage(toJson(event)));
    }

    private String toJson(Object event) {
        JsonElement json = Json.GSON.toJsonTree(event);
        if (json.isJsonObject() && !json.getAsJsonObject().has(NODE_FIELD)) json.getAsJsonObject().addProperty(NODE_FIELD, node);
        return Json.GSON.toJson(json);
    }

    private static <T> void dispatch(Session session, Message message, Class<T> type, EventHandler<T> handler, Publisher publisher) {
        try {
            T event = Json.GSON.fromJson(((TextMessage) message).getText(), type);
            handler.handle(event, publisher);
            session.commit();
        } catch (Exception e) {
            System.err.printf("[Events] %s failed, it goes back to the broker for redelivery: %s%n", type.getSimpleName(), e.getMessage());
            rollback(session);
        }
    }

    private static void rollback(Session session) {
        try {
            session.rollback();
        } catch (JMSException e) {
            System.err.println("[Events] Rollback failed: " + e.getMessage());
        }
    }
}
