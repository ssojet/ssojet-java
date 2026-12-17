package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import com.ssojet.internal.Secrets;
import java.util.List;

/**
 * A webhook endpoint. {@link #toString()} hides the signing secret.
 *
 * @param id the webhook ID
 * @param url the endpoint URL
 * @param secret the signing secret for {@link com.ssojet.webhooks.WebhookVerifier}; keep it server
 *     side
 * @param events the subscribed events
 * @param status the status
 * @param isActive whether active
 * @param createdAt creation time, or null
 * @param updatedAt last change, or null
 */
public record Webhook(
    String id,
    String url,
    String secret,
    List<String> events,
    String status,
    boolean isActive,
    String createdAt,
    String updatedAt) {
  static Webhook from(JsonNode w) {
    return new Webhook(
        Json.strOrEmpty(w, "id"),
        Json.strOrEmpty(w, "url"),
        Json.strOrEmpty(w, "secret"),
        Json.strings(w, "events"),
        Json.strOrEmpty(w, "status"),
        Json.isTrue(w, "is_active"),
        Json.str(w, "created_at"),
        Json.str(w, "updated_at"));
  }

  @Override
  public String toString() {
    return "Webhook[id="
        + id
        + ", url="
        + url
        + ", secret="
        + Secrets.redact(secret)
        + ", events="
        + events
        + ", status="
        + status
        + ", isActive="
        + isActive
        + "]";
  }
}
