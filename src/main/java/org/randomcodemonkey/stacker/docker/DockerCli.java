package org.randomcodemonkey.stacker.docker;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Runs the docker (and docker compose) CLI. The command is configurable so tests and hosts with a
 * different binary work; the service never uses a shell, so arguments are passed verbatim.
 */
@Component
public class DockerCli {

  /** Result of one CLI invocation. */
  public record ExecResult(int exitCode, String stdout, String stderr) {

    public boolean ok() {
      return exitCode == 0;
    }
  }

  private final List<String> command;
  private final int defaultTimeoutSeconds;

  public DockerCli(
      @Value("${stacker.docker.command:docker}") String command,
      @Value("${stacker.docker.timeout-seconds:600}") int defaultTimeoutSeconds) {
    this.command = List.of(command.trim().split("\\s+"));
    this.defaultTimeoutSeconds = defaultTimeoutSeconds;
  }

  public ExecResult exec(List<String> args) {
    return exec(args, Map.of(), Duration.ofSeconds(defaultTimeoutSeconds));
  }

  public ExecResult exec(List<String> args, Duration timeout) {
    return exec(args, Map.of(), timeout);
  }

  /** Starts a long running command (log following) with stderr merged into stdout. */
  public Process start(List<String> args) {
    List<String> argv = new ArrayList<>(command);
    argv.addAll(args);
    ProcessBuilder builder = new ProcessBuilder(argv);
    builder.redirectErrorStream(true);
    try {
      return builder.start();
    } catch (IOException e) {
      throw new DockerException("cannot run " + String.join(" ", argv) + ": " + e.getMessage());
    }
  }

  public ExecResult exec(List<String> args, Map<String, String> env, Duration timeout) {
    List<String> argv = new ArrayList<>(command);
    argv.addAll(args);
    ProcessBuilder builder = new ProcessBuilder(argv);
    builder.environment().putAll(env);

    Process process;
    try {
      process = builder.start();
    } catch (IOException e) {
      throw new DockerException(
          "cannot run " + String.join(" ", argv) + ": " + e.getMessage());
    }

    StringBuilder stdout = new StringBuilder();
    StringBuilder stderr = new StringBuilder();
    Thread stdoutReader = Thread.ofVirtual().start(() -> drain(process.getInputStream(), stdout));
    Thread stderrReader = Thread.ofVirtual().start(() -> drain(process.getErrorStream(), stderr));

    boolean finished;
    try {
      finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      process.destroyForcibly();
      throw new DockerException("interrupted while running docker " + String.join(" ", args));
    }
    if (!finished) {
      process.destroyForcibly();
      throw new DockerException(
          "docker " + String.join(" ", args) + " timed out after " + timeout.toSeconds() + "s");
    }
    try {
      stdoutReader.join();
      stderrReader.join();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return new ExecResult(process.exitValue(), stdout.toString(), stderr.toString());
  }

  /** Runs the command and throws with the CLI's message when it fails. */
  public String execChecked(List<String> args) {
    return execChecked(args, Map.of(), Duration.ofSeconds(defaultTimeoutSeconds));
  }

  public String execChecked(List<String> args, Duration timeout) {
    return execChecked(args, Map.of(), timeout);
  }

  public String execChecked(List<String> args, Map<String, String> env, Duration timeout) {
    ExecResult result = exec(args, env, timeout);
    if (!result.ok()) {
      String detail = result.stderr().isBlank() ? result.stdout() : result.stderr();
      throw new DockerException("docker " + String.join(" ", args) + ": " + trim(detail));
    }
    return result.stdout();
  }

  private static String trim(String text) {
    String trimmed = text.strip();
    return trimmed.length() > 2000 ? trimmed.substring(0, 2000) + "..." : trimmed;
  }

  private static void drain(InputStream in, StringBuilder target) {
    try (in) {
      byte[] buffer = new byte[8192];
      int read;
      while ((read = in.read(buffer)) >= 0) {
        target.append(new String(buffer, 0, read));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
