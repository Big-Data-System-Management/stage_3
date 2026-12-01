package bdsm.search.readiness;

public record Readiness(boolean ready, String reason, int books, Integer lastBook) {
}
