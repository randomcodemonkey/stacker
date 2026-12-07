package org.randomcodemonkey.stacker.model;

/**
 * An API token. Only the hash is persisted; the plaintext is shown once on creation.
 *
 * @param id opaque id
 * @param name human readable label
 * @param prefix first characters of the token, for identification
 * @param hash sha-256 hex of the plaintext token
 * @param createdAt creation timestamp (ISO-8601)
 * @param lastUsedAt last successful authentication, null when unused
 */
public record ApiToken(
    String id,
    String name,
    String prefix,
    String hash,
    String createdAt,
    String lastUsedAt) {}
