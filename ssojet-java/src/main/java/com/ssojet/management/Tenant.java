package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;
import java.util.Map;

/**
 * A tenant (an SSOJet organization).
 *
 * @param id the tenant ID
 * @param name the unique, lower-case name
 * @param displayName the display name, or null
 * @param domains email domains
 * @param externalId your own ID for the tenant, or null
 * @param metadata custom metadata, or null
 */
public record Tenant(
    String id,
    String name,
    String displayName,
    List<String> domains,
    String externalId,
    Map<String, Object> metadata) {

  static Tenant from(JsonNode t) {
    return new Tenant(
        Json.strOrEmpty(t, "id"),
        Json.strOrEmpty(t, "name"),
        Json.str(t, "display_name"),
        Json.strings(t, "domains"),
        Json.str(t, "external_id"),
        Json.map(t, "metadata"));
  }
}
