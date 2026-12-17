package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.internal.Json;

/**
 * How an endpoint answered a test delivery.
 *
 * @param success true when the endpoint answered 2xx
 * @param event the event sent
 * @param eventId the event ID
 * @param statusCode the endpoint's HTTP status, 0 when unreachable
 * @param status the delivery status
 * @param responseBody the first 512 bytes of the endpoint's answer
 * @param durationMs how long the delivery took
 * @param error the error, or null
 */
public record WebhookTestResult(
    boolean success,
    String event,
    String eventId,
    int statusCode,
    String status,
    String responseBody,
    long durationMs,
    String error) {
  static WebhookTestResult from(JsonNode d) {
    return new WebhookTestResult(
        Json.isTrue(d, "success"),
        Json.strOrEmpty(d, "event"),
        Json.strOrEmpty(d, "event_id"),
        (int) Json.num(d, "status_code"),
        Json.strOrEmpty(d, "status"),
        Json.strOrEmpty(d, "response_body"),
        Json.num(d, "duration_ms"),
        Json.str(d, "error"));
  }
}
