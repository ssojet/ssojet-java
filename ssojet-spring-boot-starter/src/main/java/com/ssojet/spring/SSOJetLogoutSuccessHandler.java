package com.ssojet.spring;

import com.ssojet.SSOJetException;
import com.ssojet.oidc.SSOJetClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

/**
 * After the local session is gone, sends the browser to SSOJet's end-session endpoint when the
 * discovery document advertises one, otherwise to the post-logout path. SSOJet advertises none
 * today, so logout is local; this switches to RP-initiated logout once it does.
 */
final class SSOJetLogoutSuccessHandler implements LogoutSuccessHandler {
  private final SSOJetClient client;
  private final String appBaseUrl;
  private final String postLogoutPath;

  SSOJetLogoutSuccessHandler(SSOJetClient client, String appBaseUrl, String postLogoutPath) {
    this.client = client;
    this.appBaseUrl = appBaseUrl;
    this.postLogoutPath = postLogoutPath;
  }

  @Override
  public void onLogoutSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException {
    response.setHeader("Cache-Control", "no-store");
    String idToken =
        authentication instanceof SSOJetAuthenticationToken t ? t.getTokens().idToken() : null;
    Optional<URI> idp;
    try {
      idp = client.logoutUrl(URI.create(appBaseUrl + postLogoutPath), idToken);
    } catch (SSOJetException e) {
      idp = Optional.empty();
    }
    if (idp.isPresent()) {
      response.sendRedirect(idp.get().toString());
    } else {
      response.sendRedirect(request.getContextPath() + postLogoutPath);
    }
  }
}
