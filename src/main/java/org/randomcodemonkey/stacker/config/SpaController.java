package org.randomcodemonkey.stacker.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the React SPA for its client-side routes. */
@Controller
public class SpaController {

  @GetMapping({
    "/",
    "/stacks",
    "/stacks/{name}",
    "/containers",
    "/images",
    "/volumes",
    "/networks",
    "/settings",
    "/auth/login"
  })
  public String index() {
    return "forward:/index.html";
  }
}
