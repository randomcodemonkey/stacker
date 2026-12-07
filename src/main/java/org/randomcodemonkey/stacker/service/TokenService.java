package org.randomcodemonkey.stacker.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.randomcodemonkey.stacker.model.ApiToken;
import org.springframework.stereotype.Service;

/** Creates and verifies API tokens. Only hashes are stored. */
@Service
public class TokenService {

  private static final String PREFIX = "stk_";
  private static final Duration LAST_USED_THROTTLE = Duration.ofSeconds(60);

  private final StateStore store;
  private final SecureRandom random = new SecureRandom();

  /** A freshly created token: the plaintext is shown once and never persisted. */
  public record CreatedToken(String token, ApiToken details) {}

  public TokenService(StateStore store) {
    this.store = store;
  }

  public List<ApiToken> list() {
    return store.read(state -> List.copyOf(state.tokens));
  }

  public CreatedToken create(String name) {
    if (name == null || name.isBlank()) {
      throw ApiException.badRequest("token name is required");
    }
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String plaintext = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    ApiToken token =
        new ApiToken(
            UUID.randomUUID().toString(),
            name.strip(),
            plaintext.substring(0, 12),
            hash(plaintext),
            Instant.now().toString(),
            null);
    store.mutate(state -> state.tokens.add(token));
    return new CreatedToken(plaintext, token);
  }

  public void remove(String id) {
    store.mutate(state -> state.tokens.removeIf(token -> token.id().equals(id)));
  }

  /** Resolves a plaintext token, touching {@code lastUsedAt} at most once a minute. */
  public Optional<ApiToken> verify(String plaintext) {
    if (plaintext == null || !plaintext.startsWith(PREFIX)) {
      return Optional.empty();
    }
    byte[] candidate = hash(plaintext).getBytes(StandardCharsets.US_ASCII);
    Optional<ApiToken> match =
        list().stream()
            .filter(token -> MessageDigest.isEqual(candidate, token.hash().getBytes(StandardCharsets.US_ASCII)))
            .findFirst();
    match.ifPresent(this::touch);
    return match;
  }

  private void touch(ApiToken token) {
    if (token.lastUsedAt() != null
        && Instant.parse(token.lastUsedAt()).isAfter(Instant.now().minus(LAST_USED_THROTTLE))) {
      return;
    }
    String now = Instant.now().toString();
    store.mutate(
        state ->
            state.tokens.replaceAll(
                existing -> existing.id().equals(token.id())
                    ? new ApiToken(
                        existing.id(),
                        existing.name(),
                        existing.prefix(),
                        existing.hash(),
                        existing.createdAt(),
                        now)
                    : existing));
  }

  public static String hash(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
