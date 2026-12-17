package com.ssojet.oidc;

import com.ssojet.internal.Secrets;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Tokens from the token endpoint. {@link #toString()} never prints them.
 *
 * @param accessToken the access token
 * @param refreshToken the refresh token, or null
 * @param idToken the ID token, or null
 * @param tokenType the token type, normally {@code Bearer}
 * @param scope the granted scope, or null
 * @param expiresAt when the access token expires
 */
public record TokenSet(
    String accessToken,
    String refreshToken,
    String idToken,
    String tokenType,
    String scope,
    Instant expiresAt)
    implements Serializable {

  /**
   * Whether the access token expires within {@code skew} from now.
   *
   * @param clock the clock
   * @param skew how early to treat it as expired
   * @return true when it should be refreshed
   */
  public boolean expiresWithin(Clock clock, Duration skew) {
    return !expiresAt.isAfter(clock.instant().plus(skew));
  }

  @Override
  public String toString() {
    return "TokenSet[accessToken="
        + Secrets.redact(accessToken)
        + ", refreshToken="
        + Secrets.redact(refreshToken)
        + ", idToken="
        + Secrets.redact(idToken)
        + ", tokenType="
        + tokenType
        + ", scope="
        + scope
        + ", expiresAt="
        + expiresAt
        + "]";
  }
}
