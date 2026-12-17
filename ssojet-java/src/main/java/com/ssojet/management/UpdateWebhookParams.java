package com.ssojet.management;

import java.util.List;

/**
 * Changes to a webhook; null fields keep their current value.
 *
 * @param url new https URL, or null
 * @param events new event list, or null
 * @param status new status, or null
 */
public record UpdateWebhookParams(String url, List<String> events, String status) {}
