package edu.devcheck.contracts;

import java.util.List;

/** Optional overall change analysis. Each entry describes one sourced change in input order. */
public record ChangeOverview(List<String> functionality, String architecture) {
    public ChangeOverview {
        functionality = List.copyOf(functionality);
        if (functionality.isEmpty() || functionality.stream().anyMatch(String::isBlank)
                || architecture == null || architecture.isBlank()) throw new IllegalArgumentException("Empty change analysis");
    }
}
