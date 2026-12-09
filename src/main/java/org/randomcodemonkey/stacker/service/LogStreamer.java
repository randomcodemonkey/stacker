package org.randomcodemonkey.stacker.service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.randomcodemonkey.stacker.docker.DockerCli;
import org.randomcodemonkey.stacker.docker.DockerException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Streams docker logs to SSE clients, one process per subscriber. */
@Service
public class LogStreamer {

  private static final int TAIL_LINES = 200;

  private final DockerCli docker;
  private final StackService stacks;

  public LogStreamer(DockerCli docker, StackService stacks) {
    this.docker = docker;
    this.stacks = stacks;
  }

  public SseEmitter stackLogs(String name, String service) {
    stacks.prepare(name);
    List<String> args =
        // Colours and progress sequences are kept: the UI renders them.
        stacks.composeArgs(name, "logs", "-f", "--tail", String.valueOf(TAIL_LINES));
    if (service != null && !service.isBlank()) {
      args.add(service.strip());
    }
    return stream(args);
  }

  public SseEmitter containerLogs(String containerId) {
    return stream(List.of("logs", "-f", "--tail", String.valueOf(TAIL_LINES), containerId));
  }

  /** Last log lines of a stack, returned as one string for MCP callers. */
  public String tail(String name, String service, int lines) {
    stacks.prepare(name);
    List<String> args = stacks.composeArgs(name, "logs", "--no-color", "--tail", String.valueOf(clamp(lines)));
    if (service != null && !service.isBlank()) {
      args.add(service.strip());
    }
    DockerCli.ExecResult result = docker.exec(args, Duration.ofSeconds(60));
    return result.ok() ? result.stdout() : result.stderr();
  }

  private static int clamp(int lines) {
    return lines <= 0 ? 200 : Math.min(lines, 5000);
  }

  private SseEmitter stream(List<String> args) {
    SseEmitter emitter = new SseEmitter(0L);
    Process process;
    try {
      process = docker.start(args);
    } catch (DockerException e) {
      emitter.completeWithError(e);
      return emitter;
    }
    Thread reader =
        Thread.ofVirtual()
            .start(
                () -> {
                  try (BufferedReader input =
                      new BufferedReader(
                          new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = input.readLine()) != null) {
                      emitter.send(SseEmitter.event().name("log").data(line));
                    }
                  } catch (Exception e) {
                    // client went away or the process ended; either way the stream is over
                  } finally {
                    try {
                      emitter.complete();
                    } catch (RuntimeException ignored) {
                      // already completed by the container
                    }
                  }
                });
    Runnable stop =
        () -> {
          process.destroy();
          reader.interrupt();
        };
    emitter.onCompletion(stop);
    emitter.onTimeout(stop);
    emitter.onError(error -> stop.run());
    return emitter;
  }

  /** Content type for the SSE endpoints; kept here so controllers stay short. */
  public static final String SSE = MediaType.TEXT_EVENT_STREAM_VALUE;
}
