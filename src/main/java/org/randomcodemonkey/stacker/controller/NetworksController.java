package org.randomcodemonkey.stacker.controller;

import java.util.List;
import org.randomcodemonkey.stacker.model.NetworkInfo;
import org.randomcodemonkey.stacker.model.Stack;
import org.randomcodemonkey.stacker.service.ApiException;
import org.randomcodemonkey.stacker.service.DockerService;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.randomcodemonkey.stacker.service.StackService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Network listing, creation and attaching a network to a stack. */
@RestController
@RequestMapping("/api/networks")
public class NetworksController {

  /** Request body for creating a network. */
  public record NetworkRequest(String name, String driver) {}

  private final InventoryService inventory;
  private final DockerService docker;
  private final StackService stacks;

  public NetworksController(InventoryService inventory, DockerService docker, StackService stacks) {
    this.inventory = inventory;
    this.docker = docker;
    this.stacks = stacks;
  }

  @GetMapping
  public List<NetworkInfo> list() {
    return inventory.current().networks();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public void create(@RequestBody NetworkRequest request) {
    if (request.name() == null || request.name().isBlank()) {
      throw ApiException.badRequest("network name is required");
    }
    docker.createNetwork(request.name().strip(), request.driver());
    inventory.refreshAsync();
    inventory.refreshNetworks();
  }

  /** Declares the network in the stack and attaches its services to it. */
  @PostMapping("/{name}/stacks/{stack}")
  public Stack addToStack(@PathVariable String name, @PathVariable String stack) {
    Stack updated = stacks.addNetwork(stack, name);
    inventory.refreshAsync();
    return updated;
  }
}
