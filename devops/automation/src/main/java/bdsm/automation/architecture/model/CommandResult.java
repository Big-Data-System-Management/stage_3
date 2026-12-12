package bdsm.automation.architecture.model;

public record CommandResult(int exitCode, String output) {

    public boolean ok() {
        return exitCode == 0;
    }
}
