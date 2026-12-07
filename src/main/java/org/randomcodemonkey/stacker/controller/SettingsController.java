package org.randomcodemonkey.stacker.controller;

import org.randomcodemonkey.stacker.service.StateStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Instance settings. */
@RestController
@RequestMapping("/api/settings")
public class SettingsController {

  /** Settings the UI and MCP can change. */
  public record SettingsView(boolean autoStart) {}

  private final StateStore store;

  public SettingsController(StateStore store) {
    this.store = store;
  }

  @GetMapping
  public SettingsView get() {
    return store.read(state -> new SettingsView(state.autoStart));
  }

  @PutMapping
  public SettingsView set(@RequestBody SettingsView request) {
    store.mutate(state -> state.autoStart = request.autoStart());
    return new SettingsView(request.autoStart());
  }
}
