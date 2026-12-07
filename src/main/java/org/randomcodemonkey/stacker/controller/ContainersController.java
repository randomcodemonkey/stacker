package org.randomcodemonkey.stacker.controller;

import java.util.List;
import org.randomcodemonkey.stacker.model.ContainerInfo;
import org.randomcodemonkey.stacker.model.Stack;
import org.randomcodemonkey.stacker.service.ContainerAdoption;
import org.randomcodemonkey.stacker.service.DockerService;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.randomcodemonkey.stacker.service.LogStreamer;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Container listing and lifecycle. */
@RestController
@RequestMapping("/api/containers")
public class ContainersController {

  private final InventoryService inventory;
  private final DockerService docker;
  private final LogStreamer logs;
  private final ContainerAdoption adoption;

  public ContainersController(
      InventoryService inventory,
      DockerService docker,
      LogStreamer logs,
      ContainerAdoption adoption) {
    this.inventory = inventory;
    this.docker = docker;
    this.logs = logs;
    this.adoption = adoption;
  }

  @GetMapping
  public List<ContainerInfo> list() {
    return inventory.current().containers();
  }

  @PostMapping("/{id}/stop")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void stop(@PathVariable String id) {
    docker.stopContainer(id);
    inventory.refreshAsync();
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable String id) {
    docker.removeContainer(id);
    inventory.refreshAsync();
  }

  /**
   * Writes the container into a compose stack: a new one, or one more service of an existing stack
   * when {@code stack} is given. The container keeps running.
   */
  @PostMapping("/{id}/stack")
  @ResponseStatus(HttpStatus.CREATED)
  public Stack createStack(
      @PathVariable String id,
      @RequestParam(name = "name", required = false) String name,
      @RequestParam(name = "stack", required = false) String stack) {
    Stack result =
        stack == null || stack.isBlank() ? adoption.create(id, name) : adoption.addTo(id, stack);
    inventory.refreshAsync();
    return result;
  }

  @GetMapping(value = "/{id}/logs", produces = LogStreamer.SSE)
  public SseEmitter logs(@PathVariable String id) {
    return logs.containerLogs(id);
  }
}
