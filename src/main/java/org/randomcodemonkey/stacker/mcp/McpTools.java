package org.randomcodemonkey.stacker.mcp;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.randomcodemonkey.stacker.model.Stack;
import org.randomcodemonkey.stacker.model.StackView;
import org.randomcodemonkey.stacker.service.ContainerAdoption;
import org.randomcodemonkey.stacker.service.DockerService;
import org.randomcodemonkey.stacker.service.EnvService;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.randomcodemonkey.stacker.service.LogStreamer;
import org.randomcodemonkey.stacker.service.StackService;
import org.randomcodemonkey.stacker.service.StateStore;
import org.springframework.stereotype.Component;

/** The MCP tool set: every stack/container/image/volume operation the UI has. */
@Component
public class McpTools {

  /** One tool: JSON schema in, JSON serializable value out. */
  public record Tool(
      String name,
      String description,
      Map<String, Object> inputSchema,
      Function<Map<String, Object>, Object> handler) {}

  private final Map<String, Tool> tools = new LinkedHashMap<>();
  private final StackService stacks;
  private final DockerService docker;
  private final EnvService env;
  private final InventoryService inventory;
  private final LogStreamer logs;
  private final StateStore store;
  private final ContainerAdoption adoption;

  public McpTools(
      StackService stacks,
      DockerService docker,
      EnvService env,
      InventoryService inventory,
      LogStreamer logs,
      StateStore store,
      ContainerAdoption adoption) {
    this.stacks = stacks;
    this.docker = docker;
    this.env = env;
    this.inventory = inventory;
    this.logs = logs;
    this.store = store;
    this.adoption = adoption;

    add(
        "list_stacks",
        "List managed stacks with status, flags, services and live containers.",
        schema(Map.of(), List.of()),
        args -> inventory.stackViews());

    add(
        "get_stack",
        "Get one stack definition (compose yaml and environment) and its live state.",
        schema(Map.of("name", string("Stack name")), List.of("name")),
        args -> {
          Stack stack = stacks.get(text(args, "name"));
          StackView view =
              inventory.stackViews().stream()
                  .filter(candidate -> candidate.name().equals(stack.name()))
                  .findFirst()
                  .orElse(null);
          Map<String, Object> result = new LinkedHashMap<>();
          result.put("stack", stack);
          result.put("state", view);
          return result;
        });

    add(
        "create_stack",
        "Create a stack from a compose yaml document.",
        schema(
            Map.of(
                "name", string("Stack name: lowercase letters, digits, '-' or '_'"),
                "yaml", string("Docker compose file content"),
                "env", map("Stack environment variables")),
            List.of("name", "yaml")),
        args -> {
          Stack created = stacks.create(text(args, "name"), text(args, "yaml"), env(args));
          inventory.refreshAsync();
          return created;
        });

    add(
        "update_stack",
        "Update a stack's compose yaml, its environment variables, or both.",
        schema(
            Map.of(
                "name", string("Stack name"),
                "yaml", string("New compose file content (omit to keep)"),
                "env", map("Replacement environment variables (omit to keep)")),
            List.of("name")),
        args -> {
          Stack updated =
              stacks.update(text(args, "name"), text(args, "yaml"), env(args));
          inventory.refreshAsync();
          return updated;
        });

    add(
        "start_stack",
        "Pull images and start (or update) a stack.",
        schema(Map.of("name", string("Stack name")), List.of("name")),
        args -> {
          stacks.up(text(args, "name"));
          inventory.refreshAsync();
          return action("started", text(args, "name"));
        });

    add(
        "restart_stack",
        "Restart a stack's containers.",
        schema(Map.of("name", string("Stack name")), List.of("name")),
        args -> {
          stacks.restart(text(args, "name"));
          inventory.refreshAsync();
          return action("restarted", text(args, "name"));
        });

    add(
        "stop_stack",
        "Stop a stack's containers without removing them.",
        schema(Map.of("name", string("Stack name")), List.of("name")),
        args -> {
          stacks.stop(text(args, "name"));
          inventory.refreshAsync();
          return action("stopped", text(args, "name"));
        });

    add(
        "remove_stack",
        "Tear down a stack's containers and delete its definition.",
        schema(Map.of("name", string("Stack name")), List.of("name")),
        args -> {
          stacks.remove(text(args, "name"));
          inventory.refreshAsync();
          return action("removed", text(args, "name"));
        });

    add(
        "get_stack_logs",
        "Get the most recent log lines of a stack, optionally for one service.",
        schema(
            Map.of(
                "name", string("Stack name"),
                "service", string("Service name (optional)"),
                "lines", integer("Number of lines, default 200")),
            List.of("name")),
        args ->
            Map.of(
                "logs",
                logs.tail(
                    text(args, "name"),
                    text(args, "service"),
                    number(args, "lines", 200))));

    add(
        "list_containers",
        "List all docker containers with state, stack membership and current usage.",
        schema(Map.of(), List.of()),
        args -> inventory.current().containers());

    add(
        "stop_container",
        "Stop one container by id or name.",
        schema(Map.of("id", string("Container id or name")), List.of("id")),
        args -> {
          docker.stopContainer(text(args, "id"));
          inventory.refreshAsync();
          return action("stopped", text(args, "id"));
        });

    add(
        "remove_container",
        "Force remove one container by id or name.",
        schema(Map.of("id", string("Container id or name")), List.of("id")),
        args -> {
          docker.removeContainer(text(args, "id"));
          inventory.refreshAsync();
          return action("removed", text(args, "id"));
        });

    add(
        "list_images",
        "List docker images with size and the stacks that use them.",
        schema(Map.of(), List.of()),
        args -> inventory.current().images());

    add(
        "list_networks",
        "List docker networks with the stacks that declare them and the containers on them.",
        schema(Map.of(), List.of()),
        args -> inventory.current().networks());

    add(
        "create_network",
        "Create a docker network.",
        schema(
            Map.of(
                "name", string("Network name"),
                "driver", string("Driver, default bridge")),
            List.of("name")),
        args -> {
          docker.createNetwork(text(args, "name"), text(args, "driver"));
          inventory.refreshAsync();
          return action("created", text(args, "name"));
        });

    add(
        "add_network_to_stack",
        "Declare an existing docker network in a stack and attach its services to it.",
        schema(
            Map.of(
                "name", string("Network name"),
                "stack", string("Stack name")),
            List.of("name", "stack")),
        args -> {
          org.randomcodemonkey.stacker.model.Stack updated =
              stacks.addNetwork(text(args, "stack"), text(args, "name"));
          inventory.refreshAsync();
          return updated;
        });

    add(
        "pull_image",
        "Pull an image from its registry.",
        schema(Map.of("ref", string("Image reference, e.g. nginx:1.27")), List.of("ref")),
        args -> {
          docker.pullImage(text(args, "ref"));
          inventory.refreshAsync();
          return action("pulled", text(args, "ref"));
        });

    add(
        "remove_image",
        "Remove an image by id or reference.",
        schema(Map.of("id", string("Image id or reference")), List.of("id")),
        args -> {
          docker.removeImage(text(args, "id"));
          inventory.refreshAsync();
          return action("removed", text(args, "id"));
        });

    add(
        "list_volumes",
        "List named docker volumes with size and owning stack.",
        schema(Map.of(), List.of()),
        args -> inventory.current().volumes());

    add(
        "create_volume",
        "Create a named docker volume.",
        schema(Map.of("name", string("Volume name")), List.of("name")),
        args -> {
          docker.createVolume(text(args, "name"));
          inventory.refreshAsync();
          return action("created", text(args, "name"));
        });

    add(
        "remove_volume",
        "Remove a named docker volume.",
        schema(Map.of("name", string("Volume name")), List.of("name")),
        args -> {
          docker.removeVolume(text(args, "name"));
          inventory.refreshAsync();
          return action("removed", text(args, "name"));
        });

    add(
        "list_env",
        "List global environment variables applied to every stack.",
        schema(Map.of(), List.of()),
        args -> env.list());

    add(
        "set_env",
        "Create or change a global environment variable.",
        schema(Map.of("key", string("Variable name"), "value", string("Variable value")), List.of("key", "value")),
        args -> {
          env.set(text(args, "key"), text(args, "value"));
          return action("set", text(args, "key"));
        });

    add(
        "remove_env",
        "Remove a global environment variable.",
        schema(Map.of("key", string("Variable name")), List.of("key")),
        args -> {
          env.remove(text(args, "key"));
          return action("removed", text(args, "key"));
        });

    add(
        "create_stack_from_container",
        "Write a running container into a compose stack: image, environment, ports, mounts,"
            + " restart policy and host networking. Creates a new stack, or adds the container as a"
            + " service of an existing one when stack is given. The container keeps running, so stop"
            + " it before starting the stack.",
        schema(
            Map.of(
                "container", string("Container id or name"),
                "name", string("New stack name (defaults to the container name)"),
                "stack", string("Existing stack to add the service to")),
            List.of("container")),
        args -> {
          String stack = text(args, "stack");
          return stack == null || stack.isBlank()
              ? adoption.create(text(args, "container"), text(args, "name"))
              : adoption.addTo(text(args, "container"), stack);
        });

    add(
        "get_settings",
        "Read instance settings.",
        schema(Map.of(), List.of()),
        args -> settings());

    add(
        "set_settings",
        "Change instance settings. autoStart starts stopped stacks when stacker starts; running"
            + " stacks are left untouched.",
        schema(Map.of("autoStart", flag("Start stopped stacks on startup")), List.of("autoStart")),
        args -> {
          boolean autoStart = Boolean.parseBoolean(text(args, "autoStart"));
          store.mutate(state -> state.autoStart = autoStart);
          return settings();
        });
  }

  private Map<String, Object> settings() {
    return Map.of("autoStart", store.read(state -> state.autoStart));
  }

  public Collection<Tool> list() {
    return tools.values();
  }

  public Tool find(String name) {
    return tools.get(name);
  }

  private void add(
      String name,
      String description,
      Map<String, Object> inputSchema,
      Function<Map<String, Object>, Object> handler) {
    tools.put(name, new Tool(name, description, inputSchema, handler));
  }

  private static Map<String, Object> action(String verb, String target) {
    return Map.of("ok", true, "action", verb, "target", target);
  }

  private static Map<String, Object> schema(
      Map<String, Object> properties, List<String> required) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("properties", properties);
    if (!required.isEmpty()) {
      schema.put("required", required);
    }
    return schema;
  }

  private static Map<String, Object> string(String description) {
    return Map.of("type", "string", "description", description);
  }

  private static Map<String, Object> flag(String description) {
    return Map.of("type", "boolean", "description", description);
  }

  private static Map<String, Object> integer(String description) {
    return Map.of("type", "integer", "description", description);
  }

  private static Map<String, Object> map(String description) {
    return Map.of(
        "type", "object", "description", description, "additionalProperties", Map.of("type", "string"));
  }

  private static String text(Map<String, Object> args, String key) {
    Object value = args.get(key);
    return value == null ? null : String.valueOf(value);
  }

  private static int number(Map<String, Object> args, String key, int fallback) {
    Object value = args.get(key);
    if (value instanceof Number number) {
      return number.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(value));
    } catch (RuntimeException e) {
      return fallback;
    }
  }

  private static Map<String, String> env(Map<String, Object> args) {
    Object value = args.get("env");
    if (!(value instanceof Map<?, ?> map)) {
      return null;
    }
    Map<String, String> result = new LinkedHashMap<>();
    map.forEach(
        (key, entry) -> result.put(String.valueOf(key), entry == null ? "" : String.valueOf(entry)));
    return result;
  }
}
