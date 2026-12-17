package com.ssojet.oidc;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Confines a post-login or post-logout redirect to a path on this application's own origin.
 *
 * <p>Absolute URLs, protocol-relative {@code //host}, backslash tricks {@code /\host}, control
 * characters and their percent-encoded forms all fall back to {@code /}.
 */
public final class ReturnTo {
  private static final int MAX_LENGTH = 2048;
  private static final int MAX_DECODE_ROUNDS = 3;

  private ReturnTo() {}

  /**
   * Returns {@code value} when it is a safe same-origin relative path, otherwise {@code "/"}.
   *
   * @param value the requested path, may be null
   * @return a path that starts with a single {@code /}
   */
  public static String sanitize(String value) {
    return isSafe(value) ? value : "/";
  }

  /**
   * Whether {@code value} is a same-origin relative path.
   *
   * @param value the requested path, may be null
   * @return true when safe to redirect to
   */
  public static boolean isSafe(String value) {
    if (value == null || value.isEmpty() || value.length() > MAX_LENGTH) {
      return false;
    }
    String current = value;
    for (int round = 0; round <= MAX_DECODE_ROUNDS; round++) {
      if (!safeOnce(current)) {
        return false;
      }
      String decoded;
      try {
        decoded = URLDecoder.decode(current.replace("+", "%2B"), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException e) {
        return false;
      }
      if (decoded.equals(current)) {
        return true;
      }
      current = decoded;
    }
    // Still changing after several rounds of decoding: refuse rather than guess.
    return false;
  }

  private static boolean safeOnce(String value) {
    if (value.isEmpty() || value.charAt(0) != '/') {
      return false;
    }
    if (value.length() > 1 && (value.charAt(1) == '/' || value.charAt(1) == '\\')) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c < 0x20 || c == 0x7f || (Character.isWhitespace(c) && c != ' ')) {
        return false;
      }
    }
    return true;
  }
}
