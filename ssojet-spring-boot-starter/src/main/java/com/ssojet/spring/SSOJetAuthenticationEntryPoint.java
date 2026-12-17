package com.ssojet.spring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.util.UrlPathHelper;

/**
 * Sends an unauthenticated browser to the login endpoint, remembering where it was going. Requests
 * that are not page navigations (no {@code text/html} in {@code Accept}) get a 401 instead.
 */
final class SSOJetAuthenticationEntryPoint implements AuthenticationEntryPoint {
  private final String loginPath;
  private final UrlPathHelper paths = new UrlPathHelper();

  SSOJetAuthenticationEntryPoint(String loginPath) {
    this.loginPath = loginPath;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    String accept = request.getHeader("Accept");
    boolean page =
        "GET".equals(request.getMethod()) && accept != null && accept.contains("text/html");
    if (!page) {
      response.setHeader("WWW-Authenticate", "Bearer");
      response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
      return;
    }
    String target = paths.getPathWithinApplication(request);
    if (request.getQueryString() != null) {
      target += "?" + request.getQueryString();
    }
    response.sendRedirect(
        request.getContextPath()
            + loginPath
            + "?returnTo="
            + URLEncoder.encode(target, StandardCharsets.UTF_8));
  }
}
