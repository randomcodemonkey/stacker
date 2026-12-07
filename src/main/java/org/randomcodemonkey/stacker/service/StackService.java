package org.randomcodemonkey.stacker.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.model.Stack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Stack definitions and the compose operations on them. */
@Service
public class StackService {

  private static final Logger LOGGER = LoggerFactory.getLogger(StackService.class);
  private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
  private static final Pattern NETWORK = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,199}");
  private static final String HOST_GATEWAY = "host.docker.internal:host-gateway";
  private static final Duration PULL_TIMEOUT = Duration.ofMinutes(20);

  /** One service declared in a compose file. */
  public record ServiceSpec(String name, String image, String pullPolicy) {

    /** True when compose never fetches this image: it is built or tagged on the host. */
    public boolean localImage() {
      return "never".equals(pullPolicy) || "build".equals(pullPolicy);
    }
  }

  private final StateStore store;
  private final DockerCli docker;
  private final EnvService envService;
  private final Map<String, List<ServiceSpec>> serviceCache = new ConcurrentHashMap<>();

  public StackService(StateStore store, DockerCli docker, EnvService envService) {
    this.store = store;
    this.docker = docker;
    this.envService = envService;
  }

  /** Compose project name for a stack. Keeps managed projects apart from hand written ones. */
  public static String project(String name) {
    return "stacker-" + name;
  }

  public List<Stack> list() {
    return store.read(state -> List.copyOf(state.stacks));
  }

  public Stack get(String name) {
    return store
        .read(state -> state.stacks.stream().filter(stack -> stack.name().equals(name)).findFirst())
        .orElseThrow(() -> ApiException.notFound("stack " + name + " not found"));
  }

  public Stack create(String name, String yaml, Map<String, String> env) {
    String cleanName = validateName(name);
    validateYaml(yaml);
    Map<String, String> cleanEnv = cleanEnv(env);
    String now = Instant.now().toString();
    Stack stack = new Stack(cleanName, cleanYaml(yaml), cleanEnv, now, now, null, null);
    store.mutate(
        state -> {
          if (state.stacks.stream().anyMatch(existing -> existing.name().equals(cleanName))) {
            throw ApiException.conflict("stack " + cleanName + " already exists");
          }
          state.stacks.add(stack);
        });
    LOGGER.info("Created stack {}", cleanName);
    return stack;
  }

  public Stack update(String name, String yaml, Map<String, String> env) {
    if (yaml != null) {
      validateYaml(yaml);
    }
    Stack existing = get(name);
    Stack updated =
        new Stack(
            existing.name(),
            yaml == null ? existing.yaml() : cleanYaml(yaml),
            env == null ? existing.env() : cleanEnv(env),
            existing.createdAt(),
            Instant.now().toString(),
            existing.deployedAt(),
            existing.deployedDigest());
    store.mutate(
        state -> {
          for (int i = 0; i < state.stacks.size(); i++) {
            if (state.stacks.get(i).name().equals(name)) {
              state.stacks.set(i, updated);
            }
          }
        });
    return updated;
  }

  /** Network names the stack declares, as docker names them once compose creates them. */
  public List<String> networks(Stack stack) {
    try {
      Object loaded = parse(stack.yaml());
      if (!(loaded instanceof Map<?, ?> document)) {
        return List.of();
      }
      Map<?, ?> services =
          document.get("services") instanceof Map<?, ?> declared ? declared : Map.of();
      return networkNames(document, services, project(stack.name()));
    } catch (RuntimeException e) {
      return List.of();
    }
  }

  /**
   * Declares an existing docker network in the stack and attaches its services to it. A service
   * that had no networks of its own keeps the project's default network, so nothing loses the
   * network it is already on.
   */
  public Stack addNetwork(String name, String network) {
    Stack stack = get(name);
    String clean = validateNetworkName(network);
    String project = project(stack.name());

    Object loaded = parse(stack.yaml());
    if (!(loaded instanceof Map<?, ?> document)) {
      throw ApiException.badRequest("stack " + name + " has no compose mapping");
    }
    Map<String, Object> copy = asMap(document);
    Map<String, Object> declared =
        copy.get("networks") instanceof Map<?, ?> existing
            ? asMap(existing)
            : new LinkedHashMap<>();
    if (!declared.containsKey(clean)) {
      declared.put(clean, Map.of("external", true));
    }
    copy.put("networks", declared);

    if (document.get("services") instanceof Map<?, ?> services) {
      for (Object service : services.values()) {
        // The parsed service maps are the ones that get dumped, so edit them in place.
        if (!(service instanceof Map<?, ?>)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> spec = (Map<String, Object>) service;
        if (spec.containsKey("network_mode")) {
          continue;
        }
        Object declaredForService = spec.get("networks");
        if (declaredForService instanceof List<?> list) {
          List<Object> merged = new ArrayList<>(list);
          if (!merged.contains(clean)) {
            merged.add(clean);
          }
          spec.put("networks", merged);
        } else if (declaredForService instanceof Map<?, ?> map) {
          Map<String, Object> merged = new LinkedHashMap<>(asMap(map));
          merged.put(clean, null);
          spec.put("networks", merged);
        } else {
          // No networks yet: the service sits on compose's default network, which it keeps.
          spec.put("networks", List.of("default", clean));
        }
      }
    }

    Stack updated = update(name, dump(copy), null);
    LOGGER.info("Added network {} to stack {}", clean, name);
    return updated;
  }

  public static String validateNetworkName(String name) {
    if (name == null || !NETWORK.matcher(name).matches()) {
      throw ApiException.badRequest("invalid network name: " + name);
    }
    return name;
  }

  public void remove(String name) {
    Stack stack = get(name);
    writeComposeFile(stack);
    docker.execChecked(compose(stack, "down", "--remove-orphans"), PULL_TIMEOUT);
    store.mutate(state -> state.stacks.removeIf(existing -> existing.name().equals(name)));
    deleteRunDirectory(name);
    LOGGER.info("Removed stack {}", name);
  }

  /** Pulls images and (re)creates the stack, recording the deployed yaml digest. */
  public void up(String name) {
    Stack stack = get(name);
    writeComposeFile(stack);
    docker.exec(compose(stack, "pull", "--quiet", "--ignore-pull-failures"), PULL_TIMEOUT);
    deploy(stack);
  }

  /**
   * Starts one stack that is not running, without pulling. Returns false when it already runs, so
   * boot never restarts a working stack.
   */
  public boolean autoStart(String name) {
    Stack stack = get(name);
    if (isRunning(stack)) {
      return false;
    }
    writeComposeFile(stack);
    deploy(stack);
    LOGGER.info("Auto-started stack {}", name);
    return true;
  }

  /** Starts every stopped stack; failures on one stack do not stop the others. */
  public List<String> startStopped() {
    List<String> started = new ArrayList<>();
    for (Stack stack : store.read(state -> List.copyOf(state.stacks))) {
      try {
        if (autoStart(stack.name())) {
          started.add(stack.name());
        }
      } catch (RuntimeException e) {
        LOGGER.warn("Auto-start of {} failed: {}", stack.name(), e.getMessage());
      }
    }
    return started;
  }

  private boolean isRunning(Stack stack) {
    DockerCli.ExecResult result =
        docker.exec(
            List.of(
                "ps",
                "-q",
                "--filter",
                "label=com.docker.compose.project=" + project(stack.name())),
            Map.of(),
            Duration.ofSeconds(15));
    return result.ok() && !result.stdout().isBlank();
  }

  private void deploy(Stack stack) {
    docker.execChecked(compose(stack, "up", "-d", "--remove-orphans"), PULL_TIMEOUT);

    String digest = digest(stack.yaml());
    String now = Instant.now().toString();
    store.mutate(
        state ->
            state.stacks.replaceAll(
                existing ->
                    existing.name().equals(stack.name())
                        ? new Stack(
                            existing.name(),
                            existing.yaml(),
                            existing.env(),
                            existing.createdAt(),
                            existing.updatedAt(),
                            now,
                            digest)
                        : existing));
    LOGGER.info("Started stack {}", stack.name());
  }

  public void restart(String name) {
    Stack stack = get(name);
    writeComposeFile(stack);
    docker.execChecked(compose(stack, "restart"), PULL_TIMEOUT);
  }

  public void stop(String name) {
    Stack stack = get(name);
    writeComposeFile(stack);
    docker.execChecked(compose(stack, "stop"), PULL_TIMEOUT);
  }

  /** Command prefix for {@code docker compose} scoped to a stack. */
  public List<String> composeArgs(String name, String... args) {
    List<String> argv =
        new ArrayList<>(
            List.of(
                "compose",
                "-p",
                project(name),
                "-f",
                composeFile(name).toString()));
    argv.addAll(List.of(args));
    return argv;
  }

  /** Writes the compose file and its generated .env, and returns the stack. */
  public Stack prepare(String name) {
    Stack stack = get(name);
    writeComposeFile(stack);
    return stack;
  }

  /** Stack environment with the global variables merged in (stack wins). */
  public Map<String, String> processEnv(Stack stack) {
    Map<String, String> env = new LinkedHashMap<>(envService.list());
    env.putAll(stack.env());
    return env;
  }

  /** Services declared in the stack's compose file, cached by yaml digest. */
  public List<ServiceSpec> services(Stack stack) {
    return serviceCache.computeIfAbsent(digest(stack.yaml()), key -> parseServices(stack.yaml()));
  }

  public Path composeFile(String name) {
    return store.dataDirectory().resolve("run").resolve(name).resolve("compose.yaml");
  }

  private void writeComposeFile(Stack stack) {
    Path file = composeFile(stack.name());
    try {
      Files.createDirectories(file.getParent());
      writeAtomic(file, withHostGateway(stack.yaml()));
      // Compose reads .env from the compose file's directory for ${VAR} interpolation. Keeping
      // the variables in a file instead of the docker process environment means a stack cannot
      // break the CLI itself (PATH, DOCKER_HOST, ...).
      writeAtomic(file.resolveSibling(".env"), dotenv(stack));
    } catch (IOException e) {
      throw new UncheckedIOException("cannot write compose file for stack " + stack.name(), e);
    }
  }

  /**
   * Hands every service the host as {@code host.docker.internal} so it can reach services running
   * on the docker host. A service that brings its own extra_hosts keeps them.
   */
  private static String withHostGateway(String yaml) {
    Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
    if (!(loaded instanceof Map<?, ?> document)
        || !(document.get("services") instanceof Map<?, ?> services)) {
      return yaml;
    }
    boolean changed = false;
    for (Object service : services.values()) {
      if (service instanceof Map<?, ?> entry && !entry.containsKey("extra_hosts")) {
        @SuppressWarnings("unchecked")
        Map<String, Object> spec = (Map<String, Object>) entry;
        spec.put("extra_hosts", List.of(HOST_GATEWAY));
        changed = true;
      }
    }
    if (!changed) {
      return yaml;
    }
    DumperOptions options = new DumperOptions();
    options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
    options.setIndent(2);
    return new Yaml(options).dump(document);
  }

  private static void writeAtomic(Path file, String content) throws IOException {
    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
    Files.writeString(tmp, content, StandardCharsets.UTF_8);
    Files.move(
        tmp,
        file,
        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
  }

  /** Serializes the merged environment as a compose .env file. */
  String dotenv(Stack stack) {
    StringBuilder result = new StringBuilder();
    processEnv(stack)
        .forEach(
            (key, value) ->
                result.append(key).append('=').append(dotenvValue(value)).append('\n'));
    return result.toString();
  }

  static String dotenvValue(String value) {
    if (value == null || value.isEmpty()) {
      return "";
    }
    boolean plain =
        value.chars()
            .allMatch(
                character ->
                    Character.isLetterOrDigit(character) || "_-.,:/@%+=".indexOf(character) >= 0);
    if (plain) {
      return value;
    }
    // Single quotes disable compose interpolation, so a value containing $, spaces or a #
    // stays literal.
    return "'" + value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'";
  }

  private void deleteRunDirectory(String name) {
    Path directory = store.dataDirectory().resolve("run").resolve(name);
    try (var paths = Files.walk(directory)) {
      paths
          .sorted(java.util.Comparator.reverseOrder())
          .forEach(
              path -> {
                try {
                  Files.deleteIfExists(path);
                } catch (IOException e) {
                  LOGGER.warn("cannot delete {}: {}", path, e.getMessage());
                }
              });
    } catch (IOException e) {
      LOGGER.warn("cannot clean run directory for {}: {}", name, e.getMessage());
    }
  }

  private List<String> compose(Stack stack, String... args) {
    return composeArgs(stack.name(), args);
  }

  public static String validateName(String name) {
    if (name == null || !NAME.matcher(name).matches()) {
      throw ApiException.badRequest(
          "stack name must be 1-32 characters of lowercase letters, digits, '-' or '_'");
    }
    return name;
  }

  public static void validateYaml(String yaml) {
    if (yaml == null || yaml.isBlank()) {
      throw ApiException.badRequest("compose yaml is required");
    }
    Object root;
    try {
      root = parse(yaml);
    } catch (RuntimeException e) {
      throw ApiException.badRequest("invalid compose yaml: " + e.getMessage());
    }
    if (!(root instanceof Map<?, ?> map)) {
      throw ApiException.badRequest("compose file must be a mapping");
    }
    if (!(map.get("services") instanceof Map<?, ?> services) || services.isEmpty()) {
      throw ApiException.badRequest("compose file must declare at least one service under 'services'");
    }
  }

  private static List<ServiceSpec> parseServices(String yaml) {
    List<ServiceSpec> specs = new ArrayList<>();
    Object root = parse(yaml);
    if (root instanceof Map<?, ?> map && map.get("services") instanceof Map<?, ?> services) {
      services.forEach(
          (key, value) -> {
            if (value instanceof Map<?, ?> service && service.get("image") instanceof String image) {
              String policy = service.get("pull_policy") instanceof String declared ? declared : "";
              specs.add(new ServiceSpec(String.valueOf(key), image, policy));
            }
          });
    }
    return List.copyOf(specs);
  }

  private static Object parse(String yaml) {
    LoaderOptions options = new LoaderOptions();
    options.setCodePointLimit(2_000_000);
    return new Yaml(new SafeConstructor(options)).load(yaml);
  }

  private static List<String> networkNames(
      Map<?, ?> document, Map<?, ?> services, String project) {
    java.util.Set<String> names = new java.util.LinkedHashSet<>();
    if (document.get("networks") instanceof Map<?, ?> declared) {
      declared.forEach(
          (key, value) -> {
            Map<?, ?> spec = value instanceof Map<?, ?> map ? map : Map.of();
            if (spec.get("name") instanceof String custom) {
              names.add(custom);
            } else if (Boolean.TRUE.equals(spec.get("external"))) {
              // An external network is used by the name docker already gave it.
              names.add(String.valueOf(key));
            } else {
              names.add(project + "_" + key);
            }
          });
    }
    // A service may name a network that is not declared at the top level (compose's
    // implicit default, or an external name): count it under its docker name.
    java.util.Set<Object> declaredKeys = new java.util.HashSet<>();
    if (document.get("networks") instanceof Map<?, ?> top) {
      declaredKeys.addAll(top.keySet());
    }
    for (Object service : services.values()) {
      if (!(service instanceof Map<?, ?> spec)) {
        continue;
      }
      Object mine = spec.get("networks");
      Iterable<?> entries =
          mine instanceof List<?> list
              ? list
              : mine instanceof Map<?, ?> map ? map.keySet() : List.of();
      for (Object entry : entries) {
        String value = String.valueOf(entry);
        if (!declaredKeys.contains(entry)) {
          names.add(value.startsWith(project + "_") ? value : project + "_" + value);
        }
      }
    }

    boolean onDefault =
        services.values().stream()
            .anyMatch(
                service ->
                    service instanceof Map<?, ?> spec
                        && !spec.containsKey("networks")
                        && !spec.containsKey("network_mode"));
    if (onDefault) {
      names.add(project + "_default");
    }
    return List.copyOf(names);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> asMap(Map<?, ?> map) {
    return new LinkedHashMap<>((Map<String, Object>) map);
  }

  private static String dump(Map<String, Object> document) {
    DumperOptions options = new DumperOptions();
    options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
    options.setIndent(2);
    return new Yaml(options).dump(document);
  }

  private static String cleanYaml(String yaml) {
    return yaml.strip() + "\n";
  }

  private static Map<String, String> cleanEnv(Map<String, String> env) {
    Map<String, String> clean = new LinkedHashMap<>();
    if (env != null) {
      env.forEach(
          (key, value) -> {
            EnvService.validateKey(key);
            clean.put(key, value == null ? "" : value);
          });
    }
    return clean;
  }

  public static String digest(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
