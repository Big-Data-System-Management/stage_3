package bdsm.common.architecture.ports;

public interface EventHandler<T> {
    void handle(T event, Publisher publisher) throws Exception;
}
