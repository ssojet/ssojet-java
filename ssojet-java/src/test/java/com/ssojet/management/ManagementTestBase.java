package com.ssojet.management;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.ssojet.internal.Json;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;

abstract class ManagementTestBase {
  static final String T = "aaaaaaaaaaaaaaaaaaaaaaa1";
  static final String U = "bbbbbbbbbbbbbbbbbbbbbbb2";
  static final String R = "ccccccccccccccccccccccc3";
  static final String P = "ddddddddddddddddddddddd4";
  static final String D = "eeeeeeeeeeeeeeeeeeeeeee5";
  static final String W = "fffffffffffffffffffffff6";
  static final String I = "00000000000000000000000a";
  static final String SECRET = "m2m-secret-value";

  @RegisterExtension
  static WireMockExtension wm =
      WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

  final List<Duration> sleeps = new ArrayList<>();
  SSOJetManagement mgmt;

  @BeforeEach
  void setUpBase() {
    stubToken("tok_1", 3600);
    mgmt = builder().build();
  }

  SSOJetManagement.Builder builder() {
    return SSOJetManagement.builder()
        .clientId("m2m_client")
        .clientSecret(SECRET)
        .apiUrl(wm.baseUrl() + "/api/v1/")
        .sleeper(sleeps::add);
  }

  void stubToken(String token, int expiresIn) {
    wm.stubFor(
        post(urlPathEqualTo("/api/v1/oauth2/token"))
            .atPriority(1)
            .willReturn(
                okJson("{\"access_token\":\"" + token + "\",\"expires_in\":" + expiresIn + "}")));
  }

  void respond(String json) {
    wm.stubFor(any(anyUrl()).atPriority(5).willReturn(okJson(json)));
  }

  void respond(int status, String body) {
    wm.stubFor(
        any(anyUrl())
            .atPriority(5)
            .willReturn(
                aResponse()
                    .withStatus(status)
                    .withHeader("Content-Type", "application/json")
                    .withBody(body)));
  }

  /** API requests (not token requests), oldest first. */
  List<LoggedRequest> apiRequests() {
    // WireMock lists the newest first.
    List<ServeEvent> events = new ArrayList<>(wm.getAllServeEvents());
    Collections.reverse(events);
    return events.stream()
        .map(ServeEvent::getRequest)
        .filter(r -> !r.getUrl().startsWith("/api/v1/oauth2/token"))
        .toList();
  }

  List<LoggedRequest> tokenRequests() {
    return wm.getAllServeEvents().stream()
        .map(ServeEvent::getRequest)
        .filter(r -> r.getUrl().startsWith("/api/v1/oauth2/token"))
        .toList();
  }

  LoggedRequest last() {
    List<LoggedRequest> all = apiRequests();
    return all.get(all.size() - 1);
  }

  static JsonNode body(LoggedRequest r) {
    return Json.parseLenient(r.getBodyAsString());
  }
}
