package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.Map;

/**
 * A group of a SCIM directory.
 *
 * @param id the group ID
 * @param directoryId the directory ID
 * @param tenantId the tenant ID
 * @param displayName the display name
 * @param externalId the external ID, or null
 * @param rawAttributes the raw SCIM attributes, or null
 */
public record DirectoryGroup(
    String id,
    String directoryId,
    String tenantId,
    String displayName,
    String externalId,
    Map<String, Object> rawAttributes) {
  static DirectoryGroup from(JsonNode g) {
    return new DirectoryGroup(
        Json.strOrEmpty(g, "id"),
        Json.strOrEmpty(g, "directory_id"),
        Json.strOrEmpty(g, "tenant_id"),
        Json.strOrEmpty(g, "displayName"),
        Json.str(g, "externalId"),
        Json.map(g, "raw_attributes"));
  }
}
