package com.ssojet.webhooks;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.ConfigurationException;
import com.ssojet.internal.Json;
import com.ssojet.webhooks.WebhookVerificationException.Reason;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verifies SSOJet webhook deliveries signed with the Standard Webhooks scheme: the {@code
 * webhook-id}, {@code webhook-timestamp} and {@code webhook-signature} headers, HMAC-SHA256 over
 * {@code id.timestamp.body}. The legacy {@code ssojet-signature} header is not checked.
 *
 * <pre>{@code
 * WebhookVerifier verifier = WebhookVerifier.builder().secret(System.getenv("SSOJET_WEBHOOK_SECRET")).build();
 * WebhookEvent event = verifier.verify(rawBody, headers); // throws WebhookVerificationException
 * }</pre>
 *
 * <p>A valid delivery can still be a replay within the tolerance window: record {@link
 * WebhookEvent#id()} of each delivery you process and skip ids you have seen. Thread-safe.
 */
public final class WebhookVerifier {
  /** Default tolerance: five minutes either way. */
  public static final Duration DEFAULT_TOLERANCE = Duration.ofMinutes(5);

  private static final Pattern TIMESTAMP = Pattern.compile("\\d{1,15}");
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  private final SecretKeySpec key;
  private final Duration tolerance;
  private final Clock clock;

  private WebhookVerifier(Builder b) {
    if (b.secret == null || b.secret.isEmpty()) {
      throw new ConfigurationException("Webhook secret is required");
    }
    if (b.tolerance == null || b.tolerance.isNegative()) {
      throw new ConfigurationException("Webhook tolerance must not be negative");
    }
    // The UTF-8 bytes of the secret as shown in the dashboard: no base64 decoding.
    this.key = new SecretKeySpec(b.secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    this.tolerance = b.tolerance;
    this.clock = b.clock;
  }

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Verifies a delivery.
   *
   * @param payload the raw request body, exactly as received (not re-serialized JSON)
   * @param headers the request headers; names are matched case-insensitively
   * @return the parsed event
   * @throws WebhookVerificationException when the delivery is not authentic, too old or not JSON
   */
  public WebhookEvent verify(byte[] payload, Map<String, ? extends List<String>> headers) {
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(headers, "headers");
    String id = single(headers, "webhook-id");
    String timestamp = single(headers, "webhook-timestamp");
    String signatures = joined(headers, "webhook-signature");

    if (!TIMESTAMP.matcher(timestamp).matches()) {
      throw new WebhookVerificationException(
          Reason.INVALID_TIMESTAMP, "webhook-timestamp is not a number");
    }
    long sentAt = Long.parseLong(timestamp);
    long now = clock.instant().getEpochSecond();
    if (now - sentAt > tolerance.toSeconds()) {
      throw new WebhookVerificationException(
          Reason.TIMESTAMP_TOO_OLD, "Webhook timestamp is too old");
    }
    if (sentAt - now > tolerance.toSeconds()) {
      throw new WebhookVerificationException(
          Reason.TIMESTAMP_IN_FUTURE, "Webhook timestamp is too far in the future");
    }

    byte[] expected = sign(id, timestamp, payload);
    boolean matched = false;
    for (String entry : WHITESPACE.splitAsStream(signatures).toList()) {
      int comma = entry.indexOf(',');
      if (comma < 0 || !entry.substring(0, comma).equals("v1")) {
        continue;
      }
      // A trailing comma appears when a proxy joined repeated headers with ", ".
      String candidate = entry.substring(comma + 1).replaceFirst(",+$", "");
      byte[] decoded;
      try {
        decoded = Base64.getDecoder().decode(candidate);
      } catch (IllegalArgumentException e) {
        continue;
      }
      // Keep comparing after a match so timing does not reveal which entry matched.
      matched |= MessageDigest.isEqual(decoded, expected);
    }
    if (!matched) {
      throw new WebhookVerificationException(
          Reason.NO_MATCHING_SIGNATURE, "No valid webhook signature found");
    }
    return parse(id, payload);
  }

  /**
   * Verifies a delivery whose body is held as a string. Prefer {@link #verify(byte[], Map)} with
   * the raw bytes; the string must be exactly the body as received.
   *
   * @param payload the raw body
   * @param headers the request headers
   * @return the parsed event
   */
  public WebhookEvent verify(String payload, Map<String, ? extends List<String>> headers) {
    return verify(
        Objects.requireNonNull(payload, "payload").getBytes(StandardCharsets.UTF_8), headers);
  }

  /**
   * The signature header value SSOJet would send, for tests of your own webhook handler.
   *
   * @param id the delivery id
   * @param timestamp unix seconds
   * @param payload the body
   * @return {@code v1,<base64>}
   */
  public String sign(String id, long timestamp, byte[] payload) {
    return "v1," + Base64.getEncoder().encodeToString(sign(id, Long.toString(timestamp), payload));
  }

  private byte[] sign(String id, String timestamp, byte[] body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      mac.update((id + "." + timestamp + ".").getBytes(StandardCharsets.UTF_8));
      return mac.doFinal(body);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }

  private static WebhookEvent parse(String id, byte[] payload) {
    JsonNode node;
    try {
      String text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(payload))
              .toString();
      node = Json.MAPPER.readTree(text);
    } catch (CharacterCodingException e) {
      throw new WebhookVerificationException(
          Reason.INVALID_PAYLOAD, "Webhook payload is not UTF-8");
    } catch (IOException e) {
      throw new WebhookVerificationException(
          Reason.INVALID_PAYLOAD, "Webhook payload is not valid JSON");
    }
    if (node == null || !node.isObject()) {
      throw new WebhookVerificationException(
          Reason.INVALID_PAYLOAD, "Webhook payload is not a JSON object");
    }
    JsonNode data = node.get("data");
    return new WebhookEvent(
        id,
        Json.strOrEmpty(node, "event"),
        Json.strOrEmpty(node, "event_id"),
        Json.str(node, "created_at"),
        data == null ? Json.MAPPER.nullNode() : data,
        node);
  }

  private static List<String> values(Map<String, ? extends List<String>> headers, String name) {
    List<String> out = new ArrayList<>();
    headers.forEach(
        (k, v) -> {
          if (k != null && k.toLowerCase(Locale.ROOT).equals(name) && v != null) {
            for (String s : v) {
              if (s != null) {
                out.add(s);
              }
            }
          }
        });
    return out;
  }

  private static String single(Map<String, ? extends List<String>> headers, String name) {
    List<String> vals =
        values(headers, name).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    if (vals.isEmpty()) {
      throw new WebhookVerificationException(Reason.MISSING_HEADER, "Missing " + name + " header");
    }
    String first = vals.get(0);
    // Repeated values are ambiguous: refuse rather than guess which one was signed.
    if (vals.stream().anyMatch(v -> !v.equals(first))) {
      throw new WebhookVerificationException(
          Reason.MISSING_HEADER, name + " header must appear once");
    }
    return first;
  }

  private static String joined(Map<String, ? extends List<String>> headers, String name) {
    String all = String.join(" ", values(headers, name)).trim();
    if (all.isEmpty()) {
      throw new WebhookVerificationException(Reason.MISSING_HEADER, "Missing " + name + " header");
    }
    return all;
  }

  @Override
  public String toString() {
    return "WebhookVerifier[secret=[redacted], tolerance=" + tolerance + "]";
  }

  /** Builds a {@link WebhookVerifier}. */
  public static final class Builder {
    private String secret;
    private Duration tolerance = DEFAULT_TOLERANCE;
    private Clock clock = Clock.systemUTC();

    private Builder() {}

    /**
     * The endpoint's signing secret, exactly as shown in the SSOJet dashboard. Required.
     *
     * @param secret the secret
     * @return this builder
     */
    public Builder secret(String secret) {
      this.secret = secret;
      return this;
    }

    /**
     * Maximum age (and clock skew into the future) of a delivery. Default 300 s.
     *
     * @param tolerance the tolerance
     * @return this builder
     */
    public Builder tolerance(Duration tolerance) {
      this.tolerance = tolerance;
      return this;
    }

    /**
     * The clock. For tests.
     *
     * @param clock the clock
     * @return this builder
     */
    public Builder clock(Clock clock) {
      this.clock = Objects.requireNonNull(clock, "clock");
      return this;
    }

    /**
     * Builds the verifier.
     *
     * @return the verifier
     */
    public WebhookVerifier build() {
      return new WebhookVerifier(this);
    }
  }
}
