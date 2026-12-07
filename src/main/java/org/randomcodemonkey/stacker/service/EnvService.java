package org.randomcodemonkey.stacker.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Global environment variables, applied to every stack. */
@Service
public class EnvService {

  private static final Pattern KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

  private final StateStore store;

  public EnvService(StateStore store) {
    this.store = store;
  }

  public Map<String, String> list() {
    return store.read(state -> new LinkedHashMap<>(state.env));
  }

  public void set(String key, String value) {
    validateKey(key);
    store.mutate(
        state -> {
          state.env.put(key, value == null ? "" : value);
        });
  }

  public void remove(String key) {
    validateKey(key);
    store.mutate(state -> state.env.remove(key));
  }

  /** Sets several variables, keeping the given order. All keys are validated before any change. */
  public void setAll(Map<String, String> values) {
    if (values == null) {
      return;
    }
    Set<String> keys = values.keySet();
    keys.forEach(EnvService::validateKey);
    store.mutate(
        state -> {
          for (String key : keys) {
            state.env.put(key, values.getOrDefault(key, ""));
          }
        });
  }

  static void validateKey(String key) {
    if (key == null || !KEY.matcher(key).matches()) {
      throw ApiException.badRequest("invalid environment variable name: " + key);
    }
  }
}
