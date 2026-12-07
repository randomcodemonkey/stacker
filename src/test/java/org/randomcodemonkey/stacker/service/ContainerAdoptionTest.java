package org.randomcodemonkey.stacker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.randomcodemonkey.stacker.model.Stack;

class ContainerAdoptionTest {

  private static final String INSPECT =
      """
      [{
        "Id": "0123456789ab",
        "Name": "/legacy-web",
        "Config": {
          "Image": "nginx:1.27",
          "Env": ["FOO=bar", "PATH=/usr/bin"],
          "User": "",
          "WorkingDir": "/usr/share/nginx/html"
        },
        "HostConfig": {
          "PortBindings": {
            "80/tcp": [{"HostIp": "0.0.0.0", "HostPort": "8080"}],
            "443/tcp": [{"HostIp": "127.0.0.1", "HostPort": "8443"}],
            "9000/tcp": []
          },
          "RestartPolicy": {"Name": "unless-stopped"},
          "NetworkMode": "bridge"
        },
        "Mounts": [
          {"Type": "bind", "Source": "/srv/web", "Destination": "/usr/share/nginx/html", "RW": true},
          {"Type": "volume", "Name": "webdata", "Destination": "/data", "RW": false}
        ]
      }]
      """;

  @TempDir Path directory;

  private TestSupport.StubDocker docker;
  private StackService stacks;

  @BeforeEach
  void setUp() {
    docker = new TestSupport.StubDocker();
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    stacks = new StackService(store, docker, new EnvService(store));
    docker.stdout = INSPECT;
  }

  @Test
  void writesTheContainerIntoAComposeStack() {
    Stack stack = new ContainerAdoption(docker, stacks, TestSupport.mapper()).create("legacy-web", null);

    assertThat(stack.name()).isEqualTo("legacy-web");
    assertThat(docker.called("inspect")).isTrue();
    assertThat(stack.yaml())
        .contains("image: nginx:1.27")
        .contains("- FOO=bar")
        .contains("- 8080:80")
        .contains("- 127.0.0.1:8443:443")
        .contains("- /srv/web:/usr/share/nginx/html")
        .contains("- webdata:/data:ro")
        .contains("external: true")
        .contains("restart: unless-stopped")
        .contains("working_dir: /usr/share/nginx/html");
    assertThat(stacks.get("legacy-web").yaml()).isEqualTo(stack.yaml());
  }

  @Test
  void addsTheContainerToAnExistingStack() {
    stacks.create("base", "services:\n  web:\n    image: nginx:1.27\n", java.util.Map.of("A", "1"));

    Stack stack =
        new ContainerAdoption(docker, stacks, TestSupport.mapper()).addTo("legacy-web", "base");

    assertThat(stack.name()).isEqualTo("base");
    assertThat(stack.yaml())
        .contains("web:")
        .contains("legacy-web:")
        .contains("FOO=bar")
        .contains("external: true");
    assertThat(stack.env()).containsEntry("A", "1");
  }

  @Test
  void refusesToOverwriteAServiceOfTheStack() {
    stacks.create("base", "services:\n  legacy-web:\n    image: nginx\n", java.util.Map.of());

    assertThatThrownBy(
            () -> new ContainerAdoption(docker, stacks, TestSupport.mapper()).addTo("legacy-web", "base"))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("already has a service");
  }

  @Test
  void takesANameAndKeepsHostNetworking() {
    docker.stdout = INSPECT.replace("\"NetworkMode\": \"bridge\"", "\"NetworkMode\": \"host\"");

    Stack stack = new ContainerAdoption(docker, stacks, TestSupport.mapper()).create("legacy-web", "web");

    assertThat(stack.name()).isEqualTo("web");
    assertThat(stack.yaml()).contains("network_mode: host");
  }
}
