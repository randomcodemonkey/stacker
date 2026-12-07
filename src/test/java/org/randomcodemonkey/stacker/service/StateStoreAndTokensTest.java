package org.randomcodemonkey.stacker.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StateStoreAndTokensTest {

  @TempDir Path directory;

  @Test
  void stateSurvivesARestart() {
    StateStore first = new StateStore(directory.toString(), TestSupport.mapper());
    first.mutate(state -> state.env.put("REGION", "eu-north"));

    StateStore second = new StateStore(directory.toString(), TestSupport.mapper());
    java.util.Map<String, String> env = second.read(state -> state.env);

    assertThat(env).containsEntry("REGION", "eu-north");
  }

  @Test
  void tokensAreHashedOnDiskAndVerify() throws Exception {
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    TokenService tokens = new TokenService(store);

    TokenService.CreatedToken created = tokens.create("agent");

    assertThat(created.token()).startsWith("stk_");
    assertThat(tokens.verify(created.token())).isPresent();
    assertThat(tokens.verify("stk_wrong")).isEmpty();
    assertThat(tokens.verify(null)).isEmpty();
    assertThat(tokens.list()).hasSize(1);
    assertThat(tokens.list().get(0).lastUsedAt()).isNotNull();

    assertThat(Files.readString(directory.resolve("state.json"))).doesNotContain(created.token());
  }

  @Test
  void tokensCanBeRemoved() {
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    TokenService tokens = new TokenService(store);
    TokenService.CreatedToken created = tokens.create("agent");

    tokens.remove(created.details().id());

    assertThat(tokens.list()).isEmpty();
    assertThat(tokens.verify(created.token())).isEmpty();
  }

  @Test
  void invalidEnvKeysAreRejected() {
    StateStore store = new StateStore(directory.toString(), TestSupport.mapper());
    EnvService env = new EnvService(store);

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> env.set("not a name", "x"))
        .isInstanceOf(ApiException.class);

    env.set("GOOD_NAME", "value");
    assertThat(env.list()).containsEntry("GOOD_NAME", "value");
  }
}
