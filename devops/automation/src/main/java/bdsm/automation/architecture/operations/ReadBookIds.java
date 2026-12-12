package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.ports.Containers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ReadBookIds {

    private final Containers containers;

    public ReadBookIds(Containers containers) {
        this.containers = containers;
    }

    public List<Integer> execute(String booksImage) {
        CommandResult result = containers.runImage(booksImage, Map.of(), null, null, List.of("cat", "/books/ids.txt"), Duration.ofMinutes(10));
        if (!result.ok()) throw new IllegalStateException("Could not read the book ids from " + booksImage + ":\n" + result.output());
        List<Integer> ids = new ArrayList<>();
        for (String line : result.output().split("\\R")) {
            if (line.strip().matches("\\d+")) ids.add(Integer.parseInt(line.strip()));
        }
        if (ids.isEmpty()) throw new IllegalStateException("No book ids in " + booksImage);
        return ids;
    }
}
