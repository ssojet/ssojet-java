package com.ssojet.spring;

import com.ssojet.SSOJetException;
import com.ssojet.oidc.ReturnTo;
import com.ssojet.oidc.SSOJetClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

/**
 * After the local session is gone, picks the landing page: the request's {@code returnTo} parameter
 * when it is a safe same-origin path, else the configured post-logout redirect URI or path. Then
 * sends the browser to SSOJet's end-session endpoint when the discovery document advertises one,
 * otherwise to the post-logout path. SSOJet advertises none today, so logout is local; this
 * switches to RP-initiated logout once it does.
 */
final class SSOJetLogoutSuccessHandler implements LogoutSuccessHandler {
  private final SSOJetClient client;
  private final String appBaseUrl;
  private final String postLogoutPath;
  private final String postLogoutRedirectUri;

  SSOJetLogoutSuccessHandler(SSOJetClient client, String appBaseUrl, String postLogoutPath) {
    this(client, appBaseUrl, postLogoutPath, null);
  }

  SSOJetLogoutSuccessHandler(
      SSOJetClient client, String appBaseUrl, String postLogoutPath, String postLogoutRedirectUri) {
    this.client = client;
    this.appBaseUrl = appBaseUrl;
    this.postLogoutPath = postLogoutPath;
    this.postLogoutRedirectUri = postLogoutRedirectUri;
  }

  @Override
  public void onLogoutSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException {
    response.setHeader("Cache-Control", "no-store");
    String idToken =
        authentication instanceof SSOJetAuthenticationToken t ? t.getTokens().idToken() : null;
    String returnTo = request.getParameter("returnTo");
    String absolute;
    String local;
    if (returnTo != null && ReturnTo.isSafe(returnTo)) {
      absolute = appBaseUrl + returnTo;
      local = request.getContextPath() + returnTo;
    } else if (postLogoutRedirectUri != null) {
      absolute = postLogoutRedirectUri;
      local = postLogoutRedirectUri;
    } else {
      absolute = appBaseUrl + postLogoutPath;
      local = request.getContextPath() + postLogoutPath;
    }
    Optional<URI> idp;
    try {
      idp = client.logoutUrl(URI.create(absolute), idToken);
    } catch (SSOJetException | IllegalArgumentException e) {
      idp = Optional.empty();
    }
    response.sendRedirect(idp.isPresent() ? idp.get().toString() : local);
  }
}
