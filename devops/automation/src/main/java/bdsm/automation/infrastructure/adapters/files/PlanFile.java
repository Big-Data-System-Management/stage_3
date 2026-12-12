package bdsm.automation.infrastructure.adapters.files;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.Settings;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

public final class PlanFile {

    private PlanFile() {
    }

    public static ClusterPlan load(Path file) throws IOException {
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            values.load(reader);
        }
        return parse(values);
    }

    public static ClusterPlan parse(Properties values) {
        Settings settings = new Settings(
                Integer.parseInt(values.getProperty("agent.port", "7900")),
                required(values, "agent.token"),
                values.getProperty("images.tag", "latest"),
                values.getProperty("books.tag", "latest"),
                Integer.parseInt(values.getProperty("gateway.port", "80")),
                values.getProperty("java.service", "auto"),
                values.getProperty("java.search", "auto"),
                Double.parseDouble(values.getProperty("mongo.cache.gb", "0")),
                Integer.parseInt(values.getProperty("snapshot.wait.ms", "60000")),
                values.getProperty("search.check.path", "/status"),
                Boolean.parseBoolean(values.getProperty("pull", "true")),
                values.getProperty("book.source", "/app/books"));
        Design design = Design.parse(values.getProperty("design", "central"));
        return new ClusterPlan(design, Node.parse(required(values, "gateway")), nodes(required(values, "workers")),
                names(values.getProperty("mongo", "")),
                nodes(values.getProperty("clients", "")), settings);
    }

    private static String required(Properties values, String key) {
        String value = values.getProperty(key, "").strip();
        if (value.isEmpty()) throw new IllegalArgumentException("The plan needs " + key);
        return value;
    }

    private static List<Node> nodes(String list) {
        return names(list).stream().map(Node::parse).toList();
    }

    private static List<String> names(String list) {
        return Arrays.stream(list.split(",")).map(String::strip).filter(value -> !value.isEmpty()).toList();
    }
}
