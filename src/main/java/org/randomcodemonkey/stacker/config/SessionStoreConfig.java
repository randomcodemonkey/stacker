package org.randomcodemonkey.stacker.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.catalina.session.FileStore;
import org.apache.catalina.session.PersistentManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * Keeps sessions on disk next to the stack state, so restarting stacker (or its container) does
 * not sign everyone out. Sessions are written a few seconds after they go idle, so a hard kill does
 * not lose them either; each one carries its own expiry, keeping the configured timeout.
 */
@Component
public class SessionStoreConfig implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionStoreConfig.class);

  private final Path directory;
  private final int backupSeconds;

  public SessionStoreConfig(
      @Value("${stacker.data-dir:./data}") String dataDir,
      @Value("${stacker.session-backup-seconds:30}") int backupSeconds) {
    this.directory = Path.of(dataDir).toAbsolutePath().normalize().resolve("sessions");
    this.backupSeconds = backupSeconds;
  }

  @Override
  public void customize(TomcatServletWebServerFactory factory) {
    factory.addContextCustomizers(
        context -> {
          try {
            Files.createDirectories(directory);
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
          FileStore store = new FileStore();
          store.setDirectory(directory.toString());
          PersistentManager manager = new PersistentManager();
          manager.setStore(store);
          manager.setMaxIdleBackup(backupSeconds);
          // The context wakes the manager every ten seconds; check on every wake-up.
          manager.setProcessExpiresFrequency(1);
          manager.setSaveOnRestart(true);
          context.setManager(manager);
          LOGGER.info("Sessions are persisted to {}", directory);
        });
  }
}
