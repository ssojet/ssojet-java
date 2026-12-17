package com.ssojet.spring;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.ssojet.oidc.SSOJetClient;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(
    classes = {TestApp.class, LoginFlowTest.Idp.class},
    properties = {
      "ssojet.domain=idp.test",
      "ssojet.client-id=client_123",
      "ssojet.client-secret=secret",
      "ssojet.app-base-url=https://app.example.com"
    })
@AutoConfigureMockMvc
class LoginFlowTest {
  static final WireMockServer SERVER =
      new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
  static final TestIdp IDP;

  static {
    SERVER.start();
    IDP = new TestIdp(SERVER);
  }

  @TestConfiguration
  static class Idp {
    @Bean
    SSOJetClient ssojetClient() {
      return IDP.client("https://app.example.com");
    }
  }

  @Autowired MockMvc mvc;

  @AfterAll
  static void stop() {
    SERVER.stop();
  }

  @BeforeEach
  void reset() {
    SERVER.resetAll();
    IDP.stubDiscovery("");
  }

  static Map<String, String> query(String url) {
    Map<String, String> out = new HashMap<>();
    for (String pair : URI.create(url).getRawQuery().split("&")) {
      int eq = pair.indexOf('=');
      out.put(
          pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
    }
    return out;
  }

  @Test
  void loginForwardsAllowlistedParamsOnly() throws Exception {
    String location =
        mvc.perform(
                get("/auth/login")
                    .param("connection_id", "conn_1")
                    .param("connection", "okta")
                    .param("organization", "org_1")
                    .param("login_hint", "a b+c@x.test&prompt=none")
                    .param("prompt", "login")
                    .param("max_age", "0")
                    .param("redirect_uri", "https://evil.test/cb")
                    .param("foo", "bar"))
            .andExpect(status().isFound())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    Map<String, String> q = query(location);
    assertThat(q)
        .containsEntry("connection_id", "conn_1")
        .containsEntry("connection", "okta")
        .containsEntry("organization", "org_1")
        .containsEntry("login_hint", "a b+c@x.test&prompt=none")
        .containsEntry("prompt", "login")
        .containsEntry("redirect_uri", "https://app.example.com/auth/callback")
        .doesNotContainKeys("max_age", "foo");
    assertThat(URI.create(location).getRawQuery())
        .doesNotContain("a b")
        .doesNotContain("x.test&prompt");
  }

  @Test
  void loginForwardsEachParamAlone() throws Exception {
    for (String name : SSOJetLoginFilter.FORWARDED_PARAMS) {
      String location =
          mvc.perform(get("/auth/login").param(name, "v/1"))
              .andReturn()
              .getResponse()
              .getRedirectedUrl();
      assertThat(query(location)).containsEntry(name, "v/1");
    }
  }

  @Test
  void logoutHonoursSafeReturnToOnly() throws Exception {
    MockHttpSession session = signIn("/", 300);
    mvc.perform(post("/auth/logout").param("returnTo", "/bye?x=1").session(session).with(csrf()))
        .andExpect(redirectedUrl("/bye?x=1"));
    session = signIn("/", 300);
    mvc.perform(
            post("/auth/logout")
                .param("returnTo", "https://evil.test/")
                .session(session)
                .with(csrf()))
        .andExpect(redirectedUrl("/"));
    session = signIn("/", 300);
    mvc.perform(post("/auth/logout").param("returnTo", "//evil.test").session(session).with(csrf()))
        .andExpect(redirectedUrl("/"));
  }

  /** Runs a full login and returns the authenticated session. */
  MockHttpSession signIn(String returnTo, int expiresIn) throws Exception {
    MvcResult login =
        mvc.perform(get("/auth/login").param("returnTo", returnTo))
            .andExpect(status().isFound())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn();
    String location = login.getResponse().getRedirectedUrl();
    assertThat(location).startsWith(SERVER.baseUrl() + "/authorize?");
    Map<String, String> q = query(location);
    assertThat(q)
        .containsEntry("redirect_uri", "https://app.example.com/auth/callback")
        .containsEntry("code_challenge_method", "S256");
    MockHttpSession anonymous = (MockHttpSession) login.getRequest().getSession(false);
    IDP.stubTokens(q.get("nonce"), expiresIn);
    MvcResult callback =
        mvc.perform(
                get("/auth/callback")
                    .param("code", "c1")
                    .param("state", q.get("state"))
                    .session(anonymous))
            .andExpect(status().isFound())
            .andReturn();
    MockHttpSession session = (MockHttpSession) callback.getRequest().getSession(false);
    // Session fixation: the pre-login session is gone, the new one has another ID.
    assertThat(anonymous.isInvalid()).isTrue();
    assertThat(session.getId()).isNotEqualTo(anonymous.getId());
    assertThat(session.getAttribute(SSOJetLoginFilter.TRANSACTIONS_ATTRIBUTE)).isNull();
    session.setAttribute("redirect", callback.getResponse().getRedirectedUrl());
    return session;
  }

  @Test
  void sendsBrowsersToLoginAndApisGet401() throws Exception {
    mvc.perform(get("/hello?x=1").accept(MediaType.TEXT_HTML))
        .andExpect(status().isFound())
        .andExpect(redirectedUrl("/auth/login?returnTo=%2Fhello%3Fx%3D1"));
    mvc.perform(get("/hello").accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void fullLogin() throws Exception {
    MockHttpSession session = signIn("/hello", 3600);
    assertThat(session.getAttribute("redirect")).isEqualTo("/hello");
    mvc.perform(get("/hello").session(session))
        .andExpect(status().isOk())
        .andExpect(content().string("hello user_1 jane@example.com"));
    SecurityContext ctx =
        (SecurityContext)
            session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    SSOJetAuthenticationToken auth = (SSOJetAuthenticationToken) ctx.getAuthentication();
    assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER");
    assertThat(auth.getCredentials()).isEqualTo("");
    assertThat(auth.getPrincipal().getAttributes()).containsKey("sub");
    assertThat(auth.getPrincipal().getDisplayName()).isEqualTo("Jane");
    assertThat(auth.getPrincipal().isEmailVerified()).isFalse();
    assertThat(auth.getPrincipal().getId()).isEqualTo("user_1");
    assertThat(auth.getPrincipal().toString()).isEqualTo("SSOJetUser[user_1]");
    assertThat(auth.getPrincipal()).isEqualTo(new SSOJetUser(auth.getPrincipal().getClaims()));
    assertThat(auth).isEqualTo(auth.withTokens(auth.getTokens()));
    assertThat(auth.hashCode()).isEqualTo(auth.withTokens(auth.getTokens()).hashCode());
    SERVER.verify(1, postRequestedFor(urlPathEqualTo("/token")));
    mvc.perform(get("/token").session(session)).andExpect(content().string("at_1"));
  }

  @Test
  void unsafeReturnToBecomesRoot() throws Exception {
    assertThat(signIn("//evil.test/x", 3600).getAttribute("redirect")).isEqualTo("/");
  }

  @Test
  void forgedOrReplayedCallbackFails() throws Exception {
    MvcResult login = mvc.perform(get("/auth/login")).andReturn();
    MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
    Map<String, String> q = query(login.getResponse().getRedirectedUrl());
    IDP.stubTokens(q.get("nonce"), 3600);

    mvc.perform(get("/auth/callback").param("code", "c").param("state", "forged").session(session))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("Login failed. Please try again."));
    SERVER.verify(0, postRequestedFor(urlPathEqualTo("/token")));

    mvc.perform(
            get("/auth/callback")
                .param("error", "<script>x</script>")
                .param("state", q.get("state"))
                .session(session))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("Login failed. Please try again."));
    // The error consumed the transaction: the real code cannot be used afterwards either.
    mvc.perform(
            get("/auth/callback")
                .param("code", "c")
                .param("state", q.get("state"))
                .session(session))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/auth/callback").param("code", "c").param("state", "x"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void keepsAFewPendingLoginsPerSession() throws Exception {
    MockHttpSession session = new MockHttpSession();
    String first = null;
    for (int i = 0; i < SSOJetLoginFilter.MAX_PENDING_LOGINS + 1; i++) {
      MvcResult r = mvc.perform(get("/auth/login").session(session)).andReturn();
      if (first == null) {
        first = query(r.getResponse().getRedirectedUrl()).get("state");
      }
    }
    SSOJetLoginFilter.Pending pending =
        (SSOJetLoginFilter.Pending) session.getAttribute(SSOJetLoginFilter.TRANSACTIONS_ATTRIBUTE);
    assertThat(pending.size()).isEqualTo(SSOJetLoginFilter.MAX_PENDING_LOGINS);
    assertThat(pending.take(first)).isNull();
  }

  @Test
  void logoutIsPostOnlyWithCsrf() throws Exception {
    MockHttpSession session = signIn("/hello", 3600);
    mvc.perform(post("/auth/logout").session(session)).andExpect(status().isForbidden());
    mvc.perform(get("/auth/logout").session(session)).andExpect(status().isNotFound());
    assertThat(session.isInvalid()).isFalse();
    mvc.perform(get("/hello").session(session)).andExpect(status().isOk());

    mvc.perform(post("/auth/logout").session(session).with(csrf()))
        .andExpect(status().isFound())
        .andExpect(redirectedUrl("/"));
    assertThat(session.isInvalid()).isTrue();
  }

  @Test
  void logoutGoesToSsojetWhenItAdvertisesEndSession() throws Exception {
    IDP.stubDiscovery(",\"end_session_endpoint\":\"" + SERVER.baseUrl() + "/logout\"");
    SSOJetClient c = IDP.client("https://app.example.com");
    assertThat(c.logoutUrl(null, null)).isPresent();
  }

  @Test
  void refreshesExpiringAccessToken() throws Exception {
    MockHttpSession session = signIn("/", 30);
    SERVER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(urlPathEqualTo("/token"))
            .willReturn(
                com.github.tomakehurst.wiremock.client.WireMock.okJson(
                    "{\"access_token\":\"at_2\",\"expires_in\":3600}")));
    mvc.perform(get("/token").session(session)).andExpect(content().string("at_2"));
    mvc.perform(get("/token").session(session)).andExpect(content().string("at_2"));
    SERVER.verify(2, postRequestedFor(urlPathEqualTo("/token")));
  }
}
