package com.ssojet.oidc;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The claims of a verified ID token. Only obtained from {@link SSOJetClient}, after the signature,
 * issuer, audience, expiry and nonce have been checked.
 */
public final class IdTokenClaims implements Serializable {
  private static final long serialVersionUID = 1L;

  private final LinkedHashMap<String, Object> claims;

  IdTokenClaims(Map<String, Object> claims) {
    this.claims = new LinkedHashMap<>(claims);
  }

  /**
   * The user's ID ({@code sub}).
   *
   * @return the subject, never null
   */
  public String subject() {
    return (String) claims.get("sub");
  }

  /**
   * The issuer ({@code iss}).
   *
   * @return the issuer
   */
  public String issuer() {
    return getString("iss");
  }

  /**
   * The audience ({@code aud}), always as a list.
   *
   * @return the audience values
   */
  public List<String> audience() {
    Object aud = claims.get("aud");
    if (aud instanceof String s) {
      return List.of(s);
    }
    if (aud instanceof List<?> list) {
      return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }
    return List.of();
  }

  /**
   * Expiry ({@code exp}).
   *
   * @return the expiry
   */
  public Instant expiresAt() {
    return instant("exp");
  }

  /**
   * Issue time ({@code iat}).
   *
   * @return the issue time
   */
  public Instant issuedAt() {
    return instant("iat");
  }

  /**
   * The {@code email} claim.
   *
   * @return the email, or null
   */
  public String email() {
    return getString("email");
  }

  /**
   * The {@code email_verified} claim.
   *
   * @return true only when the claim is {@code true}
   */
  public boolean emailVerified() {
    return Boolean.TRUE.equals(claims.get("email_verified"));
  }

  /**
   * The {@code name} claim.
   *
   * @return the name, or null
   */
  public String name() {
    return getString("name");
  }

  /**
   * A string claim.
   *
   * @param name the claim name
   * @return its value, or null when absent or not a string
   */
  public String getString(String name) {
    return claims.get(name) instanceof String s ? s : null;
  }

  /**
   * A claim of any type, as parsed from JSON (String, Boolean, Long, Double, List, Map).
   *
   * @param name the claim name
   * @return its value, or null
   */
  public Object get(String name) {
    return claims.get(name);
  }

  /**
   * Every claim.
   *
   * @return an unmodifiable view
   */
  public Map<String, Object> asMap() {
    return Collections.unmodifiableMap(claims);
  }

  private Instant instant(String name) {
    Object v = claims.get(name);
    if (v instanceof java.util.Date d) {
      return d.toInstant();
    }
    return v instanceof Number n ? Instant.ofEpochSecond(n.longValue()) : null;
  }

  @Override
  public String toString() {
    return "IdTokenClaims[sub=" + subject() + ", iss=" + issuer() + "]";
  }
}
