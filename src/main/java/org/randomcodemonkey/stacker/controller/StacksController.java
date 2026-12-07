package org.randomcodemonkey.stacker.controller;

import java.util.List;
import java.util.Map;
import org.randomcodemonkey.stacker.model.Stack;
import org.randomcodemonkey.stacker.model.StackView;
import org.randomcodemonkey.stacker.service.ApiException;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.randomcodemonkey.stacker.service.LogStreamer;
import org.randomcodemonkey.stacker.service.StackService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Stack CRUD and lifecycle actions. */
@RestController
@RequestMapping("/api/stacks")
public class StacksController {

  /** Request body for create and update. */
  public record StackRequest(String name, String yaml, Map<String, String> env) {}

  /** Full detail of one stack, definition plus live state. */
  public record StackDetail(
      String name,
      String yaml,
      Map<String, String> env,
      String createdAt,
      String updatedAt,
      String deployedAt,
      StackView view) {}

  private final StackService stacks;
  private final InventoryService inventory;
  private final LogStreamer logs;

  public StacksController(StackService stacks, InventoryService inventory, LogStreamer logs) {
    this.stacks = stacks;
    this.inventory = inventory;
    this.logs = logs;
  }

  @GetMapping
  public List<StackView> list() {
    return inventory.stackViews();
  }

  @GetMapping("/{name}")
  public StackDetail get(@PathVariable String name) {
    Stack stack = stacks.get(name);
    StackView view =
        inventory.stackViews().stream()
            .filter(candidate -> candidate.name().equals(name))
            .findFirst()
            .orElse(null);
    return new StackDetail(
        stack.name(),
        stack.yaml(),
        stack.env(),
        stack.createdAt(),
        stack.updatedAt(),
        stack.deployedAt(),
        view);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Stack create(@RequestBody StackRequest request) {
    Stack created = stacks.create(request.name(), request.yaml(), request.env());
    inventory.refreshAsync();
    return created;
  }

  @PutMapping("/{name}")
  public Stack update(@PathVariable String name, @RequestBody StackRequest request) {
    Stack updated = stacks.update(name, request.yaml(), request.env());
    inventory.refreshAsync();
    return updated;
  }

  @DeleteMapping("/{name}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable String name) {
    stacks.remove(name);
    inventory.refreshAsync();
  }

  @PostMapping("/{name}/{action}")
  public Map<String, Object> action(@PathVariable String name, @PathVariable String action) {
    switch (action) {
      case "up" -> stacks.up(name);
      case "restart" -> stacks.restart(name);
      case "stop" -> stacks.stop(name);
      default -> throw ApiException.badRequest("unknown stack action: " + action);
    }
    inventory.refreshAsync();
    return Map.of("ok", true, "stack", name, "action", action);
  }

  @GetMapping(value = "/{name}/logs", produces = LogStreamer.SSE)
  public SseEmitter logs(@PathVariable String name, @RequestParam(required = false) String service) {
    return logs.stackLogs(name, service);
  }
}
