package org.randomcodemonkey.stacker.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import org.randomcodemonkey.stacker.model.AppState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;

/**
 * Reads and writes the single JSON state file, atomically. All access is serialized, so a caller
 * that mutates inside {@link #mutate} sees a consistent state.
 */
@Component
public class StateStore {

  private static final Logger LOGGER = LoggerFactory.getLogger(StateStore.class);

  private final ObjectMapper mapper;
  private final Path dataDirectory;
  private final Path stateFile;
  private final AppState state;
  private long version;

  public StateStore(
      @Value("${stacker.data-dir:./data}") String dataDirectory,
      @Qualifier("jsonObjectMapper") ObjectMapper mapper) {
    this.mapper = mapper.rebuild().enable(SerializationFeature.INDENT_OUTPUT).build();
    this.dataDirectory = Path.of(dataDirectory).toAbsolutePath().normalize();
    this.stateFile = this.dataDirectory.resolve("state.json");
    this.state = load();
  }

  public Path dataDirectory() {
    return dataDirectory;
  }

  public synchronized <T> T read(Function<AppState, T> reader) {
    return reader.apply(state);
  }

  public synchronized void mutate(Consumer<AppState> mutation) {
    mutation.accept(state);
    version++;
    save();
  }

  /** Monotonic counter, bumped on every mutation. Used to detect stale snapshots. */
  public synchronized long version() {
    return version;
  }

  private AppState load() {
    try {
      Files.createDirectories(dataDirectory);
      if (!Files.exists(stateFile)) {
        return new AppState();
      }
      String json = Files.readString(stateFile, StandardCharsets.UTF_8);
      AppState loaded = mapper.readValue(json, AppState.class);
      LOGGER.info(
          "Loaded {} stacks, {} tokens and {} env variables from {}",
          size(loaded.stacks),
          size(loaded.tokens),
          loaded.env == null ? 0 : loaded.env.size(),
          stateFile);
      return loaded;
    } catch (IOException e) {
      throw new UncheckedIOException("cannot read " + stateFile, e);
    } catch (RuntimeException e) {
      throw new IllegalStateException("corrupt state file " + stateFile + ": " + e.getMessage(), e);
    }
  }

  private static int size(List<?> list) {
    return list == null ? 0 : list.size();
  }

  private void save() {
    try {
      Files.createDirectories(dataDirectory);
      Path tmp = stateFile.resolveSibling("state.json.tmp");
      Files.writeString(tmp, mapper.writeValueAsString(state), StandardCharsets.UTF_8);
      Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException("cannot write " + stateFile, e);
    }
  }
}
