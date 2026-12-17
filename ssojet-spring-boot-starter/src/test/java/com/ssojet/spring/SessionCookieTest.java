package com.ssojet.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.ssojet.oidc.SSOJetClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

/** Through a real Tomcat: the session cookie's flags. */
@SpringBootTest(
    classes = {TestApp.class, SessionCookieTest.Idp.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "ssojet.domain=idp.test",
      "ssojet.client-id=client_123",
      "ssojet.client-secret=secret",
      "ssojet.app-base-url=https://app.example.com"
    })
class SessionCookieTest {
  static final WireMockServer SERVER =
      new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
  static final TestIdp IDP;

  static {
    SERVER.start();
    IDP = new TestIdp(SERVER);
    IDP.stubDiscovery("");
  }

  @TestConfiguration
  static class Idp {
    @Bean
    SSOJetClient ssojetClient() {
      return IDP.client("https://app.example.com");
    }
  }

  @LocalServerPort int port;

  @AfterAll
  static void stop() {
    SERVER.stop();
  }

  @Test
  void sessionCookieIsHttpOnlyAndSameSiteLax() throws Exception {
    HttpResponse<String> res =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/login"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(res.statusCode()).isEqualTo(302);
    String cookie = res.headers().firstValue("Set-Cookie").orElseThrow();
    assertThat(cookie).startsWith("JSESSIONID=").contains("HttpOnly").contains("SameSite=Lax");
    // Plain http here; on https the container adds Secure.
    assertThat(res.headers().firstValue("Location").orElseThrow()).startsWith(SERVER.baseUrl());
  }
}
