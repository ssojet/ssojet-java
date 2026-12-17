package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;

/**
 * The result of accepting an invitation.
 *
 * @param accepted whether it was accepted
 * @param invitationId the invitation ID
 * @param tenantId the tenant ID
 * @param status the invitation status
 * @param loginUrl where the invitee can sign in, or null
 * @param email the invitee's email, or null
 * @param memberName the invitee's name, or null
 * @param tenantName the tenant's name, or null
 */
public record AcceptedInvitation(
    boolean accepted,
    String invitationId,
    String tenantId,
    String status,
    String loginUrl,
    String email,
    String memberName,
    String tenantName) {
  static AcceptedInvitation from(JsonNode d) {
    return new AcceptedInvitation(
        Json.isTrue(d, "accepted"),
        Json.strOrEmpty(d, "invitation_id"),
        Json.strOrEmpty(d, "tenant_id"),
        Json.strOrEmpty(d, "status"),
        Json.str(d, "login_url"),
        Json.str(d, "email"),
        Json.str(d, "member_name"),
        Json.str(d, "tenant_name"));
  }
}
