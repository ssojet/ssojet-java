package com.ssojet.management;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.ssojet.ConfigurationException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** Token handling, errors, retries and pagination. */
class ManagementTransportTest extends ManagementTestBase {

  /** A sequence of answers to GET /tenants/{T}. */
  void sequence(
      String path, com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder... answers) {
    String state = STARTED;
    for (int i = 0; i < answers.length; i++) {
      String next = i == answers.length - 1 ? "done" : "s" + (i + 1);
      wm.stubFor(
          com.github.tomakehurst.wiremock.client.WireMock.any(urlPathEqualTo(path))
              .inScenario("seq")
              .whenScenarioStateIs(state)
              .willSetStateTo(next)
              .willReturn(answers[i]));
      state = next;
    }
  }

  static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder status(
      int s, String body) {
    return aResponse().withStatus(s).withHeader("Content-Type", "application/json").withBody(body);
  }

  static final String TENANT = "{\"id\":\"" + T + "\",\"name\":\"acme\"}";

  @Test
  void requestsTokenWithExactJsonAndCachesIt() {
    respond(TENANT);
    mgmt.getTenant(T);
    mgmt.getTenant(T);
    List<LoggedRequest> tokens = tokenRequests();
    assertThat(tokens).hasSize(1);
    LoggedRequest t = tokens.get(0);
    assertThat(t.getHeader("Content-Type")).isEqualTo("application/json");
    JsonNode b = body(t);
    assertThat(b.toString())
        .isEqualTo(
            "{\"grant_type\":\"client_credentials\",\"client_id\":\"m2m_client\",\"client_secret\":\""
                + SECRET
                + "\",\"scope\":\"sys_owner\"}");
    for (LoggedRequest r : apiRequests()) {
      assertThat(r.getHeader("Authorization")).isEqualTo("Bearer tok_1");
      assertThat(r.getHeader("User-Agent")).startsWith("ssojet-java/");
      assertThat(r.containsHeader("Content-Type")).isFalse();
    }
    SSOJetManagement readOnly = builder().scope(null).build();
    readOnly.getTenant(T);
    assertThat(body(tokenRequests().get(0)).has("scope")).isFalse();
  }

  @Test
  void renewsTokenShortlyBeforeExpiry() {
    stubToken("tok_short", 90);
    MutableClock clock = new MutableClock();
    SSOJetManagement m = builder().clock(clock).build();
    respond(TENANT);
    m.getTenant(T);
    clock.advance(Duration.ofSeconds(20));
    m.getTenant(T);
    assertThat(tokenRequests()).hasSize(1);
    clock.advance(Duration.ofSeconds(15)); // within 60 s of expiry
    m.getTenant(T);
    assertThat(tokenRequests()).hasSize(2);
  }

  @Test
  void defaultsExpiryWhenMissing() {
    wm.stubFor(
        post(urlPathEqualTo("/api/v1/oauth2/token"))
            .atPriority(1)
            .willReturn(okJson("{\"access_token\":\"t\"}")));
    respond(TENANT);
    mgmt.getTenant(T);
    mgmt.getTenant(T);
    assertThat(tokenRequests()).hasSize(1);
  }

  @Test
  void oneTokenRequestForConcurrentCallers() throws Exception {
    wm.stubFor(
        post(urlPathEqualTo("/api/v1/oauth2/token"))
            .atPriority(1)
            .willReturn(
                okJson("{\"access_token\":\"tok_c\",\"expires_in\":3600}").withFixedDelay(200)));
    respond(TENANT);
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<Tenant>> futures = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        futures.add(pool.submit(() -> mgmt.getTenant(T)));
      }
      for (Future<Tenant> f : futures) {
        assertThat(f.get().id()).isEqualTo(T);
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(tokenRequests()).hasSize(1);
  }

  @Test
  void tokenFailureIsTypedAndHidesSecret() {
    wm.stubFor(
        post(urlPathEqualTo("/api/v1/oauth2/token"))
            .atPriority(1)
            .willReturn(
                status(
                    401,
                    "{\"error\":\"invalid_client\",\"error_description\":\"Bad credentials\",\"error_code\":1001}")));
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(401);
              assertThat(e.code()).isEqualTo("invalid_client");
              assertThat(e.errorCode()).isEqualTo(1001);
              assertThat(e.errorDescription()).isEqualTo("Bad credentials");
              assertThat(e.getMessage()).isEqualTo("Bad credentials").doesNotContain(SECRET);
              assertThat(e.isRateLimited()).isFalse();
            });
    wm.stubFor(post(urlPathEqualTo("/api/v1/oauth2/token")).atPriority(1).willReturn(okJson("{}")));
    assertThatThrownBy(() -> mgmt.getTenant(T)).hasMessage("Could not get a management token");
  }

  @Test
  void renewsRevokedTokenOnceOnTokenErrors() {
    sequence(
        "/api/v1/tenants/" + T,
        status(401, "{\"error\":\"invalid_token\",\"error_code\":1003}"),
        okJson(TENANT));
    assertThat(mgmt.getTenant(T).id()).isEqualTo(T);
    assertThat(tokenRequests()).hasSize(2);

    wm.resetScenarios();
    sequence(
        "/api/v1/tenants/" + T,
        status(401, "{\"error\":\"token_expired\",\"error_code\":1028}"),
        status(401, "{\"error\":\"token_expired\",\"error_code\":1028}"),
        okJson(TENANT));
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class, e -> assertThat(e.errorCode()).isEqualTo(1028));
  }

  @Test
  void parsesErrors() {
    respond(
        404,
        "{\"error\":\"not_found\",\"error_description\":\"Tenant not found\",\"error_code\":2004}");
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(404);
              assertThat(e.code()).isEqualTo("not_found");
              assertThat(e.getMessage()).isEqualTo("Tenant not found");
            });
    respond(400, "{\"error\":\"bad_request\"}");
    assertThatThrownBy(() -> mgmt.getTenant(T)).hasMessage("bad_request");
    respond(500, "oops");
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.code()).isEqualTo("api_error");
              assertThat(e.getMessage()).isEqualTo("GET /tenants/" + T + " failed");
              assertThat(e.errorCode()).isNull();
            });
    respond(409, "cannot remove the last owner of the tenant");
    assertThatThrownBy(() -> mgmt.removeMembers(T, List.of(U)))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.code()).isEqualTo("last_owner");
              assertThat(e.getMessage()).contains("last owner");
            });
    respond(200, "[1,2]");
    assertThat(mgmt.listWebhooks()).isEmpty();
  }

  @Test
  void networkErrorsHaveStatusZero() {
    SSOJetManagement down = builder().apiUrl("http://127.0.0.1:1/api/v1").build();
    assertThatThrownBy(() -> down.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.status()).isZero();
              assertThat(e.code()).isEqualTo("network_error");
              assertThat(e.getMessage()).doesNotContain(SECRET);
            });
  }

  @Test
  void retriesAreOffByDefault() {
    sequence("/api/v1/tenants/" + T, status(503, "{}"), okJson(TENANT));
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class, e -> assertThat(e.status()).isEqualTo(503));
    assertThat(apiRequests()).hasSize(1);
    assertThat(sleeps).isEmpty();
  }

  @Test
  void retriesIdempotentRequestsWhenEnabled() {
    SSOJetManagement m = builder().retry(RetryOptions.of(2)).build();
    sequence("/api/v1/tenants/" + T, status(503, "{}"), status(502, "{}"), okJson(TENANT));
    assertThat(m.getTenant(T).id()).isEqualTo(T);
    assertThat(apiRequests()).hasSize(3);
    assertThat(sleeps).hasSize(2);
    assertThat(sleeps.get(0)).isBetween(Duration.ofMillis(250), Duration.ofMillis(500));
    assertThat(sleeps.get(1)).isBetween(Duration.ofMillis(500), Duration.ofMillis(1000));
  }

  @Test
  void givesUpAfterMaxRetriesAndNeverRetries501() {
    SSOJetManagement m = builder().retry(RetryOptions.of(1)).build();
    respond(503, "{}");
    assertThatThrownBy(() -> m.getTenant(T)).isInstanceOf(ManagementApiException.class);
    assertThat(apiRequests()).hasSize(2);
    wm.resetRequests();
    respond(501, "{}");
    assertThatThrownBy(() -> m.getTenant(T)).isInstanceOf(ManagementApiException.class);
    assertThat(apiRequests()).hasSize(1);
  }

  @Test
  void neverRetriesPostAfterServerErrorButRetriesRateLimits() {
    SSOJetManagement m = builder().retry(RetryOptions.of(3)).build();
    respond(500, "{}");
    assertThatThrownBy(() -> m.createPermission("p", null))
        .isInstanceOf(ManagementApiException.class);
    assertThat(apiRequests()).hasSize(1);

    wm.resetAll();
    stubToken("tok_1", 3600);
    sequence(
        "/api/v1/permissions",
        status(401, "{\"error\":\"too_many_requests\",\"error_code\":1030}"),
        status(429, "{}").withHeader("Retry-After", "2"),
        okJson("{\"id\":\"" + P + "\",\"name\":\"p\"}"));
    assertThat(m.createPermission("p", null).id()).isEqualTo(P);
    assertThat(apiRequests()).hasSize(3);
    assertThat(sleeps.get(sleeps.size() - 1)).isEqualTo(Duration.ofSeconds(2));
  }

  @Test
  void rateLimitWithoutRetriesIsTyped() {
    respond(401, "{\"error\":\"too_many_requests\",\"error_code\":1030}");
    assertThatThrownBy(() -> mgmt.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class,
            e -> {
              assertThat(e.code()).isEqualTo("rate_limited");
              assertThat(e.isRateLimited()).isTrue();
            });
    assertThat(tokenRequests()).hasSize(1);
  }

  @Test
  void doesNotWaitForLongRetryAfter() {
    SSOJetManagement m = builder().retry(RetryOptions.of(3)).build();
    respond(429, "{}");
    wm.stubFor(
        get(urlPathEqualTo("/api/v1/tenants/" + T))
            .atPriority(2)
            .willReturn(status(429, "{}").withHeader("Retry-After", "3600")));
    assertThatThrownBy(() -> m.getTenant(T))
        .isInstanceOfSatisfying(
            ManagementApiException.class, e -> assertThat(e.isRateLimited()).isTrue());
    assertThat(apiRequests()).hasSize(1);
    assertThat(sleeps).isEmpty();
  }

  @Test
  void retriesNetworkFailuresOfIdempotentRequestsOnly() {
    SSOJetManagement m = builder().retry(RetryOptions.of(1)).build();
    sequence(
        "/api/v1/tenants/" + T,
        aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER),
        okJson(TENANT));
    assertThat(m.getTenant(T).id()).isEqualTo(T);
    wm.stubFor(
        post(urlPathEqualTo("/api/v1/roles"))
            .atPriority(2)
            .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    int before = apiRequests().size();
    assertThatThrownBy(() -> m.createRole(CreateRoleParams.of("r")))
        .hasFieldOrPropertyWithValue("code", "network_error");
    assertThat(apiRequests()).hasSize(before + 1);
  }

  @Test
  void generatePortalLinkIsNeverRetried() {
    SSOJetManagement m = builder().retry(RetryOptions.of(3)).build();
    respond(503, "{}");
    assertThatThrownBy(() -> m.generatePortalLink(T)).isInstanceOf(ManagementApiException.class);
    assertThat(apiRequests()).hasSize(1);
  }

  @Test
  void parsesRetryAfterAndBacksOffWithCap() {
    Instant now = Instant.parse("2026-01-01T00:00:00Z");
    SSOJetManagement m =
        builder()
            .clock(Clock.fixed(now, ZoneOffset.UTC))
            .retry(
                new RetryOptions(
                    5, Duration.ofMillis(100), Duration.ofMillis(300), Duration.ofSeconds(60)))
            .build();
    assertThat(m.retryAfter(null)).isNull();
    assertThat(m.retryAfter(" ")).isNull();
    assertThat(m.retryAfter("7")).isEqualTo(Duration.ofSeconds(7));
    assertThat(m.retryAfter("99999999999999999999")).isEqualTo(Duration.ofDays(1));
    String date =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(now.plusSeconds(30).atZone(ZoneOffset.UTC));
    assertThat(m.retryAfter(date)).isEqualTo(Duration.ofSeconds(30));
    String past =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusSeconds(30).atZone(ZoneOffset.UTC));
    assertThat(m.retryAfter(past)).isEqualTo(Duration.ZERO);
    assertThat(m.retryAfter("soon")).isNull();
    for (int i = 0; i < 40; i++) {
      assertThat(m.backoff(i)).isLessThanOrEqualTo(Duration.ofMillis(300));
    }
    SSOJetManagement zero =
        builder().retry(new RetryOptions(1, Duration.ZERO, Duration.ZERO, Duration.ZERO)).build();
    assertThat(zero.backoff(3)).isEqualTo(Duration.ZERO);
  }

  @Test
  void iteratesAllPagesAndStopsOnRepeatedCursor() {
    wm.stubFor(
        get(urlPathEqualTo("/api/v1/users"))
            .atPriority(3)
            .willReturn(
                okJson("{\"users\":[{\"id\":\"u1\"},{\"id\":\"u2\"}],\"next_cursor\":\"c1\"}")));
    wm.stubFor(
        get(urlPathEqualTo("/api/v1/users"))
            .withQueryParam("cursor", com.github.tomakehurst.wiremock.client.WireMock.equalTo("c1"))
            .atPriority(2)
            .willReturn(okJson("{\"users\":[],\"next_cursor\":\"c2\"}")));
    wm.stubFor(
        get(urlPathEqualTo("/api/v1/users"))
            .withQueryParam("cursor", com.github.tomakehurst.wiremock.client.WireMock.equalTo("c2"))
            .atPriority(2)
            .willReturn(okJson("{\"users\":[{\"id\":\"u3\"}]}")));
    List<String> ids = new ArrayList<>();
    for (User u : mgmt.iterateUsers(ListUsersParams.search("x").withLimit(2))) {
      ids.add(u.id());
    }
    assertThat(ids).containsExactly("u1", "u2", "u3");
    assertThat(apiRequests()).hasSize(3);
    assertThat(apiRequests().get(0).getUrl())
        .isEqualTo("/api/v1/users?client_id=m2m_client&limit=2&search=x");
    assertThat(apiRequests().get(1).getUrl()).contains("cursor=c1");

    // A cursor that repeats would loop forever: the iterator stops instead.
    wm.resetAll();
    stubToken("tok_1", 3600);
    wm.stubFor(
        get(urlPathEqualTo("/api/v1/permissions"))
            .willReturn(okJson("{\"permissions\":[{\"id\":\"p\"}],\"next_cursor\":\"same\"}")));
    assertThat(mgmt.iteratePermissions(ListParams.firstPage()).stream().count()).isEqualTo(2);
    PageIterable<Permission> it = mgmt.iteratePermissions(ListParams.limit(1));
    var iter = it.iterator();
    iter.next();
    iter.next();
    assertThat(iter.hasNext()).isFalse();
    assertThatThrownBy(iter::next).isInstanceOf(NoSuchElementException.class);
  }

  @Test
  void otherIteratorsPage() {
    respond(
        "{\"tenants\":[{\"id\":\"t\"}],\"events\":[{\"id\":\"e\"}],\"directories\":[{\"id\":\"d\"}],\"users\":[{\"id\":\"u\"}],\"invitations\":[{\"id\":\"i\"}]}");
    assertThat(mgmt.iterateTenants(ListTenantsParams.all()).stream().count()).isEqualTo(1);
    assertThat(mgmt.iterateEvents(ListEventsParams.builder().build()).stream().count())
        .isEqualTo(1);
    assertThat(mgmt.iterateDirectories(T, ListParams.firstPage()).stream().count()).isEqualTo(1);
    assertThat(mgmt.iterateDirectoryUsers(T, D, ListParams.firstPage()).stream().count())
        .isEqualTo(1);
    assertThat(mgmt.iterateInvitations(T, ListParams.firstPage()).stream().count()).isEqualTo(1);
  }

  @Test
  void configuration() {
    assertThatThrownBy(() -> SSOJetManagement.builder().clientSecret("s").build())
        .hasMessageContaining("clientId");
    assertThatThrownBy(() -> SSOJetManagement.builder().clientId("c").build())
        .hasMessageContaining("clientSecret");
    assertThatThrownBy(() -> builder().apiUrl("http://api.ssojet.com/api/v1").build())
        .hasMessageContaining("https");
    assertThatThrownBy(() -> builder().apiUrl("https://api.test/v1?x=1").build())
        .hasMessageContaining("https");
    assertThatThrownBy(() -> builder().apiUrl("::not a url").build())
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> builder().timeout(Duration.ZERO).build())
        .hasMessageContaining("timeout");
    assertThatThrownBy(() -> RetryOptions.of(-1)).isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> RetryOptions.of(11)).isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(
            () -> new RetryOptions(1, Duration.ofSeconds(-1), Duration.ZERO, Duration.ZERO))
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> new RetryOptions(1, null, Duration.ZERO, Duration.ZERO))
        .isInstanceOf(ConfigurationException.class);
    assertThat(RetryOptions.none().maxRetries()).isZero();
    SSOJetManagement prod = SSOJetManagement.builder().clientId("c").clientSecret(SECRET).build();
    assertThat(prod.toString()).contains(SSOJetManagement.DEFAULT_API_URL).doesNotContain(SECRET);
  }

  /** A clock tests can move. */
  static final class MutableClock extends Clock {
    private Instant now = Instant.now();

    void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
