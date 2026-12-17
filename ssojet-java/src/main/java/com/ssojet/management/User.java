package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;
import java.util.Map;

/**
 * A user.
 *
 * @param id the user ID
 * @param email the email, or null
 * @param phone the phone, or null
 * @param firstName the first name, or null
 * @param lastName the last name, or null
 * @param avatarUrl the avatar URL, or null
 * @param userMetadata custom metadata, or null
 * @param identities linked identities
 * @param source {@code manual} (API or dashboard) or {@code sso}, or null
 * @param isActive whether the user is active
 * @param createdAt creation time, or null
 * @param modifiedAt last change, or null
 * @param lastLoginAt last sign-in, or null
 */
public record User(
    String id,
    String email,
    String phone,
    String firstName,
    String lastName,
    String avatarUrl,
    Map<String, Object> userMetadata,
    List<Identity> identities,
    String source,
    boolean isActive,
    String createdAt,
    String modifiedAt,
    String lastLoginAt) {

  /**
   * An identity linked to a user.
   *
   * @param id the identity ID, or null
   * @param provider the provider, or null
   * @param firstName the first name, or null
   * @param lastName the last name, or null
   * @param createdAt creation time, or null
   * @param modifiedAt last change, or null
   */
  public record Identity(
      String id,
      String provider,
      String firstName,
      String lastName,
      String createdAt,
      String modifiedAt) {
    static Identity from(JsonNode i) {
      return new Identity(
          Json.str(i, "id"),
          Json.str(i, "provider"),
          Json.str(i, "first_name"),
          Json.str(i, "last_name"),
          Json.str(i, "created_at"),
          Json.str(i, "modified_at"));
    }
  }

  static User from(JsonNode u) {
    return new User(
        Json.strOrEmpty(u, "id"),
        Json.str(u, "email"),
        Json.str(u, "phone"),
        Json.str(u, "first_name"),
        Json.str(u, "last_name"),
        Json.str(u, "avatar_url"),
        Json.map(u, "user_metadata"),
        Json.objects(u, "identities", Identity::from),
        Json.str(u, "source"),
        // SSOJet omits is_active when it is false.
        Json.isTrue(u, "is_active"),
        Json.str(u, "created_at"),
        Json.str(u, "modified_at"),
        Json.str(u, "last_login_at"));
  }
}
