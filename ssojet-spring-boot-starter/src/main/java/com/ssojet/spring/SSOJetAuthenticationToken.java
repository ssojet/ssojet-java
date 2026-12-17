package com.ssojet.spring;

import com.ssojet.oidc.TokenSet;
import java.util.Collection;
import java.util.Objects;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

/**
 * An authenticated SSOJet session. The tokens are held server side, in the session's security
 * context; they are never exposed as credentials.
 */
public final class SSOJetAuthenticationToken extends AbstractAuthenticationToken {
  private static final long serialVersionUID = 1L;

  private final SSOJetUser user;
  private final TokenSet tokens;

  /**
   * Creates an authenticated token.
   *
   * @param user the user
   * @param tokens the user's tokens
   * @param authorities the granted authorities
   */
  public SSOJetAuthenticationToken(
      SSOJetUser user, TokenSet tokens, Collection<? extends GrantedAuthority> authorities) {
    super(authorities);
    this.user = Objects.requireNonNull(user, "user");
    this.tokens = Objects.requireNonNull(tokens, "tokens");
    setAuthenticated(true);
  }

  @Override
  public SSOJetUser getPrincipal() {
    return user;
  }

  /**
   * Always empty: tokens are available from {@link #getTokens()} only.
   *
   * @return an empty string
   */
  @Override
  public Object getCredentials() {
    return "";
  }

  /**
   * The user's tokens. Prefer {@link SSOJetTokenService#getAccessToken}, which refreshes them.
   *
   * @return the tokens
   */
  public TokenSet getTokens() {
    return tokens;
  }

  /**
   * The same authentication with new tokens.
   *
   * @param newTokens the tokens
   * @return a new token
   */
  public SSOJetAuthenticationToken withTokens(TokenSet newTokens) {
    SSOJetAuthenticationToken t = new SSOJetAuthenticationToken(user, newTokens, getAuthorities());
    t.setDetails(getDetails());
    return t;
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof SSOJetAuthenticationToken other
        && super.equals(other)
        && user.equals(other.user);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), user);
  }
}
