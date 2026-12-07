package org.randomcodemonkey.stacker.controller;

import java.util.List;
import org.randomcodemonkey.stacker.model.VolumeInfo;
import org.randomcodemonkey.stacker.service.ApiException;
import org.randomcodemonkey.stacker.service.DockerService;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Volume listing, creation and removal. */
@RestController
@RequestMapping("/api/volumes")
public class VolumesController {

  /** Request body for creating a volume. */
  public record VolumeRequest(String name) {}

  private final InventoryService inventory;
  private final DockerService docker;

  public VolumesController(InventoryService inventory, DockerService docker) {
    this.inventory = inventory;
    this.docker = docker;
  }

  @GetMapping
  public List<VolumeInfo> list() {
    return inventory.current().volumes();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public void create(@RequestBody VolumeRequest request) {
    if (request.name() == null || request.name().isBlank()) {
      throw ApiException.badRequest("volume name is required");
    }
    docker.createVolume(request.name().strip());
    inventory.refreshAsync();
  }

  @DeleteMapping("/{name}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable String name) {
    docker.removeVolume(name);
    inventory.refreshAsync();
  }
}
