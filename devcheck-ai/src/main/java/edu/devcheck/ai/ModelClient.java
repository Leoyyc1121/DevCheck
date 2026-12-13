package edu.devcheck.ai;

import java.time.Instant;

/** One authorized model call. Implementations must never log request or response content. */
@FunctionalInterface
public interface ModelClient {
    String generate(String instruction, String data, Instant deadline) throws Exception;
}
