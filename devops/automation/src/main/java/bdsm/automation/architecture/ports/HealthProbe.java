package bdsm.automation.architecture.ports;

import java.time.Duration;

public interface HealthProbe {

    int status(String url, Duration timeout);
}
