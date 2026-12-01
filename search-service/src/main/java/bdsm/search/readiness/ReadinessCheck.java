package bdsm.search.readiness;

@FunctionalInterface
public interface ReadinessCheck {

    Readiness check();
}
