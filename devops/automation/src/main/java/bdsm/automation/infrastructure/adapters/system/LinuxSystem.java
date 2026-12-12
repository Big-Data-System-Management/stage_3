package bdsm.automation.infrastructure.adapters.system;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class LinuxSystem extends JvmOperatingSystem {

    private static final Path STAT = Path.of("/proc/stat");

    @Override
    public String name() {
        return "Linux";
    }

    @Override
    public String dockerExecutable() {
        return "docker";
    }

    @Override
    public double cpuLoad() {
        try {
            long[] first = sample();
            Thread.sleep(1000);
            long[] second = sample();
            long idle = second[1] - first[1];
            long total = second[0] - first[0];
            return total <= 0 ? -1 : 100.0 * (total - idle) / total;
        } catch (IOException e) {
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    private static long[] sample() throws IOException {
        String[] fields = Files.readAllLines(STAT).get(0).trim().split("\s+");
        long total = 0;
        for (int i = 1; i < fields.length; i++) total += Long.parseLong(fields[i]);
        long idle = Long.parseLong(fields[4]) + Long.parseLong(fields[5]);
        return new long[]{total, idle};
    }
}
