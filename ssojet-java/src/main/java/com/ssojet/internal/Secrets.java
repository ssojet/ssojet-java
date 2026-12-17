package com.ssojet.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Random values and constant-time comparison. Internal. */
public final class Secrets {
  private static final SecureRandom RANDOM = new SecureRandom();

  private Secrets() {}

  /**
   * 32 random bytes from a CSPRNG, base64url without padding (43 characters, 256 bits).
   *
   * @return the random string
   */
  public static String randomToken() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  /**
   * Random bytes from a CSPRNG.
   *
   * @param length the number of bytes
   * @return the bytes
   */
  public static byte[] randomBytes(int length) {
    byte[] bytes = new byte[length];
    RANDOM.nextBytes(bytes);
    return bytes;
  }

  /**
   * Compares two strings in time independent of where they differ. Null equals nothing.
   *
   * @param a one value
   * @param b the other
   * @return true when both are non-null and equal
   */
  public static boolean constantTimeEquals(String a, String b) {
    if (a == null || b == null) {
      return false;
    }
    return MessageDigest.isEqual(
        a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Shows that a secret is set without revealing it.
   *
   * @param value the secret
   * @return {@code "[redacted]"}, or {@code "null"} when absent
   */
  public static String redact(String value) {
    return value == null ? "null" : "[redacted]";
  }
}
