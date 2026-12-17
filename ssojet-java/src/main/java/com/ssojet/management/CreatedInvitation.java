package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import com.ssojet.internal.Secrets;
import java.util.List;

/**
 * A new (or re-sent) invitation. {@link #toString()} hides the invitation URL.
 *
 * @param id the invitation ID
 * @param tenantId the tenant ID
 * @param email the invitee's email
 * @param roleIds the role IDs
 * @param expiresAt expiry, or null
 * @param emailSent whether SSOJet sent the invitation email
 * @param invitationUrl the accept link, including its secret: anyone holding it can join the
 *     tenant. Do not log it or send it to anyone but the invitee.
 */
public record CreatedInvitation(
    String id,
    String tenantId,
    String email,
    List<String> roleIds,
    String expiresAt,
    boolean emailSent,
    String invitationUrl) {

  static CreatedInvitation from(JsonNode d) {
    JsonNode invitee = d.get("invitee");
    return new CreatedInvitation(
        Json.strOrEmpty(d, "invitation_id"),
        Json.strOrEmpty(d, "tenant_id"),
        (invitee != null && invitee.isObject()) ? Json.strOrEmpty(invitee, "email") : "",
        Json.strings(d, "role_ids"),
        Json.str(d, "expires_at"),
        Json.isTrue(d, "send_invitation_email"),
        Json.strOrEmpty(d, "invitation_url"));
  }

  @Override
  public String toString() {
    return "CreatedInvitation[id="
        + id
        + ", tenantId="
        + tenantId
        + ", email="
        + email
        + ", roleIds="
        + roleIds
        + ", expiresAt="
        + expiresAt
        + ", emailSent="
        + emailSent
        + ", invitationUrl="
        + Secrets.redact(invitationUrl)
        + "]";
  }
}
