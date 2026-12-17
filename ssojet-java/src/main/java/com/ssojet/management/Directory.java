package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;

/**
 * A SCIM directory. The SCIM bearer tokens SSOJet returns are deliberately left out: only their
 * expiry and state are kept.
 *
 * @param id the directory ID
 * @param tenantId the tenant ID
 * @param name the name, or null
 * @param provider the provider
 * @param status the status, or null
 * @param scimBaseUrl the SCIM base URL, or null
 * @param scimTokens the SCIM tokens' expiry and state
 * @param lastSyncTime last sync, or null
 * @param tokenRotation token rotation settings, or null
 * @param defaultRole the default role, or null
 * @param groupRoleMappings group to role mappings
 * @param createdAt creation time, or null
 * @param updatedAt last change, or null
 */
public record Directory(
    String id,
    String tenantId,
    String name,
    String provider,
    String status,
    String scimBaseUrl,
    List<ScimTokenInfo> scimTokens,
    String lastSyncTime,
    TokenRotation tokenRotation,
    DefaultRole defaultRole,
    List<GroupRoleMapping> groupRoleMappings,
    String createdAt,
    String updatedAt) {

  /**
   * Expiry and state of a SCIM token (never the token itself).
   *
   * @param expiresAt expiry, or null
   * @param isActive whether active
   */
  public record ScimTokenInfo(String expiresAt, boolean isActive) {}

  /**
   * SCIM token rotation settings.
   *
   * @param enabled whether rotation is on
   * @param intervalDays the interval in days, or null
   * @param lastRotation last rotation, or null
   */
  public record TokenRotation(boolean enabled, Integer intervalDays, String lastRotation) {}

  /**
   * The role given to provisioned users without a group mapping.
   *
   * @param roleId the role ID, or null
   * @param roleName the role name, or null
   * @param key the role key, or null
   */
  public record DefaultRole(String roleId, String roleName, String key) {}

  /**
   * Maps a directory group to a role.
   *
   * @param groupName the group's name
   * @param roleId the role ID
   */
  public record GroupRoleMapping(String groupName, String roleId) {}

  static Directory from(JsonNode d) {
    JsonNode rotation = d.get("token_rotation");
    JsonNode role = d.get("default_role");
    return new Directory(
        Json.strOrEmpty(d, "id"),
        Json.strOrEmpty(d, "tenant_id"),
        Json.str(d, "name"),
        Json.strOrEmpty(d, "provider"),
        Json.str(d, "status"),
        Json.str(d, "scim_base_url"),
        // Never copy the token value itself.
        Json.objects(
            d,
            "scim_tokens",
            t -> new ScimTokenInfo(Json.str(t, "expires_at"), Json.isTrue(t, "is_active"))),
        Json.str(d, "last_sync_time"),
        rotation != null && rotation.isObject()
            ? new TokenRotation(
                Json.isTrue(rotation, "enabled"),
                Json.intOrNull(rotation, "interval"),
                Json.str(rotation, "last_rotation"))
            : null,
        role != null && role.isObject()
            ? new DefaultRole(
                Json.str(role, "role_id"), Json.str(role, "role_name"), Json.str(role, "key"))
            : null,
        Json.objects(
            d,
            "group_role_mappings",
            m ->
                new GroupRoleMapping(
                    Json.strOrEmpty(m, "group_name"), Json.strOrEmpty(m, "role_id"))),
        Json.str(d, "created_at"),
        Json.str(d, "updated_at"));
  }
}
