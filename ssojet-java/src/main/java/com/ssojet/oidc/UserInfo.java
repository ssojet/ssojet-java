package com.ssojet.oidc;

import java.util.Collections;
import java.util.Map;

/**
 * The userinfo endpoint's answer.
 *
 * @param subject the user's ID ({@code sub})
 * @param email the email, or null
 * @param emailVerified whether {@code email_verified} is true
 * @param name the name, or null
 * @param claims every claim returned
 */
public record UserInfo(
    String subject, String email, boolean emailVerified, String name, Map<String, Object> claims) {

  /**
   * Makes the claims unmodifiable.
   *
   * @param subject the subject
   * @param email the email
   * @param emailVerified whether the email is verified
   * @param name the name
   * @param claims every claim
   */
  public UserInfo {
    claims = Collections.unmodifiableMap(claims);
  }
}
