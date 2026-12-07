package org.randomcodemonkey.stacker.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.randomcodemonkey.stacker.docker.DockerCli;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Shared fixtures: an in-memory docker stub and a Jackson mapper. */
final class TestSupport {

  private TestSupport() {}

  static ObjectMapper mapper() {
    return JsonMapper.builder().findAndAddModules().build();
  }

  static final class StubDocker extends DockerCli {

    final List<List<String>> calls = new CopyOnWriteArrayList<>();
    int exitCode;
    String stdout = "";
    String stderr = "";
    /** Answers commands that need different output; null keeps the fixed result. */
    java.util.function.Function<List<String>, ExecResult> responder;

    StubDocker() {
      super("docker", 30);
    }

    @Override
    public ExecResult exec(List<String> args, Map<String, String> env, Duration timeout) {
      calls.add(List.copyOf(args));
      return responder == null
          ? new ExecResult(exitCode, stdout, stderr)
          : responder.apply(List.copyOf(args));
    }

    boolean called(String argument) {
      return calls.stream().anyMatch(call -> call.contains(argument));
    }
  }
}
