package bdsm.search.replica;

public record Readiness(boolean ready, String reason, int books, Integer lastBook) {
}
