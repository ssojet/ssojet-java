package com.ssojet.spring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** A minimal application for the starter's tests. */
@SpringBootApplication
public class TestApp {
  /** Endpoints behind login. */
  @RestController
  static class Pages {
    private final SSOJetTokenService tokens;

    Pages(SSOJetTokenService tokens) {
      this.tokens = tokens;
    }

    @GetMapping("/hello")
    String hello(@AuthenticationPrincipal SSOJetUser user) {
      return "hello " + user.getName() + " " + user.getEmail();
    }

    @GetMapping("/token")
    String token(HttpServletRequest request, HttpServletResponse response) {
      return tokens.getAccessToken(request, response);
    }
  }
}
