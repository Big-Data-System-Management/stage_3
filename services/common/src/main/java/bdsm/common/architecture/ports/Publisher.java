package bdsm.common.architecture.ports;

public interface Publisher {
    void publish(Object event) throws Exception;
}
