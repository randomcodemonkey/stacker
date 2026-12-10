package org.randomcodemonkey.stacker.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.docker.DockerException;
import org.randomcodemonkey.stacker.model.ContainerInfo;
import org.randomcodemonkey.stacker.model.ImageInfo;
import org.randomcodemonkey.stacker.model.NetworkInfo;
import org.randomcodemonkey.stacker.model.Snapshot;
import org.randomcodemonkey.stacker.model.Stack;
import org.randomcodemonkey.stacker.model.StackView;
import org.randomcodemonkey.stacker.model.VolumeInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Builds the docker inventory (stacks, containers, images, volumes) and pushes it to SSE clients. */
@Service
public class InventoryService {

  private static final Logger LOGGER = LoggerFactory.getLogger(InventoryService.class);
  private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};
  private static final TypeReference<List<Map<String, Object>>> JSON_ARRAY = new TypeReference<>() {};
  private static final Pattern ANONYMOUS_VOLUME = Pattern.compile("[0-9a-f]{64}");
  private static final Duration LIST_TIMEOUT = Duration.ofSeconds(20);

  private final DockerCli docker;
  private final StackService stacks;
  private final StateStore store;
  private final ImageUpdateChecker imageChecker;
  private final EventStream events;
  private final ObjectMapper mapper;
  private final Object lock = new Object();

  private Snapshot snapshot;
  private long snapshotVersion = -1;
  private volatile Map<String, Usage> statsCache = Map.of();
  private volatile List<VolumeRow> volumeCache = List.of();
  private volatile List<NetworkRow> networkCache = List.of();

  public InventoryService(
      DockerCli docker,
      StackService stacks,
      StateStore store,
      ImageUpdateChecker imageChecker,
      EventStream events,
      @Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.docker = docker;
    this.stacks = stacks;
    this.store = store;
    this.imageChecker = imageChecker;
    this.events = events;
    this.mapper = mapper;
  }

  /** Refreshes the slow usage numbers out of band, so a snapshot build stays cheap. */
  @Scheduled(initialDelayString = "0", fixedDelayString = "${stacker.stats-ms:5000}")
  public void refreshStats() {
    try {
      statsCache = readUsage();
    } catch (RuntimeException e) {
      LOGGER.debug("docker stats failed: {}", e.getMessage());
    }
  }

  /** Volume sizes need `docker system df`, which is slow; a 30 second cache is plenty. */
  @Scheduled(initialDelayString = "0", fixedDelayString = "${stacker.volumes-ms:30000}")
  public void refreshVolumes() {
    try {
      volumeCache = readVolumes();
    } catch (RuntimeException e) {
      LOGGER.debug("docker system df failed: {}", e.getMessage());
    }
  }

  /** Networks change rarely; read them and their subnets on their own timer. */
  @Scheduled(initialDelayString = "0", fixedDelayString = "${stacker.networks-ms:30000}")
  public void refreshNetworks() {
    try {
      networkCache = readNetworks();
    } catch (RuntimeException e) {
      LOGGER.debug("docker network list failed: {}", e.getMessage());
    }
  }

  /**
   * Rebuilds the snapshot. Serialized: a caller that arrives while a build is running waits for it
   * and then rebuilds, so a request never sees the state before a mutation it just made.
   */
  @Scheduled(initialDelayString = "0", fixedDelayString = "${stacker.refresh-ms:5000}")
  public void refresh() {
    Snapshot fresh;
    synchronized (lock) {
      long version = store.version();
      try {
        fresh = build();
        snapshot = fresh;
        snapshotVersion = version;
      } catch (RuntimeException e) {
        LOGGER.warn("inventory refresh failed: {}", e.getMessage());
        return;
      }
    }
    events.broadcast("snapshot", fresh);
  }

  /** Kicks off a refresh without making the caller wait for docker commands. */
  public void refreshAsync() {
    Thread.ofVirtual().start(this::refresh);
  }

  /** The latest snapshot; built synchronously when the timer has not run yet. */
  public Snapshot current() {
    synchronized (lock) {
      if (snapshot == null || snapshotVersion != store.version()) {
        long version = store.version();
        snapshot = build();
        snapshotVersion = version;
      }
      return snapshot;
    }
  }

  public List<StackView> stackViews() {
    return current().stacks();
  }

  private Snapshot build() {
    List<String> errors = new ArrayList<>();
    List<Stack> definitions = stacks.list();

    List<ContainerInfo> containers = containers(statsCache, errors);

    Map<String, List<ContainerInfo>> byProject = new HashMap<>();
    for (ContainerInfo container : containers) {
      if (container.project() != null) {
        byProject.computeIfAbsent(container.project(), key -> new ArrayList<>()).add(container);
      }
    }

    List<StackView> views = new ArrayList<>();
    for (Stack stack : definitions) {
      views.add(
          view(
              stack,
              byProject.getOrDefault(StackService.project(stack.name()), List.of()),
              errors));
    }

    List<ImageInfo> images = images(views, errors);
    List<VolumeInfo> volumes = volumes(definitions);
    List<NetworkInfo> networks = networks(definitions, containers);

    return new Snapshot(
        Instant.now().toString(),
        errors.isEmpty() ? null : String.join("; ", errors),
        views,
        containers,
        images,
        volumes,
        networks);
  }

  private StackView view(Stack stack, List<ContainerInfo> containers, List<String> errors) {
    String digest = StackService.digest(stack.yaml());
    boolean deployed = stack.deployedAt() != null && stack.deployedDigest() != null;
    boolean yamlModified = deployed && !digest.equals(stack.deployedDigest());
    List<String> imageRefs =
        stacks.services(stack).stream().map(StackService.ServiceSpec::image).distinct().toList();
    Map<String, String> imageByService = new HashMap<>();
    for (StackService.ServiceSpec service : stacks.services(stack)) {
      imageByService.put(service.name(), service.image());
    }
    boolean newImage =
        deployed
            && (imageRefs.stream().anyMatch(imageChecker::updateAvailable)
                || containers.stream()
                    .anyMatch(
                        container ->
                            imageChecker.stale(
                                imageByService.get(container.service()), container.imageId())));
    long running = containers.stream().filter(container -> "running".equals(container.state())).count();

    String status;
    if (!deployed) {
      status = "not-deployed";
    } else if (yamlModified) {
      status = "modified";
    } else if (newImage) {
      status = "update-available";
    } else if (containers.isEmpty() || running == 0) {
      status = "stopped";
    } else if (running < containers.size()) {
      status = "degraded";
    } else {
      status = "up-to-date";
    }

    return new StackView(
        stack.name(),
        StackService.project(stack.name()),
        status,
        deployed,
        yamlModified,
        newImage,
        (int) running,
        containers.size(),
        stacks.services(stack).stream().map(StackService.ServiceSpec::name).toList(),
        imageRefs,
        stack.env(),
        containers,
        stack.createdAt(),
        stack.updatedAt(),
        stack.deployedAt(),
        errors.isEmpty() ? null : errors.get(0));
  }

  private List<ContainerInfo> containers(Map<String, Usage> usage, List<String> errors) {
    List<ContainerInfo> result = new ArrayList<>();
    DockerCli.ExecResult list;
    try {
      list = docker.exec(List.of("ps", "-a", "--format", "{{json .}}"), Map.of(), LIST_TIMEOUT);
    } catch (DockerException e) {
      errors.add(e.getMessage());
      return result;
    }
    if (!list.ok()) {
      errors.add("docker ps failed: " + list.stderr().strip());
      return result;
    }
    for (String line : list.stdout().lines().toList()) {
      Map<String, Object> row = read(line);
      if (row == null) {
        continue;
      }
      String id = text(row.get("ID"));
      Map<String, String> labels = labels(row.get("Labels"));
      Usage used = usage.getOrDefault(id, Usage.EMPTY);
      result.add(
          new ContainerInfo(
              id,
              text(row.get("Names")),
              text(row.get("Image")),
              labels.get("com.docker.compose.image"),
              text(row.get("State")),
              text(row.get("Status")),
              text(row.get("CreatedAt")),
              text(row.get("Ports")),
              labels.get("com.docker.compose.project"),
              labels.get("com.docker.compose.service"),
              used.cpuPercent(),
              used.memoryBytes(),
              used.memoryLimitBytes(),
              used.memoryPercent()));
    }
    return result;
  }

  private Map<String, Usage> readUsage() {
    Map<String, Usage> result = new HashMap<>();
    DockerCli.ExecResult stats;
    try {
      stats =
          docker.exec(
              List.of("stats", "--no-stream", "--format", "{{json .}}"),
              Map.of(),
              Duration.ofSeconds(30));
    } catch (DockerException e) {
      return result;
    }
    if (!stats.ok()) {
      return result;
    }
    for (String line : stats.stdout().lines().toList()) {
      Map<String, Object> row = read(line);
      if (row == null) {
        continue;
      }
      String[] memory = text(row.get("MemUsage")).split("/");
      long used = parseSize(memory.length > 0 ? memory[0] : "");
      long limit = parseSize(memory.length > 1 ? memory[1] : "");
      result.put(
          text(row.get("ID")),
          new Usage(
              parsePercent(text(row.get("CPUPerc"))),
              used,
              limit,
              parsePercent(text(row.get("MemPerc")))));
    }
    return result;
  }

  private List<ImageInfo> images(List<StackView> views, List<String> errors) {
    Map<String, List<String>> refToStacks = new LinkedHashMap<>();
    for (StackView view : views) {
      for (String ref : view.imageRefs()) {
        refToStacks
            .computeIfAbsent(normalizeImage(ref), key -> new ArrayList<>())
            .add(view.name());
      }
    }

    List<ImageInfo> result = new ArrayList<>();
    DockerCli.ExecResult list;
    try {
      list = docker.exec(List.of("images", "--format", "{{json .}}"), Map.of(), LIST_TIMEOUT);
    } catch (DockerException e) {
      errors.add(e.getMessage());
      return result;
    }
    if (!list.ok()) {
      errors.add("docker images failed: " + list.stderr().strip());
      return result;
    }
    for (String line : list.stdout().lines().toList()) {
      Map<String, Object> row = read(line);
      if (row == null) {
        continue;
      }
      String repository = text(row.get("Repository"));
      String tag = text(row.get("Tag"));
      String ref =
          "<none>".equals(repository) || "<none>".equals(tag)
              ? "<none>"
              : repository + ":" + tag;
      List<String> usedBy =
          new ArrayList<>(
              new LinkedHashSet<>(refToStacks.getOrDefault(normalizeImage(ref), List.of())));
      result.add(
          new ImageInfo(
              text(row.get("ID")),
              repository,
              tag,
              ref,
              text(row.get("Size")),
              text(row.get("CreatedAt")),
              usedBy));
    }
    result.sort((a, b) -> a.ref().compareToIgnoreCase(b.ref()));
    return result;
  }

  private List<VolumeInfo> volumes(List<Stack> definitions) {
    Map<String, String> projectToStack = new HashMap<>();
    for (Stack stack : definitions) {
      projectToStack.put(StackService.project(stack.name()), stack.name());
    }

    List<VolumeInfo> result = new ArrayList<>();
    for (VolumeRow row : volumeCache) {
      result.add(
          new VolumeInfo(
              row.name(),
              row.driver(),
              row.size(),
              row.mountpoint(),
              row.project(),
              projectToStack.get(row.project()),
              row.links()));
    }
    result.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
    return result;
  }

  private List<NetworkInfo> networks(List<Stack> definitions, List<ContainerInfo> containers) {
    Map<String, String> projectToStack = new HashMap<>();
    Map<String, String> stackOfContainer = new HashMap<>();
    for (Stack stack : definitions) {
      projectToStack.put(StackService.project(stack.name()), stack.name());
    }
    for (ContainerInfo container : containers) {
      String stack = projectToStack.get(container.project());
      if (stack != null) {
        stackOfContainer.put(container.name(), stack);
      }
    }

    Map<String, List<String>> byStack = new HashMap<>();
    for (Stack stack : definitions) {
      for (String network : stacks.networks(stack)) {
        byStack.computeIfAbsent(network, key -> new ArrayList<>()).add(stack.name());
      }
    }
    List<NetworkInfo> result = new ArrayList<>();
    for (NetworkRow row : networkCache) {
      // Declared by a stack, or used by a container that belongs to one.
      java.util.Set<String> members =
          new java.util.LinkedHashSet<>(byStack.getOrDefault(row.name(), List.of()));
      for (String container : row.containers()) {
        String stack = stackOfContainer.get(container);
        if (stack != null) {
          members.add(stack);
        }
      }
      List<String> usedBy = new ArrayList<>(members);
      usedBy.sort(String::compareToIgnoreCase);
      result.add(
          new NetworkInfo(
              row.id(),
              row.name(),
              row.driver(),
              row.scope(),
              row.subnet(),
              row.internal(),
              usedBy,
              row.containers()));
    }
    result.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
    return result;
  }

  private List<NetworkRow> readNetworks() {
    DockerCli.ExecResult list =
        docker.exec(List.of("network", "ls", "--format", "{{json .}}"), Map.of(), LIST_TIMEOUT);
    if (!list.ok()) {
      throw new DockerException("docker network ls failed: " + list.stderr().strip());
    }
    List<String> names = new ArrayList<>();
    for (String line : list.stdout().lines().toList()) {
      Map<String, Object> row = read(line);
      if (row != null) {
        names.add(text(row.get("Name")));
      }
    }
    if (names.isEmpty()) {
      return List.of();
    }
    List<String> argv = new ArrayList<>(List.of("network", "inspect"));
    argv.addAll(names);
    DockerCli.ExecResult inspect = docker.exec(argv, Map.of(), LIST_TIMEOUT);
    if (!inspect.ok()) {
      throw new DockerException("docker network inspect failed: " + inspect.stderr().strip());
    }
    List<NetworkRow> rows = new ArrayList<>();
    for (Map<String, Object> row : readArray(inspect.stdout())) {
      String subnet = "";
      if (row.get("IPAM") instanceof Map<?, ?> ipam
          && ipam.get("Config") instanceof List<?> configs
          && !configs.isEmpty()
          && configs.getFirst() instanceof Map<?, ?> config
          && config.get("Subnet") instanceof String value) {
        subnet = value;
      }
      List<String> containers = new ArrayList<>();
      if (row.get("Containers") instanceof Map<?, ?> attached) {
        attached.forEach(
            (key, value) -> {
              if (value instanceof Map<?, ?> container && container.get("Name") instanceof String name) {
                containers.add(name);
              }
            });
      }
      containers.sort(String::compareToIgnoreCase);
      rows.add(
          new NetworkRow(
              text(row.get("Id")),
              text(row.get("Name")),
              "null".equals(text(row.get("Driver"))) ? "" : text(row.get("Driver")),
              text(row.get("Scope")),
              subnet,
              Boolean.TRUE.equals(row.get("Internal")),
              containers));
    }
    return rows;
  }

  private List<VolumeRow> readVolumes() {
    DockerCli.ExecResult list =
        docker.exec(
            List.of("system", "df", "-v", "--format", "{{json .Volumes}}"), Map.of(), LIST_TIMEOUT);
    if (!list.ok()) {
      throw new DockerException("docker system df failed: " + list.stderr().strip());
    }
    List<VolumeRow> rows = new ArrayList<>();
    for (Map<String, Object> row : readArray(list.stdout())) {
      String name = text(row.get("Name"));
      if (ANONYMOUS_VOLUME.matcher(name).matches()) {
        continue;
      }
      Map<String, String> labels = labels(row.get("Labels"));
      rows.add(
          new VolumeRow(
              name,
              text(row.get("Driver")),
              text(row.get("Size")),
              text(row.get("Mountpoint")),
              labels.get("com.docker.compose.project"),
              parseInt(row.get("Links"))));
    }
    return rows;
  }

  private Map<String, Object> read(String line) {
    if (line == null || line.isBlank()) {
      return null;
    }
    try {
      return mapper.readValue(line, JSON_OBJECT);
    } catch (RuntimeException e) {
      LOGGER.debug("cannot parse docker output line: {}", e.getMessage());
      return null;
    }
  }

  private List<Map<String, Object>> readArray(String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return mapper.readValue(json, JSON_ARRAY);
    } catch (RuntimeException e) {
      LOGGER.debug("cannot parse docker output array: {}", e.getMessage());
      return List.of();
    }
  }

  private static Map<String, String> labels(Object value) {
    Map<String, String> result = new HashMap<>();
    if (value instanceof String text && !text.isBlank()) {
      for (String part : text.split(",")) {
        int separator = part.indexOf('=');
        if (separator > 0) {
          result.put(part.substring(0, separator), part.substring(separator + 1));
        }
      }
    }
    return result;
  }

  private static String text(Object value) {
    return value == null ? "" : String.valueOf(value);
  }

  private static double parsePercent(String value) {
    try {
      return Double.parseDouble(value.replace("%", "").strip());
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static int parseInt(Object value) {
    try {
      return Integer.parseInt(String.valueOf(value).strip());
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static final Pattern SIZE = Pattern.compile("([0-9]*\\.?[0-9]+)\\s*([a-zA-Z]*)");

  static long parseSize(String value) {
    var match = SIZE.matcher(value.strip());
    if (!match.matches()) {
      return 0;
    }
    double number = Double.parseDouble(match.group(1));
    String unit = match.group(2).toLowerCase();
    long factor =
        switch (unit) {
          case "b", "" -> 1L;
          case "kb" -> 1000L;
          case "mb" -> 1_000_000L;
          case "gb" -> 1_000_000_000L;
          case "tb" -> 1_000_000_000_000L;
          case "kib" -> 1024L;
          case "mib" -> 1024L * 1024L;
          case "gib" -> 1024L * 1024L * 1024L;
          case "tib" -> 1024L * 1024L * 1024L * 1024L;
          default -> 1L;
        };
    return (long) (number * factor);
  }

  private static String normalizeImage(String ref) {
    if (ref == null || ref.isBlank() || "<none>".equals(ref)) {
      return "";
    }
    if (ref.contains("@")) {
      return ref.substring(0, ref.indexOf('@'));
    }
    int slash = ref.lastIndexOf('/');
    return ref.substring(slash + 1).contains(":") ? ref : ref + ":latest";
  }

  private record Usage(double cpuPercent, long memoryBytes, long memoryLimitBytes, double memoryPercent) {
    static final Usage EMPTY = new Usage(0, 0, 0, 0);
  }

  private record NetworkRow(
      String id,
      String name,
      String driver,
      String scope,
      String subnet,
      boolean internal,
      List<String> containers) {}

  private record VolumeRow(
      String name, String driver, String size, String mountpoint, String project, int links) {}

}
