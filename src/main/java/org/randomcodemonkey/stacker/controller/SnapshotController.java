package org.randomcodemonkey.stacker.controller;

import org.randomcodemonkey.stacker.model.Snapshot;
import org.randomcodemonkey.stacker.service.EventStream;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

/** Inventory snapshot and the live update stream. */
@RestController
public class SnapshotController {

  private final InventoryService inventory;
  private final EventStream events;
  private final ObjectMapper mapper;

  public SnapshotController(
      InventoryService inventory,
      EventStream events,
      @Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.inventory = inventory;
    this.events = events;
    this.mapper = mapper;
  }

  @GetMapping("/api/snapshot")
  public Snapshot snapshot() {
    return inventory.current();
  }

  @GetMapping(value = "/api/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter events() {
    SseEmitter emitter = events.subscribe();
    try {
      emitter.send(
          SseEmitter.event()
              .name("snapshot")
              .data(mapper.writeValueAsString(inventory.current()), MediaType.APPLICATION_JSON));
    } catch (Exception e) {
      emitter.completeWithError(e);
    }
    return emitter;
  }
}
