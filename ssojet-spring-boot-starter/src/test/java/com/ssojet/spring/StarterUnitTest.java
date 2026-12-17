package com.ssojet.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.ssojet.TokenException;
import com.ssojet.oidc.SSOJetClient;
import com.ssojet.oidc.TokenSet;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class StarterUnitTest {
  static final WireMockServer SERVER =
      new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
  static final TestIdp IDP;

  static {
    SERVER.start();
    IDP = new TestIdp(SERVER);
  }

  @AfterAll
  static void stop() {
    SERVER.stop();
  }

  SSOJetAuthenticationToken token() {
    SSOJetClient c = IDP.client("https://app.example.com");
    IDP.stubDiscovery("");
    SSOJetUser user = new SSOJetUser(c.verifyIdToken(IDP.idToken(null), null));
    TokenSet tokens =
        new TokenSet("at", "rt", "idt", "Bearer", null, Instant.now().plusSeconds(600));
    SSOJetAuthenticationToken t =
        new SSOJetAuthenticationToken(
            user, tokens, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    return t;
  }

  @Test
  void entryPointAnswers401ToNonNavigations() throws Exception {
    SSOJetAuthenticationEntryPoint ep = new SSOJetAuthenticationEntryPoint("/auth/login");
    MockHttpServletResponse post = new MockHttpServletResponse();
    MockHttpServletRequest postReq = new MockHttpServletRequest("POST", "/x");
    postReq.addHeader("Accept", "text/html");
    ep.commence(postReq, post, null);
    assertThat(post.getStatus()).isEqualTo(401);
    MockHttpServletResponse none = new MockHttpServletResponse();
    ep.commence(new MockHttpServletRequest("GET", "/x"), none, null);
    assertThat(none.getStatus()).isEqualTo(401);
    assertThat(none.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    MockHttpServletRequest page = new MockHttpServletRequest("GET", "/app/x");
    page.setContextPath("/app");
    page.addHeader("Accept", "text/html");
    MockHttpServletResponse res = new MockHttpServletResponse();
    ep.commence(page, res, null);
    assertThat(res.getRedirectedUrl()).isEqualTo("/app/auth/login?returnTo=%2Fx");
  }

  @Test
  void equalityOfPrincipalAndToken() {
    SSOJetAuthenticationToken t = token();
    assertThat(t.getPrincipal()).isNotEqualTo("user_1").isEqualTo(t.getPrincipal());
    assertThat(t).isNotEqualTo("x");
    assertThat(t.getPrincipal().hashCode()).isEqualTo("user_1".hashCode());
    SSOJetAuthenticationToken other =
        new SSOJetAuthenticationToken(t.getPrincipal(), t.getTokens(), List.of());
    assertThat(t).isNotEqualTo(other);
  }

  @Test
  void tokenServiceRequiresSsojetUser() {
    SSOJetTokenService service = new SSOJetTokenService(IDP.client("https://app.example.com"));
    service.setSecurityContextHolderStrategy(SecurityContextHolder.getContextHolderStrategy());
    try {
      SecurityContextHolder.getContext()
          .setAuthentication(new TestingAuthenticationToken("u", "p"));
      assertThatThrownBy(
              () ->
                  service.getAccessToken(
                      new MockHttpServletRequest(), new MockHttpServletResponse()))
          .isInstanceOf(TokenException.class);
      SecurityContextHolder.getContext().setAuthentication(token());
      MockHttpServletRequest withSession = new MockHttpServletRequest();
      withSession.getSession(true);
      assertThat(service.getAccessToken(withSession, new MockHttpServletResponse()))
          .isEqualTo("at");
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  @Test
  void logoutRedirectsToSsojetWhenAdvertised() throws Exception {
    SSOJetAuthenticationToken auth = token();
    IDP.stubDiscovery(",\"end_session_endpoint\":\"" + SERVER.baseUrl() + "/logout\"");
    SSOJetClient c = IDP.client("https://app.example.com");
    SSOJetLogoutSuccessHandler h =
        new SSOJetLogoutSuccessHandler(c, "https://app.example.com", "/bye");
    MockHttpServletResponse res = new MockHttpServletResponse();
    h.onLogoutSuccess(new MockHttpServletRequest(), res, auth);
    assertThat(res.getRedirectedUrl())
        .startsWith(SERVER.baseUrl() + "/logout?")
        .contains("id_token_hint=idt")
        .contains("post_logout_redirect_uri=https%3A%2F%2Fapp.example.com%2Fbye");

    SSOJetClient down =
        SSOJetClient.builder()
            .domain("idp.test")
            .clientId("c")
            .clientSecret("s")
            .redirectUri("https://app.example.com/cb")
            .discoveryUrl(URI.create("http://127.0.0.1:1/.well-known/openid-configuration"))
            .build();
    MockHttpServletResponse local = new MockHttpServletResponse();
    MockHttpServletRequest req = new MockHttpServletRequest();
    req.setContextPath("/app");
    new SSOJetLogoutSuccessHandler(down, "https://app.example.com/app", "/")
        .onLogoutSuccess(req, local, null);
    assertThat(local.getRedirectedUrl()).isEqualTo("/app/");
  }

  @Test
  void logoutReturnToAndPostLogoutRedirectUri() throws Exception {
    IDP.stubDiscovery(",\"end_session_endpoint\":\"" + SERVER.baseUrl() + "/logout\"");
    SSOJetClient c = IDP.client("https://app.example.com");
    SSOJetLogoutSuccessHandler h =
        new SSOJetLogoutSuccessHandler(
            c, "https://app.example.com", "/bye", "https://app.example.com/signed-out");
    MockHttpServletRequest req = new MockHttpServletRequest();
    req.setParameter("returnTo", "/after");
    MockHttpServletResponse res = new MockHttpServletResponse();
    h.onLogoutSuccess(req, res, null);
    assertThat(res.getRedirectedUrl())
        .contains("post_logout_redirect_uri=https%3A%2F%2Fapp.example.com%2Fafter");

    req = new MockHttpServletRequest();
    req.setParameter("returnTo", "https://evil.test/");
    res = new MockHttpServletResponse();
    h.onLogoutSuccess(req, res, null);
    assertThat(res.getRedirectedUrl())
        .contains("post_logout_redirect_uri=https%3A%2F%2Fapp.example.com%2Fsigned-out")
        .doesNotContain("evil");

    IDP.stubDiscovery("");
    SSOJetClient local = IDP.client("https://app.example.com");
    res = new MockHttpServletResponse();
    new SSOJetLogoutSuccessHandler(
            local, "https://app.example.com", "/bye", "https://app.example.com/signed-out")
        .onLogoutSuccess(new MockHttpServletRequest(), res, null);
    assertThat(res.getRedirectedUrl()).isEqualTo("https://app.example.com/signed-out");
  }

  @Test
  void autoConfigurationEdgeCases() {
    ApplicationContextRunner runner =
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SSOJetAutoConfiguration.class));
    runner
        .withPropertyValues(
            "ssojet.domain=a.test",
            "ssojet.client-id=c",
            "ssojet.client-secret=s",
            "ssojet.app-base-url= ")
        .run(ctx -> assertThat(ctx).hasFailed());
    runner
        .withPropertyValues(
            "ssojet.domain=a.test",
            "ssojet.client-id=c",
            "ssojet.client-secret=s",
            "ssojet.app-base-url=https://app.test",
            "ssojet.clock-skew=",
            "ssojet.webhook.secret=w",
            "ssojet.webhook.tolerance=")
        .run(
            ctx -> {
              assertThat(ctx).hasNotFailed();
              assertThat(ctx.getBean(com.ssojet.webhooks.WebhookVerifier.class).toString())
                  .contains("PT5M");
            });
  }

  @Test
  void propertiesRoundTrip() {
    SSOJetProperties p = new SSOJetProperties();
    p.setLoginPath("/l");
    p.setCallbackPath("/c");
    p.setLogoutPath("/o");
    p.setPostLogoutPath("/p");
    p.setIssuer("i");
    p.setScope("openid");
    p.getManagement().setScope("read");
    assertThat(p.getLoginPath() + p.getCallbackPath() + p.getLogoutPath() + p.getPostLogoutPath())
        .isEqualTo("/l/c/o/p");
    assertThat(p.getIssuer() + p.getScope() + p.getManagement().getScope())
        .isEqualTo("iopenidread");
    p.setAppBaseUrl("https://x.test///");
    assertThat(SSOJetConfigurer.baseUrl(p)).isEqualTo("https://x.test");
  }
}
