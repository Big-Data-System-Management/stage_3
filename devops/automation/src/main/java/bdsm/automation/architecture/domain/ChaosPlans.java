package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ChaosAction;
import bdsm.automation.architecture.model.ChaosStep;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ChaosPlans {

    public static final String FORMAT = "NODE:container+container:kill|stop|pause:DOWN_SECONDS@AT_SECOND (counted from the end of the warm-up), several separated by ;";
    private static final String PREFIX = "stage3-";
    private static final Map<String, Integer> PORTS = Map.of("stage3-ingestion", 7001, "stage3-indexing", 7002, "stage3-search", 7003);

    private ChaosPlans() {
    }

    public static List<ChaosStep> parse(String spec) {
        List<ChaosStep> steps = new ArrayList<>();
        if (spec == null || spec.isBlank()) return steps;
        for (String part : spec.split(";")) {
            if (part.isBlank()) continue;
            String[] timing = part.strip().split("@");
            String[] fields = timing[0].split(":");
            if (timing.length != 2 || fields.length != 4) throw new IllegalArgumentException("Bad chaos step '" + part + "', expected " + FORMAT);
            List<String> containers = new ArrayList<>();
            for (String name : fields[1].split("\\+")) {
                if (name.isBlank()) throw new IllegalArgumentException("Empty container in chaos step '" + part + "'");
                containers.add(name.strip().startsWith(PREFIX) ? name.strip() : PREFIX + name.strip());
            }
            int down = number(fields[3], part);
            int at = number(timing[1], part);
            steps.add(new ChaosStep(fields[0].strip(), containers, action(fields[2], part), down, at));
        }
        return steps;
    }

    public static List<String> checkUrls(List<String> containers, String searchCheckPath) {
        List<String> urls = new ArrayList<>();
        for (String container : containers) {
            Integer port = PORTS.get(container);
            if (port == null) continue;
            String path = container.equals("stage3-search") ? searchCheckPath : "/ready";
            urls.add("http://localhost:" + port + path);
        }
        return urls;
    }

    private static ChaosAction action(String value, String part) {
        try {
            return ChaosAction.parse(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown chaos action '" + value + "' in '" + part + "', expected kill, stop or pause");
        }
    }

    private static int number(String value, String part) {
        try {
            int number = Integer.parseInt(value.strip());
            if (number < 0) throw new NumberFormatException();
            return number;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expected a number of seconds, got '" + value + "' in '" + part + "'");
        }
    }
}
