package bdsm.common.architecture.ports;

import bdsm.common.architecture.model.Readiness;

@FunctionalInterface
public interface ReadinessCheck {

    Readiness check();

    default String name() {
        return getClass().getSimpleName();
    }
}
