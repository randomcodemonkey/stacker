package org.randomcodemonkey.stacker.config;

import java.util.List;
import org.randomcodemonkey.stacker.service.InventoryService;
import org.randomcodemonkey.stacker.service.StackService;
import org.randomcodemonkey.stacker.service.StateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Starts stopped stacks on boot when the setting is on. Runs off the boot thread and leaves running
 * stacks alone, so a restart of stacker never bounces the workloads it manages.
 */
@Component
public class AutoStartRunner implements ApplicationRunner {

  private static final Logger LOGGER = LoggerFactory.getLogger(AutoStartRunner.class);

  private final StateStore store;
  private final StackService stacks;
  private final InventoryService inventory;

  public AutoStartRunner(StateStore store, StackService stacks, InventoryService inventory) {
    this.store = store;
    this.stacks = stacks;
    this.inventory = inventory;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (!store.read(state -> state.autoStart)) {
      return;
    }
    Thread.ofVirtual()
        .name("auto-start")
        .start(
            () -> {
              List<String> started = stacks.startStopped();
              LOGGER.info("Auto-start: started {} stack(s): {}", started.size(), started);
              if (!started.isEmpty()) {
                inventory.refreshAsync();
              }
            });
  }
}
