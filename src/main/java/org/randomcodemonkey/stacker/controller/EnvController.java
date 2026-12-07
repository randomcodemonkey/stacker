package org.randomcodemonkey.stacker.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.randomcodemonkey.stacker.service.ApiException;
import org.randomcodemonkey.stacker.service.EnvService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Global environment variables applied to every stack. */
@RestController
@RequestMapping("/api/env")
public class EnvController {

  /** Request body for setting one variable. */
  public record EnvEntry(String key, String value) {}

  private final EnvService env;

  public EnvController(EnvService env) {
    this.env = env;
  }

  @GetMapping
  public Map<String, String> list() {
    return env.list();
  }

  @PutMapping
  public Map<String, String> set(@RequestBody EnvEntry entry) {
    env.set(entry.key(), entry.value());
    return env.list();
  }

  @DeleteMapping("/{key}")
  public Map<String, String> remove(@PathVariable String key) {
    env.remove(key);
    return env.list();
  }

  /** Bulk replacement, used by the settings page save. */
  @PutMapping("/bulk")
  @ResponseStatus(HttpStatus.OK)
  public Map<String, String> replace(@RequestBody Map<String, String> values) {
    if (values == null) {
      throw ApiException.badRequest("a map of variables is required");
    }
    Map<String, String> cleaned = new LinkedHashMap<>(values);
    env.setAll(cleaned);
    return env.list();
  }
}
