package bdsm.automation.architecture.model;

public record LoadOutcome(boolean ok, String output, String requests, double cpuAverage, double cpuMax, int cpuSamples) {
}
