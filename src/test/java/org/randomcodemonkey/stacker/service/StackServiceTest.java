package org.randomcodemonkey.stacker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.randomcodemonkey.stacker.model.Stack;

class StackServiceTest {

  private static final String YAML =
      """
      services:
        web:
          image: nginx:1.27
          ports:
            - "8080:80"
      """;

  @TempDir Path directory;

  private TestSupport.StubDocker docker;
  private StateStore store;
  private EnvService env;
  private StackService stacks;

  @BeforeEach
  void setUp() {
    docker = new TestSupport.StubDocker();
    store = new StateStore(directory.toString(), TestSupport.mapper());
    env = new EnvService(store);
    stacks = new StackService(store, docker, env);
  }

  @Test
  void createsAndPersistsAStack() {
    Stack created = stacks.create("web", YAML, Map.of("TAG", "1"));

    assertThat(created.yaml()).endsWith("\n");
    assertThat(created.deployedAt()).isNull();
    assertThat(stacks.get("web").env()).containsEntry("TAG", "1");
    assertThat(stacks.services(created))
        .extracting(StackService.ServiceSpec::image)
        .containsExactly("nginx:1.27");
  }

  @Test
  void addsANetworkToEveryServiceAndKeepsTheDefault() {
    Stack created =
        stacks.create(
            "web",
            """
            services:
              api:
                image: nginx:1.27
              db:
                image: postgres:16
                networks:
                  - data
              hostnet:
                image: alpine:3.20
                network_mode: host
            networks:
              data:
                driver: bridge
            """,
            Map.of());

    Stack updated = stacks.addNetwork("web", "shared");

    assertThat(updated.yaml()).contains("shared:");
    assertThat(stacks.networks(updated))
        .contains("shared", "stacker-web_data", "stacker-web_default");
    // api had no networks: it keeps compose's default network and joins the new one.
    assertThat(updated.yaml()).contains("- default").contains("- shared");
    // host networking cannot join a bridge network.
    assertThat(updated.yaml()).doesNotContain("hostnet:\n      image");
  }

  @Test
  void readsThePullPolicyOfEachService() {
    Stack stack =
        stacks.create(
            "local",
            """
            services:
              app:
                image: mine:latest
                pull_policy: never
              web:
                image: nginx:1.27
            """,
            Map.of());

    assertThat(stacks.services(stack))
        .extracting(
            StackService.ServiceSpec::name,
            StackService.ServiceSpec::pullPolicy,
            StackService.ServiceSpec::localImage)
        .containsExactly(tuple("app", "never", true), tuple("web", "", false));
  }

  @Test
  void rejectsInvalidDefinitions() {
    assertThatThrownBy(() -> stacks.create("Web", YAML, Map.of()))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("stack name");
    assertThatThrownBy(() -> stacks.create("web", "not: [a, compose file]", Map.of()))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("services");
    assertThatThrownBy(() -> stacks.create("web", "services: {}", Map.of()))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("at least one service");
    assertThatThrownBy(() -> stacks.create("web", YAML, Map.of("2BAD", "x")))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("environment");
  }

  @Test
  void rejectsDuplicateNames() {
    stacks.create("web", YAML, Map.of());
    assertThatThrownBy(() -> stacks.create("web", YAML, Map.of()))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("already exists");
  }

  @Test
  void writesTheHostAliasIntoEveryService() throws Exception {
    stacks.create("web", YAML, Map.of());

    stacks.up("web");

    String compose = Files.readString(directory.resolve("run/web/compose.yaml"));
    assertThat(compose).contains("extra_hosts:").contains("- host.docker.internal:host-gateway");
  }

  @Test
  void keepsAServiceOwnExtraHosts() throws Exception {
    stacks.create(
        "web",
        """
        services:
          web:
            image: nginx:1.27
            extra_hosts:
              - "db:1.2.3.4"
        """,
        Map.of());

    stacks.up("web");

    String compose = Files.readString(directory.resolve("run/web/compose.yaml"));
    assertThat(compose).contains("db:1.2.3.4").doesNotContain("host-gateway");
  }

  @Test
  void autoStartLeavesARunningStackAlone() {
    stacks.create("web", YAML, Map.of());
    docker.stdout = "abc123\n";

    assertThat(stacks.autoStart("web")).isFalse();
    assertThat(docker.called("up")).isFalse();
    assertThat(docker.called("ps")).isTrue();
    assertThat(stacks.get("web").deployedAt()).isNull();
  }

  @Test
  void autoStartStartsAStoppedStackWithoutPulling() {
    stacks.create("web", YAML, Map.of());
    docker.stdout = "";

    assertThat(stacks.autoStart("web")).isTrue();
    assertThat(docker.called("up")).isTrue();
    assertThat(docker.called("pull")).isFalse();
    assertThat(stacks.get("web").deployedAt()).isNotNull();
  }

  @Test
  void startStoppedCoversEveryStack() {
    stacks.create("one", YAML, Map.of());
    stacks.create("two", YAML, Map.of());

    assertThat(stacks.startStopped()).containsExactly("one", "two");
  }

  @Test
  void pullAndUpRecordTheDeployedDigest() throws Exception {
    stacks.create("web", YAML, Map.of("TAG", "1"));

    stacks.up("web");

    Stack deployed = stacks.get("web");
    assertThat(deployed.deployedAt()).isNotNull();
    assertThat(deployed.deployedDigest()).isEqualTo(StackService.digest(deployed.yaml()));
    assertThat(docker.called("pull")).isTrue();
    assertThat(docker.called("up")).isTrue();
    assertThat(java.nio.file.Files.readString(stacks.composeFile("web").resolveSibling(".env")))
        .contains("TAG=1");
  }

  @Test
  void updateKeepsUnchangedFields() {
    Stack created = stacks.create("web", YAML, Map.of("TAG", "1"));

    Stack updated = stacks.update("web", null, Map.of("TAG", "2"));

    assertThat(updated.yaml()).isEqualTo(created.yaml());
    assertThat(updated.env()).containsEntry("TAG", "2");
    assertThat(updated.createdAt()).isEqualTo(created.createdAt());
  }

  @Test
  void failedUpDoesNotMarkTheStackDeployed() {
    stacks.create("web", YAML, Map.of());
    docker.exitCode = 1;
    docker.stderr = "no such image";

    assertThatThrownBy(() -> stacks.up("web"))
        .isInstanceOf(org.randomcodemonkey.stacker.docker.DockerException.class)
        .hasMessageContaining("no such image");
    assertThat(stacks.get("web").deployedAt()).isNull();
  }

  @Test
  void removeTearsDownAndDeletes() {
    stacks.create("web", YAML, Map.of());

    stacks.remove("web");

    assertThat(docker.called("down")).isTrue();
    assertThatThrownBy(() -> stacks.get("web")).isInstanceOf(ApiException.class);
  }

  @Test
  void dotenvValuesStayLiteral() {
    assertThat(StackService.dotenvValue("plain-1.27")).isEqualTo("plain-1.27");
    assertThat(StackService.dotenvValue("hello world")).isEqualTo("'hello world'");
    assertThat(StackService.dotenvValue("pa$$word")).isEqualTo("'pa$$word'");
    assertThat(StackService.dotenvValue("it's")).isEqualTo("'it\\'s'");
    assertThat(StackService.dotenvValue("")).isEmpty();
  }

  @Test
  void processEnvMergesGlobalThenStack() {
    env.setAll(Map.of("SHARED", "global", "ONLY_GLOBAL", "yes"));
    Stack stack = stacks.create("web", YAML, Map.of("SHARED", "stack"));

    assertThat(stacks.processEnv(stack))
        .containsEntry("SHARED", "stack")
        .containsEntry("ONLY_GLOBAL", "yes");
  }
}
