package bdsm.automation.infrastructure.adapters.system;

import bdsm.automation.architecture.ports.OperatingSystem;

import java.util.Locale;

public final class OperatingSystems {

    private OperatingSystems() {
    }

    public static OperatingSystem detect() {
        return forName(System.getProperty("os.name", ""));
    }

    static OperatingSystem forName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("windows")) return new WindowsSystem();
        if (lower.contains("linux")) return new LinuxSystem();
        throw new IllegalStateException("Unsupported operating system: " + name + "; only Windows and Linux are supported");
    }
}
