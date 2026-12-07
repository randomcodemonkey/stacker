package org.randomcodemonkey.stacker.config;

import org.randomcodemonkey.genus.config.BaseWebSecurityConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/** Genus security defaults, plus bearer token authentication for the API and MCP. */
@Configuration
public class WebSecurityConfig extends BaseWebSecurityConfig {

  private final ApiTokenFilter apiTokenFilter;

  public WebSecurityConfig(ApiTokenFilter apiTokenFilter) {
    this.apiTokenFilter = apiTokenFilter;
  }

  @Override
  public void afterDefaultConfig(HttpSecurity http) {
    http.addFilterBefore(apiTokenFilter, UsernamePasswordAuthenticationFilter.class);
  }
}
