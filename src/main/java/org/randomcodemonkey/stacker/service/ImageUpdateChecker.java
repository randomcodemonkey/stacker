package org.randomcodemonkey.stacker.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.model.Stack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Compares the local image digest with the registry's for every image a deployed stack uses.
 * Results are cached and refreshed on a timer, so the inventory poller never waits on a registry.
 */
@Service
public class ImageUpdateChecker {

  private static final Logger LOGGER = LoggerFactory.getLogger(ImageUpdateChecker.class);
  private static final Duration REGISTRY_TIMEOUT = Duration.ofSeconds(30);

  private record Entry(boolean update, long checkedAt) {}

  private final DockerCli docker;
  private final StackService stacks;
  private final Map<String, Entry> cache = new ConcurrentHashMap<>();

  public ImageUpdateChecker(DockerCli docker, StackService stacks) {
    this.docker = docker;
    this.stacks = stacks;
  }

  /** True when the registry has a newer digest for the image than the one pulled locally. */
  public boolean updateAvailable(String ref) {
    Entry entry = cache.get(ref);
    return entry != null && entry.update();
  }

  @Scheduled(initialDelayString = "15000", fixedDelayString = "${stacker.image-check-ms:300000}")
  public void refresh() {
    for (Stack stack : stacks.list()) {
      if (stack.deployedAt() == null) {
        continue;
      }
      for (StackService.ServiceSpec service : stacks.services(stack)) {
        if (service.localImage()) {
          // pull_policy never/build: the registry has no say in what this service runs.
          continue;
        }
        try {
          check(service.image());
        } catch (RuntimeException e) {
          LOGGER.debug("image check failed for {}: {}", service.image(), e.getMessage());
        }
      }
    }
  }

  private void check(String ref) {
    if (ref == null || ref.isBlank() || ref.contains("$")) {
      return;
    }
    boolean update = false;
    DockerCli.ExecResult local =
        docker.exec(
            List.of("image", "inspect", ref, "--format", "{{json .RepoDigests}}"), Map.of(), REGISTRY_TIMEOUT);
    if (!local.ok()) {
      // Not pulled locally (or unusable): let the UI offer an update.
      update = true;
    } else {
      DockerCli.ExecResult remote =
          docker.exec(
              List.of(
                  "buildx",
                  "imagetools",
                  "inspect",
                  ref,
                  "--format",
                  "{{json .Manifest.Digest}}"),
              Map.of(),
              REGISTRY_TIMEOUT);
      if (remote.ok()) {
        String digest = remote.stdout().strip().replace("\"", "");
        update = !digest.isEmpty() && !local.stdout().contains(digest);
      }
      // A registry failure is "unknown", so keep the previous verdict instead of reporting an update.
      if (!remote.ok()) {
        cache.put(ref, new Entry(false, System.currentTimeMillis()));
        return;
      }
    }
    cache.put(ref, new Entry(update, System.currentTimeMillis()));
  }
}
