package bdsm.common.readiness;

@FunctionalInterface
public interface ReadinessCheck {

    Readiness check();

    default String name() {
        return getClass().getSimpleName();
    }
}
