package com.ssojet.webhooks;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A verified webhook delivery.
 *
 * @param id the delivery ID ({@code webhook-id} header); store it to skip replays and retries
 * @param event the event name, e.g. {@code user.created}
 * @param eventId the event's ID
 * @param createdAt when the event happened (ISO 8601), or null
 * @param data the event data
 * @param payload the whole parsed body
 */
public record WebhookEvent(
    String id, String event, String eventId, String createdAt, JsonNode data, JsonNode payload) {}
