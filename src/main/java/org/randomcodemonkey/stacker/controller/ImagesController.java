package org.randomcodemonkey.stacker.controller;

import java.util.List;
import org.randomcodemonkey.stacker.model.ImageInfo;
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

/** Image listing, pull and removal. */
@RestController
@RequestMapping("/api/images")
public class ImagesController {

  /** Request body for a pull. */
  public record PullRequest(String ref) {}

  private final InventoryService inventory;
  private final DockerService docker;

  public ImagesController(InventoryService inventory, DockerService docker) {
    this.inventory = inventory;
    this.docker = docker;
  }

  @GetMapping
  public List<ImageInfo> list() {
    return inventory.current().images();
  }

  @PostMapping("/pull")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void pull(@RequestBody PullRequest request) {
    if (request.ref() == null || request.ref().isBlank()) {
      throw ApiException.badRequest("image reference is required");
    }
    docker.pullImage(request.ref().strip());
    inventory.refreshAsync();
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(@PathVariable String id) {
    docker.removeImage(id);
    inventory.refreshAsync();
  }
}
