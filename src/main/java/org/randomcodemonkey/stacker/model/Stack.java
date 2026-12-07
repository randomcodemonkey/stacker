package org.randomcodemonkey.stacker.model;

import java.util.Map;

/**
 * A managed stack.
 *
 * @param name stack name, also the compose project name ({@code stacker-<name>})
 * @param yaml compose file content
 * @param env stack scoped environment variables
 * @param createdAt creation timestamp (ISO-8601)
 * @param updatedAt last definition change
 * @param deployedAt last successful {@code up}, null when never started
 * @param deployedDigest sha-256 of the yaml at the last successful {@code up}
 */
public record Stack(
    String name,
    String yaml,
    Map<String, String> env,
    String createdAt,
    String updatedAt,
    String deployedAt,
    String deployedDigest) {}
