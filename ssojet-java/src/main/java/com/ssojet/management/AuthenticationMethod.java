package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;

/**
 * An MFA factor or passkey of a user. Secrets are never returned.
 *
 * @param id the authenticator ID, or null
 * @param type e.g. {@code totp}, {@code passkeys}, {@code email_otp}; or null
 * @param channel the channel, or null
 * @param isVerified whether verified
 * @param isEnabled whether enabled
 * @param createdAt creation time, or null
 * @param lastAuthAt last use, or null
 * @param passkeys the passkeys, or null when not a passkey method
 */
public record AuthenticationMethod(
    String id,
    String type,
    String channel,
    boolean isVerified,
    boolean isEnabled,
    String createdAt,
    String lastAuthAt,
    List<Passkey> passkeys) {

  /**
   * A registered passkey.
   *
   * @param name the name, or null
   * @param signCount the signature counter, or null
   * @param lastUsedAt last use, or null
   * @param createdAt creation time, or null
   */
  public record Passkey(String name, Integer signCount, String lastUsedAt, String createdAt) {
    // SSOJet serializes passkeys with Go field names (no JSON tags).
    static Passkey from(JsonNode p) {
      return new Passkey(
          first(Json.str(p, "Name"), Json.str(p, "name")),
          Json.intOrNull(p, "SignCount") != null
              ? Json.intOrNull(p, "SignCount")
              : Json.intOrNull(p, "sign_count"),
          first(Json.str(p, "LastUsedAt"), Json.str(p, "last_used_at")),
          first(Json.str(p, "CreatedAt"), Json.str(p, "created_at")));
    }

    private static String first(String a, String b) {
      return a != null ? a : b;
    }
  }

  static AuthenticationMethod from(JsonNode a) {
    JsonNode pk = a.get("passkeys");
    return new AuthenticationMethod(
        Json.str(a, "authenticator_id"),
        Json.str(a, "authenticator_type"),
        Json.str(a, "authenticator_channel"),
        Json.isTrue(a, "is_verified"),
        Json.isTrue(a, "is_enabled"),
        Json.str(a, "created_at"),
        Json.str(a, "last_auth_at"),
        (pk != null && pk.isArray()) ? Json.objects(a, "passkeys", Passkey::from) : null);
  }
}
