package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;

/**
 * A member of a tenant, with the roles they hold in it.
 *
 * @param id the user ID (the {@code sub} of the user's tokens)
 * @param email the email, or null
 * @param firstName the first name, or null
 * @param lastName the last name, or null
 * @param status the membership status: {@code active}, or {@code pending} for an invited user
 * @param lastLoginAt last sign-in, or null
 * @param createdAt creation time, or null
 * @param roles the member's roles in the tenant
 */
public record Member(
    String id,
    String email,
    String firstName,
    String lastName,
    String status,
    String lastLoginAt,
    String createdAt,
    List<MemberRole> roles) {

  static Member from(JsonNode u, String tenantId) {
    JsonNode membership = null;
    JsonNode tenants = u.get("tenants");
    if (tenants != null && tenants.isArray()) {
      for (JsonNode t : tenants) {
        if (t.isObject() && tenantId.equals(Json.str(t, "tenant_id"))) {
          membership = t;
          break;
        }
      }
    }
    String status = membership != null ? Json.str(membership, "status") : null;
    if (status == null) {
      status = Json.str(u, "status");
    }
    return new Member(
        Json.strOrEmpty(u, "id"),
        Json.str(u, "email"),
        Json.str(u, "first_name"),
        Json.str(u, "last_name"),
        status == null ? "active" : status,
        Json.str(u, "last_login_at"),
        Json.str(u, "created_at"),
        membership == null ? List.of() : Json.objects(membership, "roles", MemberRole::from));
  }
}
