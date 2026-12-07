package org.randomcodemonkey.stacker.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.springframework.stereotype.Service;

/** Container, image and volume operations that are not compose scoped. */
@Service
public class DockerService {

  private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:/@-]{0,199}");
  private static final Pattern VOLUME_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,199}");
  private static final Duration PULL_TIMEOUT = Duration.ofMinutes(20);

  private final DockerCli docker;

  public DockerService(DockerCli docker) {
    this.docker = docker;
  }

  public void stopContainer(String id) {
    docker.execChecked(List.of("stop", reference(id)));
  }

  public void removeContainer(String id) {
    docker.execChecked(List.of("rm", "-f", reference(id)));
  }

  public void pullImage(String ref) {
    docker.execChecked(List.of("pull", reference(ref)), Map.of(), PULL_TIMEOUT);
  }

  public void removeImage(String id) {
    docker.execChecked(List.of("image", "rm", reference(id)));
  }

  public void createVolume(String name) {
    docker.execChecked(List.of("volume", "create", volumeName(name)));
  }

  public void createNetwork(String name, String driver) {
    List<String> argv = new java.util.ArrayList<>(List.of("network", "create"));
    if (driver != null && !driver.isBlank()) {
      argv.add("--driver");
      argv.add(driver.strip());
    }
    argv.add(StackService.validateNetworkName(name));
    docker.execChecked(argv);
  }

  public void removeVolume(String name) {
    docker.execChecked(List.of("volume", "rm", volumeName(name)));
  }

  private static String reference(String value) {
    if (value == null || !REFERENCE.matcher(value).matches()) {
      throw ApiException.badRequest("invalid docker reference: " + value);
    }
    return value;
  }

  private static String volumeName(String value) {
    if (value == null || !VOLUME_NAME.matcher(value).matches()) {
      throw ApiException.badRequest("invalid volume name: " + value);
    }
    return value;
  }
}
