package bdsm.common.infrastructure.adapters.broker;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.ReadinessCheck;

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
