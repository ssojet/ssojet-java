package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;
import java.util.Map;

/**
 * A user provisioned into a SCIM directory.
 *
 * @param id the SCIM user ID
 * @param directoryId the directory ID
 * @param userName the SCIM userName
 * @param active whether active
 * @param displayName the display name, or null
 * @param name the structured name, or null
 * @param emails the emails
 * @param groups the groups
 * @param roles the roles
 * @param title the title, or null
 * @param locale the locale, or null
 * @param timezone the time zone, or null
 * @param rawAttributes the raw SCIM attributes, or null
 */
public record DirectoryUser(
    String id,
    String directoryId,
    String userName,
    boolean active,
    String displayName,
    Name name,
    List<ScimMultiValue> emails,
    List<ScimMultiValue> groups,
    List<DirectoryRole> roles,
    String title,
    String locale,
    String timezone,
    Map<String, Object> rawAttributes) {

  /**
   * A SCIM name.
   *
   * @param formatted the formatted name, or null
   * @param givenName the given name, or null
   * @param familyName the family name, or null
   * @param middleName the middle name, or null
   */
  public record Name(String formatted, String givenName, String familyName, String middleName) {}

  /**
   * A role of a directory user.
   *
   * @param id the role ID
   * @param name the role name, or null
   * @param key the role key, or null
   */
  public record DirectoryRole(String id, String name, String key) {}

  /**
   * A SCIM multi-valued attribute entry.
   *
   * @param value the value
   * @param type the type, or null
   * @param primary whether primary, or null
   * @param display the display value, or null
   */
  public record ScimMultiValue(String value, String type, Boolean primary, String display) {
    static ScimMultiValue from(JsonNode v) {
      JsonNode p = v.get("primary");
      return new ScimMultiValue(
          Json.strOrEmpty(v, "value"),
          Json.str(v, "type"),
          (p != null && p.isBoolean()) ? p.booleanValue() : null,
          Json.str(v, "display"));
    }
  }

  static DirectoryUser from(JsonNode u) {
    JsonNode n = u.get("name");
    return new DirectoryUser(
        Json.strOrEmpty(u, "id"),
        Json.strOrEmpty(u, "directory_id"),
        Json.strOrEmpty(u, "userName"),
        Json.isTrue(u, "active"),
        Json.str(u, "displayName"),
        (n != null && n.isObject())
            ? new Name(
                Json.str(n, "formatted"),
                Json.str(n, "givenName"),
                Json.str(n, "familyName"),
                Json.str(n, "middleName"))
            : null,
        Json.objects(u, "emails", ScimMultiValue::from),
        Json.objects(u, "groups", ScimMultiValue::from),
        Json.objects(
            u,
            "roles",
            r ->
                new DirectoryRole(
                    Json.strOrEmpty(r, "role_id"), Json.str(r, "role_name"), Json.str(r, "key"))),
        Json.str(u, "title"),
        Json.str(u, "locale"),
        Json.str(u, "timezone"),
        Json.map(u, "raw_attributes"));
  }
}
