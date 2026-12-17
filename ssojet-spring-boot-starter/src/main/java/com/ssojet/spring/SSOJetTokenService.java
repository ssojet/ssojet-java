package com.ssojet.spring;

import com.ssojet.TokenException;
import com.ssojet.oidc.SSOJetClient;
import com.ssojet.oidc.TokenSet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.util.WebUtils;

/**
 * Gives the signed-in user's access token, refreshing it first when it expires within a minute.
 * Refreshed tokens are saved back into the session.
 */
public class SSOJetTokenService {
  private static final Duration REFRESH_MARGIN = Duration.ofSeconds(60);

  private final SSOJetClient client;
  private final SecurityContextRepository repository;
  private final Clock clock;
  private SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

  /**
   * Creates the service.
   *
   * @param client the SSOJet client
   */
  public SSOJetTokenService(SSOJetClient client) {
    this(client, new HttpSessionSecurityContextRepository(), Clock.systemUTC());
  }

  SSOJetTokenService(SSOJetClient client, SecurityContextRepository repository, Clock clock) {
    this.client = client;
    this.repository = repository;
    this.clock = clock;
  }

  void setSecurityContextHolderStrategy(SecurityContextHolderStrategy holder) {
    this.holder = holder;
  }

  /**
   * The current user's access token, refreshed when needed.
   *
   * @param request the current request
   * @param response the current response
   * @return the access token
   * @throws TokenException when no SSOJet user is signed in or the refresh fails
   */
  public String getAccessToken(HttpServletRequest request, HttpServletResponse response) {
    Object mutex =
        request.getSession(false) != null ? WebUtils.getSessionMutex(request.getSession()) : this;
    synchronized (mutex) {
      Authentication auth = holder.getContext().getAuthentication();
      if (!(auth instanceof SSOJetAuthenticationToken token)) {
        throw new TokenException("No SSOJet user is signed in");
      }
      TokenSet tokens = token.getTokens();
      if (!tokens.expiresWithin(clock, REFRESH_MARGIN)) {
        return tokens.accessToken();
      }
      TokenSet refreshed = client.refresh(tokens.refreshToken(), token.getName());
      SecurityContext context = holder.createEmptyContext();
      context.setAuthentication(token.withTokens(refreshed));
      holder.setContext(context);
      repository.saveContext(context, request, response);
      return refreshed.accessToken();
    }
  }
}
