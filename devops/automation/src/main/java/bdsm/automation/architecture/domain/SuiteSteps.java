package bdsm.automation.architecture.domain;

import java.util.ArrayList;
import java.util.List;

public final class SuiteSteps {

    private SuiteSteps() {
    }

    public static List<String> split(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean started = false;
        for (char c : line.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
                started = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (started) tokens.add(current.toString());
                current.setLength(0);
                started = false;
            } else {
                current.append(c);
                started = true;
            }
        }
        if (quoted) throw new IllegalArgumentException("Unclosed quote in: " + line);
        if (started) tokens.add(current.toString());
        if (tokens.isEmpty()) throw new IllegalArgumentException("Empty step");
        return tokens;
    }
}
