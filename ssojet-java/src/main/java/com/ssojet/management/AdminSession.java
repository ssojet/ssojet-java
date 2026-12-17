package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import com.ssojet.internal.Secrets;

/**
 * An IT admin portal session. The token grants admin access to the tenant's SSO setup; {@link
 * #toString()} hides it.
 *
 * @param portalUrl base URL of the admin portal (empty when the deployment has none set)
 * @param sessionToken the secret token: give it only to the tenant's IT admin. Empty once revoked.
 * @param expiresAt expiry, or null
 */
public record AdminSession(String portalUrl, String sessionToken, String expiresAt) {
  static AdminSession from(JsonNode d) {
    return new AdminSession(
        Json.strOrEmpty(d, "admin_sso_portal_url"),
        Json.strOrEmpty(d, "admin_session_token"),
        Json.str(d, "expiry_time"));
  }

  @Override
  public String toString() {
    return "AdminSession[portalUrl="
        + portalUrl
        + ", sessionToken="
        + (sessionToken.isEmpty() ? "" : Secrets.redact(sessionToken))
        + ", expiresAt="
        + expiresAt
        + "]";
  }
}
