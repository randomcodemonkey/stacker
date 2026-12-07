package org.randomcodemonkey.stacker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Stacker: docker compose stack manager. */
@SpringBootApplication
@EnableScheduling
@ComponentScan(basePackages = {"org.randomcodemonkey.stacker", "org.randomcodemonkey.genus"})
public class StackerApplication {

  public static void main(String[] args) {
    SpringApplication.run(StackerApplication.class, args);
  }
}
