package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;

/**
 * A role held by a member of a tenant.
 *
 * @param id the role ID
 * @param name the role name
 */
public record MemberRole(String id, String name) {
  static MemberRole from(JsonNode r) {
    return new MemberRole(Json.strOrEmpty(r, "role_id"), Json.strOrEmpty(r, "role_name"));
  }
}
