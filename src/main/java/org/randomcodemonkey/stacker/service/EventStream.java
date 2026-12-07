package org.randomcodemonkey.stacker.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

/** Fan-out of SSE events (inventory snapshots) to connected browsers. */
@Component
public class EventStream {

  private static final Logger LOGGER = LoggerFactory.getLogger(EventStream.class);

  private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
  private final ObjectMapper mapper;

  public EventStream(@Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public SseEmitter subscribe() {
    SseEmitter emitter = new SseEmitter(0L);
    emitters.add(emitter);
    emitter.onCompletion(() -> emitters.remove(emitter));
    emitter.onTimeout(() -> emitters.remove(emitter));
    emitter.onError(error -> emitters.remove(emitter));
    return emitter;
  }

  public void broadcast(String event, Object payload) {
    if (emitters.isEmpty()) {
      return;
    }
    String json;
    try {
      json = mapper.writeValueAsString(payload);
    } catch (RuntimeException e) {
      LOGGER.warn("cannot serialize {} event: {}", event, e.getMessage());
      return;
    }
    for (SseEmitter emitter : emitters) {
      try {
        emitter.send(SseEmitter.event().name(event).data(json, MediaType.APPLICATION_JSON));
      } catch (Exception e) {
        emitters.remove(emitter);
      }
    }
  }

  @Scheduled(fixedDelay = 15000)
  public void heartbeat() {
    for (SseEmitter emitter : emitters) {
      try {
        emitter.send(SseEmitter.event().comment("keepalive"));
      } catch (Exception e) {
        emitters.remove(emitter);
      }
    }
  }
}
