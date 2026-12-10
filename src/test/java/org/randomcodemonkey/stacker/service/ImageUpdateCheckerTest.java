package org.randomcodemonkey.stacker.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.model.Stack;

class ImageUpdateCheckerTest {

  @TempDir Path directory;

  private TestSupport.StubDocker docker;
  private StackService stacks;

  @BeforeEach
  void setUp() {
    docker = new TestSupport.StubDocker();
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    stacks = new StackService(store, docker, new EnvService(store));
  }

  @Test
  void flagsARegistryImageThatMovedOnButNotALocallyBuiltOne() {
    docker.responder =
        args ->
            args.getFirst().equals("buildx")
                ? new DockerCli.ExecResult(0, "\"sha256:new\"\n", "")
                : new DockerCli.ExecResult(0, "sha256:current [\"nginx@sha256:old\"]\n", "");
    Stack remote = stacks.create("remote", "services:\n  web:\n    image: nginx:1.27\n", Map.of());
    Stack local =
        stacks.create(
            "local", "services:\n  web:\n    image: mine:latest\n    pull_policy: never\n", Map.of());
    stacks.up(remote.name());
    stacks.up(local.name());

    ImageUpdateChecker checker = new ImageUpdateChecker(docker, stacks);
    checker.refresh();

    assertThat(checker.updateAvailable("nginx:1.27")).isTrue();
    assertThat(checker.updateAvailable("mine:latest")).isFalse();
    // pull_policy never still records the tag's id, so a rebuild is noticed.
    assertThat(checker.stale("mine:latest", "sha256:other")).isTrue();
    assertThat(checker.stale("mine:latest", "sha256:current")).isFalse();
  }

  @Test
  void noticesATagThatWasRebuiltOrRepulledLocally() {
    docker.responder =
        args ->
            args.getFirst().equals("buildx")
                ? new DockerCli.ExecResult(1, "", "registry unreachable")
                : new DockerCli.ExecResult(0, "sha256:current [\"app@sha256:old\"]\n", "");
    Stack stack = stacks.create("app", "services:\n  web:\n    image: app:latest\n", Map.of());
    stacks.up(stack.name());

    ImageUpdateChecker checker = new ImageUpdateChecker(docker, stacks);
    checker.refresh();

    // The registry could not be asked, but the tag no longer matches the running container.
    assertThat(checker.stale("app:latest", "sha256:previous")).isTrue();
    assertThat(checker.stale("app:latest", "sha256:current")).isFalse();
    assertThat(checker.stale("app:latest", null)).isFalse();
  }
}
