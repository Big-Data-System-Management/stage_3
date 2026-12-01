package bdsm.common.readiness;

import bdsm.common.datalake.Datalake;

import java.io.IOException;

public class DatalakeReadinessCheck implements ReadinessCheck {

    private final Datalake datalake;

    public DatalakeReadinessCheck(Datalake datalake) {
        this.datalake = datalake;
    }

    @Override
    public Readiness check() {
        try {
            datalake.checkAvailable();
            return Readiness.ok();
        } catch (IOException e) {
            return Readiness.notReady("datalake not available: " + e.getMessage());
        }
    }

    @Override
    public String name() {
        return "datalake";
    }
}
