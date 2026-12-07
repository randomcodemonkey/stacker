package org.randomcodemonkey.stacker.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.randomcodemonkey.stacker.controller.McpController;
import org.randomcodemonkey.stacker.mcp.McpTools;
import tools.jackson.databind.ObjectMapper;

class McpAndInventoryTest {

  @TempDir Path directory;

  @Test
  void sizesFromDockerAreParsed() {
    assertThat(InventoryService.parseSize("1.221GiB")).isEqualTo((long) (1.221 * 1024 * 1024 * 1024));
    assertThat(InventoryService.parseSize("15GiB")).isEqualTo(15L * 1024 * 1024 * 1024);
    assertThat(InventoryService.parseSize("2MB")).isEqualTo(2_000_000);
    assertThat(InventoryService.parseSize("0B")).isZero();
    assertThat(InventoryService.parseSize("")).isZero();
  }

  @Test
  void imageCheckerComparesRegistryAndLocalDigests() {
    TestSupport.StubDocker docker = new TestSupport.StubDocker();
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    EnvService env = new EnvService(store);
    StackService stacks = new StackService(store, docker, env);
    stacks.create(
        "web",
        """
        services:
          web:
            image: nginx:1.27
        """,
        Map.of());
    stacks.up("web");

    java.util.concurrent.atomic.AtomicReference<String> remote =
        new java.util.concurrent.atomic.AtomicReference<>("\"sha256:bbb\"");
    org.randomcodemonkey.stacker.docker.DockerCli registry =
        new org.randomcodemonkey.stacker.docker.DockerCli("docker", 5) {
          @Override
          public ExecResult exec(List<String> args, Map<String, String> environment, java.time.Duration timeout) {
            if (args.contains("image")) {
              return new ExecResult(0, "[\"nginx:1.27@sha256:aaa\"]", "");
            }
            if (args.contains("buildx")) {
              return new ExecResult(0, remote.get(), "");
            }
            return new ExecResult(0, "", "");
          }
        };

    ImageUpdateChecker checker = new ImageUpdateChecker(registry, stacks);
    checker.refresh();
    assertThat(checker.updateAvailable("nginx:1.27")).isTrue();

    remote.set("\"sha256:aaa\"");
    checker.refresh();
    assertThat(checker.updateAvailable("nginx:1.27")).isFalse();
  }

  @Test
  @SuppressWarnings("unchecked")
  void mcpListsToolsAndCallsThem() {
    ObjectMapper mapper = TestSupport.mapper();
    TestSupport.StubDocker docker = new TestSupport.StubDocker();
    StateStore store = new StateStore(directory.toString(), mapper);
    EnvService env = new EnvService(store);
    StackService stacks = new StackService(store, docker, env);
    EventStream events = new EventStream(mapper);
    InventoryService inventory =
        new InventoryService(
            docker, stacks, store, new ImageUpdateChecker(docker, stacks), events, mapper);
    McpTools tools =
        new McpTools(
            stacks,
            new DockerService(docker),
            env,
            inventory,
            new LogStreamer(docker, stacks),
            store,
            new ContainerAdoption(docker, stacks, mapper));
    McpController controller = new McpController(tools, mapper);

    Map<String, Object> initialized =
        (Map<String, Object>)
            controller
                .handle(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize"))
                .getBody();
    Map<String, Object> initResult = (Map<String, Object>) initialized.get("result");
    assertThat(initResult).containsKey("protocolVersion");
    assertThat((Map<String, Object>) initResult.get("serverInfo")).containsEntry("name", "stacker");

    Map<String, Object> listed =
        (Map<String, Object>)
            controller.handle(Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list")).getBody();
    List<Map<String, Object>> toolList =
        (List<Map<String, Object>>) ((Map<String, Object>) listed.get("result")).get("tools");
    assertThat(toolList).extracting(tool -> tool.get("name")).contains("create_stack", "start_stack", "list_volumes");
    assertThat(toolList).allSatisfy(tool -> assertThat(tool).containsKey("inputSchema"));

    stacks.create(
        "web",
        """
        services:
          web:
            image: nginx:1.27
        """,
        Map.of());

    Map<String, Object> called =
        (Map<String, Object>)
            controller
                .handle(
                    Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        3,
                        "method",
                        "tools/call",
                        "params",
                        Map.of("name", "list_stacks", "arguments", Map.of())))
                .getBody();
    Map<String, Object> callResult = (Map<String, Object>) called.get("result");
    assertThat(callResult).containsEntry("isError", false);
    String text =
        (String) ((Map<String, Object>) ((List<Object>) callResult.get("content")).get(0)).get("text");
    assertThat(text).contains("\"name\":\"web\"");

    Map<String, Object> failed =
        (Map<String, Object>)
            controller
                .handle(
                    Map.of(
                        "jsonrpc",
                        "2.0",
                        "id",
                        4,
                        "method",
                        "tools/call",
                        "params",
                        Map.of("name", "get_stack", "arguments", Map.of("name", "missing"))))
                .getBody();
    assertThat((Map<String, Object>) failed.get("result")).containsEntry("isError", true);
  }
}
