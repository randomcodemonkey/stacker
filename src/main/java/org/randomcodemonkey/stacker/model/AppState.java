package org.randomcodemonkey.stacker.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persisted application state. Mutated only through {@code StateStore}. */
public class AppState {

  /** Environment variables passed to every managed stack. */
  public Map<String, String> env = new LinkedHashMap<>();

  /** Start every stopped stack when stacker starts. */
  public boolean autoStart;

  /** API tokens, stored as SHA-256 hashes. */
  public List<ApiToken> tokens = new java.util.ArrayList<>();

  /** Managed stacks in creation order. */
  public List<Stack> stacks = new java.util.ArrayList<>();
}
