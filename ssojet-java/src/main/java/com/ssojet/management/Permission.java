package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;

/**
 * A permission.
 *
 * @param id the permission ID
 * @param name the name
 * @param description the description, or null
 * @param isActive whether it is active
 */
public record Permission(String id, String name, String description, boolean isActive) {
  static Permission from(JsonNode p) {
    return new Permission(
        Json.strOrEmpty(p, "id"),
        Json.strOrEmpty(p, "name"),
        Json.str(p, "description"),
        Json.notFalse(p, "is_active"));
  }
}
