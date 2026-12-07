package org.randomcodemonkey.stacker.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What this instance was built from, shown in the footer. */
@RestController
@RequestMapping("/api/version")
public class VersionController {

  /** One build: the project version and the commit it was made from. */
  public record Build(String version, String commit) {}

  private final Build build =
      new Build(env("STACKER_VERSION", "dev"), env("STACKER_COMMIT", "unknown"));

  @GetMapping
  public Build build() {
    return build;
  }

  private static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value.strip();
  }
}
