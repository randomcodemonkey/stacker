package org.randomcodemonkey.stacker.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.model.Stack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Writes a compose stack from a running container's inspect data. */
@Service
public class ContainerAdoption {

  private static final Logger LOGGER = LoggerFactory.getLogger(ContainerAdoption.class);
  private static final Pattern INVALID = Pattern.compile("[^a-z0-9_.-]+");
  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  private final DockerCli docker;
  private final StackService stacks;
  private final ObjectMapper mapper;

  public ContainerAdoption(
      DockerCli docker, StackService stacks, @Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.docker = docker;
    this.stacks = stacks;
    this.mapper = mapper;
  }

  /**
   * Creates a stack definition that reproduces the container: image, environment, published ports,
   * bind and named-volume mounts, restart policy and host networking. The container itself is left
   * running, so it has to be stopped before the stack can bind the same ports.
   */
  public Stack create(String reference, String name) {
    JsonNode container = inspect(reference);
    String containerName = name(container);
    String stackName = name == null || name.isBlank() ? deriveName(containerName) : name;
    Service service = service(container, serviceName(containerName));
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("services", Map.of(serviceName(containerName), service.spec()));
    if (!service.volumes().isEmpty()) {
      document.put("volumes", service.volumes());
    }
    Stack stack = stacks.create(stackName, dump(document), Map.of());
    LOGGER.info("Created stack {} from container {}", stack.name(), containerName);
    return stack;
  }

  /** Adds the container as one more service of an existing stack. */
  public Stack addTo(String reference, String stackName) {
    JsonNode container = inspect(reference);
    String containerName = name(container);
    String serviceName = serviceName(containerName);
    Stack stack = stacks.get(stackName);
    Map<String, Object> document = parse(stack.yaml());
    if (!(document.get("services") instanceof Map<?, ?> existing)) {
      throw ApiException.badRequest("stack " + stackName + " has no services");
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> services = (Map<String, Object>) existing;
    if (services.containsKey(serviceName)) {
      throw ApiException.conflict(
          "stack " + stackName + " already has a service called " + serviceName);
    }
    Service service = service(container, serviceName);
    services.put(serviceName, service.spec());
    if (!service.volumes().isEmpty()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> volumes =
          document.get("volumes") instanceof Map<?, ?> declared
              ? (Map<String, Object>) declared
              : new LinkedHashMap<>();
      volumes.putAll(service.volumes());
      document.put("volumes", volumes);
    }
    Stack updated = stacks.update(stackName, dump(document), null);
    LOGGER.info("Added container {} to stack {}", containerName, stackName);
    return updated;
  }

  private JsonNode inspect(String reference) {
    DockerCli.ExecResult result =
        docker.exec(List.of("inspect", reference), Map.of(), TIMEOUT);
    if (!result.ok()) {
      throw ApiException.notFound("container " + reference + " not found");
    }
    try {
      return mapper.readTree(result.stdout()).path(0);
    } catch (RuntimeException e) {
      throw new ApiException(502, "cannot read docker inspect output: " + e.getMessage());
    }
  }

  private Service service(JsonNode container, String name) {
    JsonNode config = container.path("Config");
    JsonNode host = container.path("HostConfig");

    Map<String, Object> spec = new LinkedHashMap<>();
    spec.put("image", config.path("Image").asText());

    List<String> environment = strings(config.path("Env"));
    if (!environment.isEmpty()) {
      spec.put("environment", environment);
    }
    List<String> ports = ports(host.path("PortBindings"));
    if (!ports.isEmpty()) {
      spec.put("ports", ports);
    }

    Map<String, Object> declaredVolumes = new LinkedHashMap<>();
    List<String> volumes = new ArrayList<>();
    for (JsonNode mount : container.path("Mounts")) {
      String type = mount.path("Type").asText();
      String target = mount.path("Destination").asText();
      String mode = mount.path("RW").asBoolean(true) ? "" : ":ro";
      if ("bind".equals(type) && !mount.path("Source").asText().isBlank()) {
        volumes.add(mount.path("Source").asText() + ":" + target + mode);
      } else if ("volume".equals(type) && !mount.path("Name").asText().isBlank()) {
        String volume = mount.path("Name").asText();
        volumes.add(volume + ":" + target + mode);
        declaredVolumes.put(volume, Map.of("external", true));
      }
    }
    if (!volumes.isEmpty()) {
      spec.put("volumes", volumes);
    }

    String restart = host.path("RestartPolicy").path("Name").asText("");
    if (!restart.isBlank() && !"no".equals(restart)) {
      spec.put("restart", restart);
    }
    if ("host".equals(host.path("NetworkMode").asText(""))) {
      spec.put("network_mode", "host");
    }
    String user = config.path("User").asText("");
    if (!user.isBlank()) {
      spec.put("user", user);
    }
    String workingDirectory = config.path("WorkingDir").asText("");
    if (!workingDirectory.isBlank()) {
      spec.put("working_dir", workingDirectory);
    }

    return new Service(spec, declaredVolumes);
  }

  private static Map<String, Object> parse(String yaml) {
    Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
    if (loaded instanceof Map<?, ?> document) {
      @SuppressWarnings("unchecked")
      Map<String, Object> map = (Map<String, Object>) document;
      return map;
    }
    throw ApiException.badRequest("stack yaml is not a mapping");
  }

  private static String dump(Map<String, Object> document) {
    DumperOptions options = new DumperOptions();
    options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
    options.setIndent(2);
    return new Yaml(options).dump(document);
  }

  /** A compose service plus the named volumes it declares. */
  private record Service(Map<String, Object> spec, Map<String, Object> volumes) {}

  private static List<String> ports(JsonNode bindings) {
    List<String> ports = new ArrayList<>();
    for (Map.Entry<String, JsonNode> entry : bindings.properties()) {
      String[] parts = entry.getKey().split("/");
      String containerPort = parts[0];
      String proto = parts.length > 1 && !"tcp".equals(parts[1]) ? "/" + parts[1] : "";
      for (JsonNode binding : entry.getValue()) {
        String hostPort = binding.path("HostPort").asText("");
        if (hostPort.isBlank()) {
          continue;
        }
        String hostIp = binding.path("HostIp").asText("");
        String address =
            hostIp.isBlank() || "0.0.0.0".equals(hostIp) || "::".equals(hostIp) ? "" : hostIp + ":";
        ports.add(address + hostPort + ":" + containerPort + proto);
      }
    }
    return ports;
  }

  private static List<String> strings(JsonNode array) {
    List<String> values = new ArrayList<>();
    for (JsonNode value : array) {
      values.add(value.asText());
    }
    return values;
  }

  private static String name(JsonNode container) {
    return container.path("Name").asText("").replaceFirst("^/", "");
  }

  private static String deriveName(String containerName) {
    String name = INVALID.matcher(containerName.toLowerCase()).replaceAll("-");
    name = name.replaceAll("^-+", "").replaceAll("-+$", "");
    if (name.isEmpty()) {
      name = "adopted";
    }
    return name.length() > 32 ? name.substring(0, 32) : name;
  }

  private static String serviceName(String containerName) {
    String name = INVALID.matcher(containerName.toLowerCase()).replaceAll("-");
    name = name.replaceAll("^-+", "").replaceAll("-+$", "");
    return name.isEmpty() ? "app" : name;
  }
}
