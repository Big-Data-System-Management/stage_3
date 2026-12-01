package bdsm.common.readiness;

import java.util.function.BooleanSupplier;

public class BrokerReadinessCheck implements ReadinessCheck {

    private final BooleanSupplier connected;

    public BrokerReadinessCheck(BooleanSupplier connected) {
        this.connected = connected;
    }

    @Override
    public Readiness check() {
        return connected.getAsBoolean() ? Readiness.ok() : Readiness.notReady("broker not connected");
    }

    @Override
    public String name() {
        return "broker";
    }
}
