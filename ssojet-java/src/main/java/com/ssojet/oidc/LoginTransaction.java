package com.ssojet.oidc;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * The secrets of one login attempt, kept server side (or in an encrypted cookie) between the
 * redirect to SSOJet and the callback. Use it once: discard it after {@link
 * SSOJetClient#handleCallback}, successful or not.
 *
 * @param state CSRF defence, compared with the callback's {@code state}
 * @param nonce replay defence, compared with the ID token's {@code nonce}
 * @param codeVerifier the PKCE verifier, sent only with the code exchange
 * @param returnTo the same-origin path to return to after login
 * @param createdAt when the login started
 */
public record LoginTransaction(
    String state, String nonce, String codeVerifier, String returnTo, Instant createdAt)
    implements Serializable {

  /**
   * Validates the fields.
   *
   * @param state the state
   * @param nonce the nonce
   * @param codeVerifier the verifier
   * @param returnTo the path to return to
   * @param createdAt when the login started
   */
  public LoginTransaction {
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(nonce, "nonce");
    Objects.requireNonNull(codeVerifier, "codeVerifier");
    Objects.requireNonNull(createdAt, "createdAt");
    returnTo = ReturnTo.sanitize(returnTo);
  }

  @Override
  public String toString() {
    return "LoginTransaction[returnTo=" + returnTo + ", createdAt=" + createdAt + "]";
  }
}
