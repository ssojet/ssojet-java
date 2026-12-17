package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.List;

/**
 * A pending invitation.
 *
 * @param id the invitation ID
 * @param email the invitee's email
 * @param roles the roles the invitee will get
 * @param status the status
 * @param createdAt creation time, or null
 */
public record Invitation(
    String id, String email, List<MemberRole> roles, String status, String createdAt) {
  static Invitation from(JsonNode i) {
    return new Invitation(
        Json.strOrEmpty(i, "id"),
        Json.strOrEmpty(i, "email"),
        Json.objects(i, "roles", MemberRole::from),
        Json.strOrEmpty(i, "status"),
        Json.str(i, "created_at"));
  }
}
