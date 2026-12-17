package com.ssojet.oidc;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.ssojet.CallbackException;
import com.ssojet.ConfigurationException;
import com.ssojet.DiscoveryException;
import com.ssojet.TokenException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SSOJetClientTest {
  @RegisterExtension
  static WireMockExtension wm =
      WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

  MockOidc idp;
  SSOJetClient client;

  @BeforeEach
  void setUp() {
    idp = new MockOidc(wm).stubDefault();
    client = idp.clientBuilder().build();
  }

  static Map<String, String> query(URI uri) {
    Map<String, String> out = new HashMap<>();
    for (String pair : uri.getRawQuery().split("&")) {
      int eq = pair.indexOf('=');
      out.put(
          URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
          URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
    }
    return out;
  }

  static Map<String, String> form(String body) {
    Map<String, String> out = new HashMap<>();
    for (String pair : body.split("&")) {
      int eq = pair.indexOf('=');
      out.put(
          URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
          URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
    }
    return out;
  }

  LoginTransaction login() {
    return client.startLogin().transaction();
  }

  CallbackResult complete(LoginTransaction tx, String idToken) {
    idp.stubToken(idp.tokenResponse(idToken));
    return client.handleCallback(new CallbackParams("code_1", tx.state(), null, null), tx);
  }

  @Nested
  class Configuration {
    @Test
    void requiresDomainClientAndRedirect() {
      assertThatThrownBy(() -> SSOJetClient.builder().build())
          .isInstanceOf(ConfigurationException.class)
          .hasMessageContaining("domain");
      assertThatThrownBy(() -> SSOJetClient.builder().domain("a.test").build())
          .hasMessageContaining("clientId");
      assertThatThrownBy(() -> SSOJetClient.builder().domain("a.test").clientId("c").build())
          .hasMessageContaining("clientSecret");
      assertThatThrownBy(
              () -> SSOJetClient.builder().domain("a.test").clientId("c").clientSecret("s").build())
          .hasMessageContaining("redirectUri");
    }

    @Test
    void refusesInsecureRedirectAndBadDomain() {
      SSOJetClient.Builder b = idp.clientBuilder();
      assertThatThrownBy(() -> b.redirectUri("http://app.example.com/cb").build())
          .isInstanceOf(ConfigurationException.class);
      assertThatThrownBy(() -> idp.clientBuilder().redirectUri("https://app/cb#x").build())
          .isInstanceOf(ConfigurationException.class);
      assertThatThrownBy(() -> idp.clientBuilder().redirectUri("not a url").build())
          .isInstanceOf(ConfigurationException.class);
      assertThatThrownBy(() -> idp.clientBuilder().domain("a.test/path").build())
          .isInstanceOf(ConfigurationException.class);
      assertThatThrownBy(() -> idp.clientBuilder().domain("user@a.test").build())
          .isInstanceOf(ConfigurationException.class);
      assertThat(idp.clientBuilder().redirectUri("http://localhost:3000/cb").build().redirectUri())
          .hasToString("http://localhost:3000/cb");
    }

    @Test
    void validatesScopeSkewAndTimeouts() {
      assertThatThrownBy(() -> idp.clientBuilder().scope("profile").build())
          .hasMessageContaining("openid");
      assertThatThrownBy(() -> idp.clientBuilder().clockSkew(Duration.ofMinutes(6)).build())
          .hasMessageContaining("clockSkew");
      assertThatThrownBy(() -> idp.clientBuilder().clockSkew(Duration.ofSeconds(-1)).build())
          .hasMessageContaining("clockSkew");
      assertThatThrownBy(() -> idp.clientBuilder().requestTimeout(Duration.ZERO).build())
          .hasMessageContaining("requestTimeout");
      assertThatThrownBy(() -> idp.clientBuilder().authorizationParam("state", "x").build())
          .hasMessageContaining("reserved");
    }

    @Test
    void resolvesIssuer() {
      SSOJetClient a = idp.clientBuilder().domain("https://Acme.auth.test/").build();
      assertThat(a.issuer()).isEqualTo("https://acme.auth.test/");
      SSOJetClient v1 =
          idp.clientBuilder().domain("acme.auth.test").issuer("https://acme.auth.test/v1").build();
      assertThat(v1.issuer()).isEqualTo("https://acme.auth.test/v1/");
      SSOJetClient custom = idp.clientBuilder().issuer("urn:custom").build();
      assertThat(custom.issuer()).isEqualTo("urn:custom");
      assertThatThrownBy(() -> idp.clientBuilder().issuer("http://idp.test/v1").build())
          .hasMessageContaining("https");
      assertThatThrownBy(() -> idp.clientBuilder().issuer("https://idp.test/v1?x=1").build())
          .hasMessageContaining("query");
      assertThatThrownBy(() -> idp.clientBuilder().issuer(" ").build())
          .hasMessageContaining("empty");
      assertThat(idp.clientBuilder().issuer("not a uri ^").build().issuer())
          .isEqualTo("not a uri ^");
    }

    @Test
    void toStringHidesSecret() {
      assertThat(client.toString()).doesNotContain(MockOidc.CLIENT_SECRET).contains("[redacted]");
      assertThat(client.clientId()).isEqualTo(MockOidc.CLIENT_ID);
    }
  }

  @Nested
  class StartLogin {
    @Test
    void buildsAuthorizationUrlWithPkceStateAndNonce() {
      LoginRequest req =
          client.startLogin(
              LoginOptions.builder()
                  .returnTo("/dashboard?tab=1")
                  .loginHint("jane@example.com")
                  .prompt("login")
                  .param("organization", "acme")
                  .build());
      URI url = req.authorizationUrl();
      assertThat(url.toString()).startsWith(idp.base() + "/oauth2/authorize?");
      Map<String, String> q = query(url);
      LoginTransaction tx = req.transaction();
      assertThat(q)
          .containsEntry("response_type", "code")
          .containsEntry("client_id", MockOidc.CLIENT_ID)
          .containsEntry("redirect_uri", "https://app.example.com/auth/callback")
          .containsEntry("scope", SSOJetClient.DEFAULT_SCOPE)
          .containsEntry("state", tx.state())
          .containsEntry("nonce", tx.nonce())
          .containsEntry("code_challenge_method", "S256")
          .containsEntry("code_challenge", Pkce.challenge(tx.codeVerifier()))
          .containsEntry("login_hint", "jane@example.com")
          .containsEntry("prompt", "login")
          .containsEntry("organization", "acme");
      assertThat(tx.returnTo()).isEqualTo("/dashboard?tab=1");
      assertThat(tx.state()).hasSize(43);
      assertThat(tx.nonce()).hasSize(43).isNotEqualTo(tx.state());
      assertThat(tx.codeVerifier()).hasSize(43);
      assertThat(tx.toString()).doesNotContain(tx.state()).doesNotContain(tx.codeVerifier());
    }

    @Test
    void everyLoginHasFreshSecrets() {
      LoginTransaction a = login();
      LoginTransaction b = login();
      assertThat(a.state()).isNotEqualTo(b.state());
      assertThat(a.nonce()).isNotEqualTo(b.nonce());
      assertThat(a.codeVerifier()).isNotEqualTo(b.codeVerifier());
    }

    @Test
    void refusesReservedParamsAndUnsafeReturnTo() {
      assertThatThrownBy(
              () -> client.startLogin(LoginOptions.builder().param("nonce", "fixed").build()))
          .isInstanceOf(ConfigurationException.class);
      LoginRequest req =
          client.startLogin(LoginOptions.builder().returnTo("https://evil.test/").build());
      assertThat(req.transaction().returnTo()).isEqualTo("/");
    }

    @Test
    void configuredParamsAndCustomScope() {
      SSOJetClient c =
          idp.clientBuilder()
              .scope("openid email")
              .authorizationParam("connection", "google")
              .build();
      Map<String, String> q = query(c.startLogin().authorizationUrl());
      assertThat(q).containsEntry("scope", "openid email").containsEntry("connection", "google");
    }

    @Test
    void pkceMatchesRfc7636Example() {
      assertThat(Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
          .isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
      assertThat(Pkce.newVerifier()).matches("[A-Za-z0-9_-]{43}");
    }
  }

  @Nested
  class Callback {
    @Test
    void exchangesCodeAndVerifiesIdToken() {
      LoginTransaction tx = login();
      CallbackResult r = complete(tx, idp.idToken(tx.nonce()));
      assertThat(r.claims().subject()).isEqualTo("user_1");
      assertThat(r.claims().email()).isEqualTo("jane@example.com");
      assertThat(r.claims().emailVerified()).isTrue();
      assertThat(r.claims().name()).isEqualTo("Jane Doe");
      assertThat(r.claims().issuer()).isEqualTo(MockOidc.ISSUER);
      assertThat(r.claims().audience()).containsExactly(MockOidc.CLIENT_ID);
      assertThat(r.claims().expiresAt()).isAfter(Instant.now());
      assertThat(r.claims().issuedAt()).isBefore(Instant.now().plusSeconds(1));
      assertThat(r.claims().get("nonce")).isEqualTo(tx.nonce());
      assertThat(r.claims().getString("email_verified")).isNull();
      assertThat(r.claims().asMap()).containsKey("sub");
      assertThat(r.claims().toString()).contains("user_1");
      assertThat(r.tokens().accessToken()).isEqualTo("at_1");
      assertThat(r.tokens().refreshToken()).isEqualTo("rt_1");
      assertThat(r.tokens().tokenType()).isEqualTo("Bearer");
      assertThat(r.tokens().toString()).doesNotContain("at_1").doesNotContain("rt_1");
      assertThat(r.returnTo()).isEqualTo("/");

      LoggedRequest req = wm.findAll(postRequestedFor(urlPathEqualTo("/oauth2/token"))).get(0);
      Map<String, String> f = form(req.getBodyAsString());
      assertThat(f)
          .containsEntry("grant_type", "authorization_code")
          .containsEntry("code", "code_1")
          .containsEntry("code_verifier", tx.codeVerifier())
          .containsEntry("redirect_uri", "https://app.example.com/auth/callback")
          .doesNotContainKey("client_secret");
      assertThat(req.getHeader("Content-Type")).isEqualTo("application/x-www-form-urlencoded");
      // client_secret_basic with the credentials form-encoded first (RFC 6749 2.3.1).
      String basic = req.getHeader("Authorization").substring("Basic ".length());
      String decoded = new String(Base64.getDecoder().decode(basic), StandardCharsets.UTF_8);
      assertThat(decoded).isEqualTo("client_123:s3cret%3Awith%26reserved%3Dchars");
    }

    @Test
    void usesClientSecretPostWhenOffered() {
      ObjectNode doc = idp.discoveryDoc();
      doc.putArray("token_endpoint_auth_methods_supported").add("client_secret_post");
      idp.stubDiscovery(doc);
      LoginTransaction tx = login();
      complete(tx, idp.idToken(tx.nonce()));
      LoggedRequest req = wm.findAll(postRequestedFor(urlPathEqualTo("/oauth2/token"))).get(0);
      assertThat(form(req.getBodyAsString()))
          .containsEntry("client_id", MockOidc.CLIENT_ID)
          .containsEntry("client_secret", MockOidc.CLIENT_SECRET);
      assertThat(req.containsHeader("Authorization")).isFalse();
    }

    @Test
    void rejectsProviderError() {
      LoginTransaction tx = login();
      assertThatThrownBy(
              () ->
                  client.handleCallback(
                      new CallbackParams(null, tx.state(), "access_denied", "User cancelled"), tx))
          .isInstanceOf(CallbackException.class)
          .hasMessageContaining("access_denied")
          .hasMessageContaining("User cancelled");
      assertThatThrownBy(() -> client.handleCallback(new CallbackParams(null, null, "x", null), tx))
          .hasMessage("The identity provider returned \"x\"");
    }

    @Test
    void rejectsMissingOrExpiredTransaction() {
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", "s", null, null), null))
          .isInstanceOf(CallbackException.class)
          .hasMessageContaining("No login transaction");
      LoginTransaction old =
          new LoginTransaction("s", "n", "v", "/", Instant.now().minus(Duration.ofMinutes(11)));
      assertThatThrownBy(() -> client.handleCallback(new CallbackParams("c", "s", null, null), old))
          .isInstanceOf(CallbackException.class)
          .hasMessageContaining("expired");
    }

    @Test
    void stateMismatchFailsBeforeAnyNetworkCall() {
      LoginTransaction tx = login();
      int before = wm.getAllServeEvents().size();
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", "forged", null, null), tx))
          .isInstanceOf(CallbackException.class)
          .hasMessageContaining("State");
      assertThatThrownBy(() -> client.handleCallback(new CallbackParams("c", null, null, null), tx))
          .isInstanceOf(CallbackException.class);
      assertThat(wm.getAllServeEvents()).hasSize(before);
      wm.verify(0, postRequestedFor(urlPathEqualTo("/oauth2/token")));
    }

    @Test
    void rejectsMissingCode() {
      LoginTransaction tx = login();
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("", tx.state(), null, null), tx))
          .hasMessageContaining("authorization code");
    }

    @Test
    void reportsTokenEndpointErrorsWithoutSecrets() {
      LoginTransaction tx = login();
      idp.stubTokenStatus(400, "{\"error\":\"invalid_grant\",\"error_description\":\"Code used\"}");
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", tx.state(), null, null), tx))
          .isInstanceOf(TokenException.class)
          .hasMessage("Token request failed with \"invalid_grant\": Code used")
          .hasMessageNotContaining(MockOidc.CLIENT_SECRET);
      idp.stubTokenStatus(502, "<html>bad gateway</html>");
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", tx.state(), null, null), tx))
          .hasMessage("Token request failed with HTTP 502");
      idp.stubToken("{\"token_type\":\"Bearer\"}");
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", tx.state(), null, null), tx))
          .hasMessageContaining("access_token");
    }

    @Test
    void requiresIdToken() {
      LoginTransaction tx = login();
      assertThatThrownBy(() -> complete(tx, null))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining("id_token");
    }

    @Test
    void unreachableTokenEndpoint() {
      ObjectNode doc = idp.discoveryDoc();
      doc.put("token_endpoint", "http://127.0.0.1:1/token");
      idp.stubDiscovery(doc);
      LoginTransaction tx = login();
      assertThatThrownBy(
              () -> client.handleCallback(new CallbackParams("c", tx.state(), null, null), tx))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining("Could not reach the token endpoint");
    }

    @Test
    void parsesCallbackParams() {
      CallbackParams p =
          CallbackParams.fromParameterMap(
              Map.of("code", new String[] {"c"}, "state", new String[] {"s1", "s2"}));
      assertThat(p.code()).isEqualTo("c");
      assertThat(p.state()).isNull();
      CallbackParams m =
          CallbackParams.fromMultiValueMap(
              Map.of("error", List.of("e"), "error_description", List.of("d")));
      assertThat(m.error()).isEqualTo("e");
      assertThat(m.errorDescription()).isEqualTo("d");
    }
  }

  @Nested
  class IdTokenVerification {
    String nonce = "n-1";

    void rejects(String token, String message) {
      assertThatThrownBy(() -> client.verifyIdToken(token, nonce))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining(message);
    }

    @Test
    void acceptsValidTokenAndSkipsNonceWhenNull() {
      assertThat(client.verifyIdToken(idp.idToken(nonce), nonce).subject()).isEqualTo("user_1");
      assertThat(client.verifyIdToken(idp.idToken(null), null).subject()).isEqualTo("user_1");
    }

    @Test
    void rejectsBadSignature() {
      String token = idp.idToken(nonce);
      String[] parts = token.split("\\.");
      String forged =
          parts[0]
              + "."
              + Base64URL.encode(
                  MockOidc.claims(nonce)
                      .subject("admin")
                      .build()
                      .toString()
                      .getBytes(StandardCharsets.UTF_8))
              + "."
              + parts[2];
      rejects(forged, "verification failed");
    }

    @Test
    void rejectsWrongIssuerAndAudience() {
      rejects(idp.idToken(nonce, b -> b.issuer("https://evil.test/")), "verification failed");
      rejects(idp.idToken(nonce, b -> b.issuer("https://idp.test")), "verification failed");
      rejects(idp.idToken(nonce, b -> b.audience("other")), "verification failed");
      assertThat(
              client
                  .verifyIdToken(
                      idp.idToken(nonce, b -> b.audience(List.of("other", MockOidc.CLIENT_ID))),
                      nonce)
                  .audience())
          .contains(MockOidc.CLIENT_ID);
    }

    @Test
    void rejectsExpiredAndMissingTimes() {
      rejects(
          idp.idToken(nonce, b -> b.expirationTime(Date.from(Instant.now().minusSeconds(120)))),
          "expired");
      rejects(idp.idToken(nonce, b -> b.expirationTime(null)), "exp");
      rejects(idp.idToken(nonce, b -> b.issueTime(null)), "iat");
      rejects(idp.idToken(nonce, b -> b.subject(null)), "sub");
      rejects(idp.idToken(nonce, b -> b.subject("")), "sub");
      rejects(
          idp.idToken(nonce, b -> b.notBeforeTime(Date.from(Instant.now().plusSeconds(300)))),
          "verification failed");
      rejects(
          idp.idToken(nonce, b -> b.issueTime(Date.from(Instant.now().plusSeconds(300)))), "iat");
    }

    @Test
    void toleratesSmallClockSkew() {
      String token =
          idp.idToken(nonce, b -> b.expirationTime(Date.from(Instant.now().minusSeconds(30))));
      assertThat(client.verifyIdToken(token, nonce).subject()).isEqualTo("user_1");
    }

    @Test
    void rejectsNonceMismatch() {
      rejects(idp.idToken("other"), "nonce");
      rejects(idp.idToken(null), "nonce");
    }

    @Test
    void rejectsAlgNoneAndHs256() throws Exception {
      JWTClaimsSet claims = MockOidc.claims(nonce).build();
      String header =
          Base64URL.encode("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)).toString();
      String payload =
          Base64URL.encode(claims.toString().getBytes(StandardCharsets.UTF_8)).toString();
      rejects(header + "." + payload + ".", "not a signed JWT");
      // HS256 keyed with the public key bytes: the classic algorithm-confusion attack.
      byte[] secret = idp.key.toRSAPublicKey().getEncoded();
      rejects(MockOidc.signHs256(secret, claims), "verification failed");
      rejects("not.a.jwt", "not a signed JWT");
      rejects("", "missing");
    }

    @Test
    void unknownKidCausesExactlyOneRefetch() {
      // Prime the JWKS cache with key-1.
      client.verifyIdToken(idp.idToken(nonce), nonce);
      wm.verify(1, getRequestedFor(urlPathEqualTo("/.well-known/jwks.json")));

      // SSOJet rotates to key-2.
      idp.stubJwks(idp.key, idp.otherKey);
      String rotated = MockOidc.sign(idp.otherKey, MockOidc.claims(nonce).build());
      assertThat(client.verifyIdToken(rotated, nonce).subject()).isEqualTo("user_1");
      wm.verify(2, getRequestedFor(urlPathEqualTo("/.well-known/jwks.json")));

      // A forged token with a random kid: refused, and no further fetch inside the interval.
      for (int i = 0; i < 5; i++) {
        String unknown =
            MockOidc.sign(
                new com.nimbusds.jose.jwk.RSAKey.Builder(idp.key).keyID("random-" + i).build(),
                MockOidc.claims(nonce).build());
        assertThatThrownBy(() -> client.verifyIdToken(unknown, nonce))
            .isInstanceOf(TokenException.class);
      }
      wm.verify(2, getRequestedFor(urlPathEqualTo("/.well-known/jwks.json")));
    }

    @Test
    void jwksFetchFailure() {
      wm.stubFor(
          get(urlPathEqualTo("/.well-known/jwks.json")).willReturn(aResponse().withStatus(500)));
      rejects(idp.idToken(nonce), "verification failed");
    }
  }

  @Nested
  class Refresh {
    @Test
    void refreshesAndKeepsRefreshTokenWhenNotRotated() {
      idp.stubToken("{\"access_token\":\"at_2\",\"expires_in\":60}");
      TokenSet t = client.refresh("rt_old", "user_1");
      assertThat(t.accessToken()).isEqualTo("at_2");
      assertThat(t.refreshToken()).isEqualTo("rt_old");
      assertThat(t.idToken()).isNull();
      assertThat(t.expiresWithin(Clock.systemUTC(), Duration.ofSeconds(120))).isTrue();
      assertThat(t.expiresWithin(Clock.systemUTC(), Duration.ZERO)).isFalse();
      LoggedRequest req = wm.findAll(postRequestedFor(urlPathEqualTo("/oauth2/token"))).get(0);
      assertThat(form(req.getBodyAsString()))
          .containsEntry("grant_type", "refresh_token")
          .containsEntry("refresh_token", "rt_old");
    }

    @Test
    void verifiesReturnedIdTokenAndSubject() {
      idp.stubToken(idp.tokenResponse(idp.idToken(null)));
      TokenSet t = client.refresh("rt_old", "user_1");
      assertThat(t.refreshToken()).isEqualTo("rt_1");
      assertThat(client.refresh("rt_old", null).idToken()).isNotNull();
      assertThatThrownBy(() -> client.refresh("rt_old", "someone_else"))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining("different user");
      idp.stubToken(idp.tokenResponse(idp.idToken(null, b -> b.audience("x"))));
      assertThatThrownBy(() -> client.refresh("rt_old", "user_1"))
          .isInstanceOf(TokenException.class);
    }

    @Test
    void requiresRefreshToken() {
      assertThatThrownBy(() -> client.refresh(null, null)).hasMessageContaining("offline_access");
      assertThatThrownBy(() -> client.refresh("", null)).isInstanceOf(TokenException.class);
    }
  }

  @Nested
  class UserInfoAndLogout {
    @Test
    void callsUserinfoWithBearer() {
      wm.stubFor(
          get(urlPathEqualTo("/userinfo"))
              .withHeader("Authorization", equalTo("Bearer at_1"))
              .willReturn(
                  okJson(
                      "{\"sub\":\"user_1\",\"email\":\"jane@example.com\",\"email_verified\":true,\"name\":\"Jane\",\"x\":1}")));
      UserInfo info = client.userInfo("at_1");
      assertThat(info.subject()).isEqualTo("user_1");
      assertThat(info.email()).isEqualTo("jane@example.com");
      assertThat(info.emailVerified()).isTrue();
      assertThat(info.name()).isEqualTo("Jane");
      assertThat(info.claims()).containsEntry("x", 1);
    }

    @Test
    void userinfoFailures() {
      wm.stubFor(get(urlPathEqualTo("/userinfo")).willReturn(aResponse().withStatus(401)));
      assertThatThrownBy(() -> client.userInfo("bad"))
          .isInstanceOf(TokenException.class)
          .hasMessageContaining("401");
      wm.stubFor(get(urlPathEqualTo("/userinfo")).willReturn(okJson("{\"email\":\"x\"}")));
      assertThatThrownBy(() -> client.userInfo("at")).hasMessageContaining("no sub");
      assertThatThrownBy(() -> client.userInfo("")).isInstanceOf(TokenException.class);
      ObjectNode doc = idp.discoveryDoc();
      doc.remove("userinfo_endpoint");
      idp.stubDiscovery(doc);
      SSOJetClient c = idp.clientBuilder().build();
      assertThatThrownBy(() -> c.userInfo("at")).isInstanceOf(DiscoveryException.class);
    }

    @Test
    void logoutIsLocalWithoutEndSessionEndpoint() {
      assertThat(client.logoutUrl(URI.create("https://app.example.com/"), "idt")).isEmpty();
      assertThat(client.revokeToken("rt", "refresh_token")).isFalse();
    }

    @Test
    void logoutUrlWhenAdvertised() {
      ObjectNode doc = idp.discoveryDoc();
      doc.put("end_session_endpoint", idp.base() + "/oauth2/logout?x=1#frag");
      doc.put("revocation_endpoint", idp.base() + "/oauth2/revoke");
      idp.stubDiscovery(doc);
      SSOJetClient c = idp.clientBuilder().build();
      URI url = c.logoutUrl(URI.create("https://app.example.com/bye"), "idt").orElseThrow();
      assertThat(url.toString()).startsWith(idp.base() + "/oauth2/logout?x=1&");
      assertThat(query(url))
          .containsEntry("client_id", MockOidc.CLIENT_ID)
          .containsEntry("post_logout_redirect_uri", "https://app.example.com/bye")
          .containsEntry("id_token_hint", "idt");
      assertThat(query(c.logoutUrl(null, null).orElseThrow())).containsOnlyKeys("x", "client_id");

      wm.stubFor(post(urlPathEqualTo("/oauth2/revoke")).willReturn(aResponse().withStatus(200)));
      assertThat(c.revokeToken("rt", "refresh_token")).isTrue();
      LoggedRequest req = wm.findAll(postRequestedFor(urlPathEqualTo("/oauth2/revoke"))).get(0);
      assertThat(form(req.getBodyAsString()))
          .containsEntry("token", "rt")
          .containsEntry("token_type_hint", "refresh_token");
      wm.stubFor(
          post(urlPathEqualTo("/oauth2/revoke"))
              .willReturn(
                  aResponse().withStatus(400).withBody("{\"error\":\"unsupported_token_type\"}")));
      assertThatThrownBy(() -> c.revokeToken("rt", null))
          .hasMessageContaining("unsupported_token_type");
    }
  }

  @Nested
  class Discovery {
    @Test
    void cachesTheDocument() {
      client.metadata();
      client.metadata();
      client.startLogin();
      wm.verify(1, getRequestedFor(urlPathEqualTo("/.well-known/openid-configuration")));
      ProviderMetadata m = client.metadata();
      assertThat(m.issuer()).isEqualTo(MockOidc.ISSUER);
      assertThat(m.codeChallengeMethods()).containsExactly("S256");
      assertThat(m.endSessionEndpoint()).isNull();
    }

    @Test
    void refetchesAfterTtlAndKeepsStaleCopyOnFailure() {
      MutableClock clock = new MutableClock();
      SSOJetClient c =
          idp.clientBuilder().clock(clock).discoveryCacheTtl(Duration.ofMinutes(5)).build();
      c.metadata();
      clock.advance(Duration.ofMinutes(6));
      wm.stubFor(
          get(urlPathEqualTo("/.well-known/openid-configuration"))
              .willReturn(aResponse().withStatus(503)));
      assertThat(c.metadata().issuer()).isEqualTo(MockOidc.ISSUER);
      wm.verify(2, getRequestedFor(urlPathEqualTo("/.well-known/openid-configuration")));
      // The stale copy is kept for another TTL before trying again.
      c.metadata();
      wm.verify(2, getRequestedFor(urlPathEqualTo("/.well-known/openid-configuration")));
      clock.advance(Duration.ofMinutes(6));
      ObjectNode doc = idp.discoveryDoc();
      doc.put("jwks_uri", idp.base() + "/keys-v2");
      idp.stubDiscovery(doc);
      assertThat(c.metadata().jwksUri().getPath()).isEqualTo("/keys-v2");
    }

    @Test
    void rejectsBadDocuments() {
      ObjectNode doc = idp.discoveryDoc();
      doc.put("issuer", "https://evil.test/");
      idp.stubDiscovery(doc);
      assertThatThrownBy(() -> idp.clientBuilder().build().metadata())
          .isInstanceOf(DiscoveryException.class)
          .hasMessageContaining("does not match");

      for (String field :
          List.of("issuer", "authorization_endpoint", "token_endpoint", "jwks_uri")) {
        ObjectNode d = idp.discoveryDoc();
        d.remove(field);
        idp.stubDiscovery(d);
        assertThatThrownBy(() -> idp.clientBuilder().build().metadata())
            .isInstanceOf(DiscoveryException.class)
            .hasMessageContaining(field);
      }

      ObjectNode insecure = idp.discoveryDoc();
      insecure.put("token_endpoint", "http://idp.test/token");
      idp.stubDiscovery(insecure);
      assertThatThrownBy(() -> idp.clientBuilder().build().metadata())
          .hasMessageContaining("https");

      ObjectNode invalid = idp.discoveryDoc();
      invalid.put("jwks_uri", "http://bad uri");
      idp.stubDiscovery(invalid);
      assertThatThrownBy(() -> idp.clientBuilder().build().metadata())
          .hasMessageContaining("invalid");

      wm.stubFor(get(urlPathEqualTo("/.well-known/openid-configuration")).willReturn(okJson("[]")));
      assertThatThrownBy(() -> idp.clientBuilder().build().metadata())
          .hasMessageContaining("not a JSON object");

      wm.stubFor(
          get(urlPathEqualTo("/.well-known/openid-configuration"))
              .willReturn(aResponse().withStatus(404)));
      assertThatThrownBy(() -> idp.clientBuilder().build().metadata()).hasMessageContaining("404");
    }

    @Test
    void unreachable() {
      SSOJetClient c =
          idp.clientBuilder()
              .discoveryUrl(URI.create("http://127.0.0.1:1/.well-known/openid-configuration"))
              .build();
      assertThatThrownBy(c::metadata)
          .isInstanceOf(DiscoveryException.class)
          .hasMessageContaining("Could not reach");
    }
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
