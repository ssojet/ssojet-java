package com.ssojet.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssojet.oidc.SSOJetClient;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

class SSOJetLoginFilterTest {
  SSOJetClient unreachable =
      SSOJetClient.builder()
          .domain("idp.test")
          .clientId("c")
          .clientSecret("s")
          .redirectUri("https://app.example.com/auth/callback")
          .discoveryUrl(URI.create("http://127.0.0.1:1/.well-known/openid-configuration"))
          .build();

  SSOJetLoginFilter filter =
      new SSOJetLoginFilter(
          unreachable,
          "/auth/login",
          "/auth/callback",
          claims -> List.of(new SimpleGrantedAuthority("ROLE_USER")),
          new HttpSessionSecurityContextRepository());

  @Test
  void loginAnswers503WhenSsojetIsUnreachable() throws Exception {
    filter.setSecurityContextHolderStrategy(SecurityContextHolder.getContextHolderStrategy());
    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/auth/login");
    MockHttpServletResponse res = new MockHttpServletResponse();
    filter.doFilter(req, res, new MockFilterChain());
    assertThat(res.getStatus()).isEqualTo(503);
    assertThat(res.getContentAsString()).isEqualTo("Login is unavailable");
    assertThat(req.getSession(false)).isNull();
  }

  @Test
  void passesOtherRequestsThrough() throws Exception {
    for (String[] r :
        new String[][] {{"POST", "/auth/login"}, {"GET", "/other"}, {"POST", "/auth/callback"}}) {
      MockHttpServletRequest req = new MockHttpServletRequest(r[0], r[1]);
      MockFilterChain chain = new MockFilterChain();
      filter.doFilter(req, new MockHttpServletResponse(), chain);
      assertThat(chain.getRequest()).isSameAs(req);
    }
  }

  @Test
  void respectsContextPath() throws Exception {
    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/app/auth/callback");
    req.setContextPath("/app");
    req.setParameter("state", "s");
    MockHttpServletResponse res = new MockHttpServletResponse();
    filter.doFilter(req, res, new MockFilterChain());
    assertThat(res.getStatus()).isEqualTo(400);
  }
}
