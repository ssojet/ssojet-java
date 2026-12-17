package com.ssojet.spring;

import com.ssojet.oidc.IdTokenClaims;
import java.io.Serializable;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * The signed-in user: the verified claims of their ID token. Inject it with
 * {@code @AuthenticationPrincipal SSOJetUser user}.
 */
public final class SSOJetUser implements AuthenticatedPrincipal, Serializable {
  private static final long serialVersionUID = 1L;

  private final IdTokenClaims claims;

  /**
   * Wraps verified claims.
   *
   * @param claims the claims
   */
  public SSOJetUser(IdTokenClaims claims) {
    this.claims = Objects.requireNonNull(claims, "claims");
  }

  /**
   * The user ID ({@code sub}).
   *
   * @return the subject
   */
  @Override
  public String getName() {
    return claims.subject();
  }

  /**
   * The user ID ({@code sub}).
   *
   * @return the subject
   */
  public String getId() {
    return claims.subject();
  }

  /**
   * The email.
   *
   * @return the email, or null
   */
  public String getEmail() {
    return claims.email();
  }

  /**
   * Whether the email is verified.
   *
   * @return true when verified
   */
  public boolean isEmailVerified() {
    return claims.emailVerified();
  }

  /**
   * The display name.
   *
   * @return the name, or null
   */
  public String getDisplayName() {
    return claims.name();
  }

  /**
   * The verified ID token claims.
   *
   * @return the claims
   */
  public IdTokenClaims getClaims() {
    return claims;
  }

  /**
   * Every claim.
   *
   * @return an unmodifiable map
   */
  public Map<String, Object> getAttributes() {
    return claims.asMap();
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof SSOJetUser other && getName().equals(other.getName());
  }

  @Override
  public int hashCode() {
    return getName().hashCode();
  }

  @Override
  public String toString() {
    return "SSOJetUser[" + getName() + "]";
  }
}
