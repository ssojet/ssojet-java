package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;

/**
 * A role.
 *
 * @param id the role ID
 * @param name the role name (lower case)
 * @param description the description, or null
 * @param isActive whether the role is active
 * @param permissionIds the role's permission IDs, or null when the endpoint does not return them
 */
public record Role(
    String id, String name, String description, boolean isActive, List<String> permissionIds) {

  static Role from(JsonNode r) {
    JsonNode p = r.get("permission_ids");
    return new Role(
        Json.strOrEmpty(r, "id"),
        Json.strOrEmpty(r, "name"),
        Json.str(r, "description"),
        Json.notFalse(r, "is_active"),
        (p != null && p.isArray()) ? Json.strings(r, "permission_ids") : null);
  }
}
