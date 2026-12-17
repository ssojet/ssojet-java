package com.ssojet.oidc;

import com.ssojet.internal.Secrets;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** Proof Key for Code Exchange (RFC 7636), S256 only. */
public final class Pkce {
  private Pkce() {}

  /**
   * A new code verifier: 256 random bits, base64url (43 characters).
   *
   * @return the verifier
   */
  public static String newVerifier() {
    return Secrets.randomToken();
  }

  /**
   * The S256 challenge of a verifier: {@code BASE64URL(SHA-256(verifier))}.
   *
   * @param verifier the code verifier
   * @return the challenge
   */
  public static String challenge(String verifier) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
