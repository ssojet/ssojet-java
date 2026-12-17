package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;

/**
 * A sign-in of a user.
 *
 * @param event the event, e.g. {@code login}
 * @param ipAddress the IP address, or null
 * @param country the country, or null
 * @param city the city, or null
 * @param userAgent the user agent, or null
 * @param name the name, or null
 * @param os the operating system, or null
 * @param device the device, or null
 * @param createdAt when, or null
 */
public record AuditLogEntry(
    String event,
    String ipAddress,
    String country,
    String city,
    String userAgent,
    String name,
    String os,
    String device,
    String createdAt) {
  static AuditLogEntry from(JsonNode l) {
    return new AuditLogEntry(
        Json.strOrEmpty(l, "event"),
        Json.str(l, "ip_address"),
        Json.str(l, "country"),
        Json.str(l, "city"),
        Json.str(l, "user_agent"),
        Json.str(l, "name"),
        Json.str(l, "os"),
        Json.str(l, "device"),
        Json.str(l, "created_at"));
  }
}
