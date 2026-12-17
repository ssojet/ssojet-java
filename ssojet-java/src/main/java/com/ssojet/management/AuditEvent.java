package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;
import java.util.Map;

/**
 * An entry of the event log.
 *
 * @param id the event ID
 * @param name the event name, e.g. {@code user.login}
 * @param summary a summary, or null
 * @param sessionId the session ID, or null
 * @param data the event data
 * @param context where the event came from
 * @param createdAt when it happened
 */
public record AuditEvent(
    String id,
    String name,
    String summary,
    String sessionId,
    Map<String, Object> data,
    Context context,
    String createdAt) {

  /**
   * Request context of an event.
   *
   * @param clientId the client ID, or null
   * @param ipAddress the IP address, or null
   * @param userAgent the user agent, or null
   * @param country the country, or null
   * @param city the city, or null
   */
  public record Context(
      String clientId, String ipAddress, String userAgent, String country, String city) {}

  static AuditEvent from(JsonNode e) {
    JsonNode c = e.get("context");
    if (c == null || !c.isObject()) {
      c = Json.MAPPER.createObjectNode();
    }
    Map<String, Object> data = Json.map(e, "data");
    return new AuditEvent(
        Json.strOrEmpty(e, "id"),
        Json.strOrEmpty(e, "name"),
        Json.str(e, "summary"),
        Json.str(e, "session_id"),
        data == null ? Map.of() : data,
        new Context(
            Json.str(c, "client_id"),
            Json.str(c, "ip_address"),
            Json.str(c, "user_agent"),
            Json.str(c, "country"),
            Json.str(c, "city")),
        Json.strOrEmpty(e, "created_at"));
  }
}
