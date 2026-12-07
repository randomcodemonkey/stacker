package org.randomcodemonkey.stacker.controller;

import java.util.List;
import org.randomcodemonkey.stacker.model.ApiToken;
import org.randomcodemonkey.stacker.service.TokenService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API tokens used as bearer auth for the REST API and MCP. */
@RestController
@RequestMapping("/api/tokens")
public class TokensController {

  /** Request body for creating a token. */
  public record TokenRequest(String name) {}

  /** A token without its hash. */
  public record TokenView(
      String id, String name, String prefix, String createdAt, String lastUsedAt) {

    static TokenView of(ApiToken token) {
      return new TokenView(
          token.id(), token.name(), token.prefix(), token.createdAt(), token.lastUsedAt());
    }
  }

  /** Creation response: the plaintext token is returned exactly once. */
  public record CreatedToken(String token, TokenView details) {}

  private final TokenService tokens;

  public TokensController(TokenService tokens) {
    this.tokens = tokens;
  }

  @GetMapping
  public List<TokenView> list() {
    return tokens.list().stream().map(TokenView::of).toList();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public CreatedToken create(@RequestBody TokenRequest request) {
    TokenService.CreatedToken created = tokens.create(request.name());
    return new CreatedToken(created.token(), TokenView.of(created.details()));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable String id) {
    tokens.remove(id);
  }
}
