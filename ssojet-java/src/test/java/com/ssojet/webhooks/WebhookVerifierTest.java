package com.ssojet.webhooks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssojet.ConfigurationException;
import com.ssojet.webhooks.WebhookVerificationException.Reason;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebhookVerifierTest {
  static final String SECRET = "test_secret_123";
  static final String ID = "evt_01";
  static final long TS = 1_700_000_000L;
  static final String BODY =
      "{\"event\":\"user.created\",\"event_id\":\"evt_01\",\"data\":{\"test\":true},\"created_at\":\"2023-11-14T22:13:20Z\"}";
  static final String KNOWN_SIGNATURE = "v1,IA9oKfY9RE9LYwwleXj32iVDqy3dkIcJLaPrk2nyH4I=";

  static WebhookVerifier verifierAt(long epochSecond) {
    return WebhookVerifier.builder()
        .secret(SECRET)
        .clock(Clock.fixed(Instant.ofEpochSecond(epochSecond), ZoneOffset.UTC))
        .build();
  }

  static Map<String, List<String>> headers(String id, String ts, String sig) {
    Map<String, List<String>> h = new HashMap<>();
    if (id != null) {
      h.put("webhook-id", List.of(id));
    }
    if (ts != null) {
      h.put("webhook-timestamp", List.of(ts));
    }
    if (sig != null) {
      h.put("webhook-signature", List.of(sig));
    }
    return h;
  }

  static Reason reasonOf(Runnable r) {
    try {
      r.run();
    } catch (WebhookVerificationException e) {
      assertThat(e.code()).isEqualTo("webhook_verification_failed");
      assertThat(e.getMessage()).doesNotContain(SECRET);
      return e.reason();
    }
    throw new AssertionError("expected a WebhookVerificationException");
  }

  @Test
  void knownAnswerVector() {
    WebhookVerifier v = verifierAt(TS);
    assertThat(v.sign(ID, TS, BODY.getBytes(StandardCharsets.UTF_8))).isEqualTo(KNOWN_SIGNATURE);
    WebhookEvent e = v.verify(BODY, headers(ID, "1700000000", KNOWN_SIGNATURE));
    assertThat(e.id()).isEqualTo(ID);
    assertThat(e.event()).isEqualTo("user.created");
    assertThat(e.eventId()).isEqualTo("evt_01");
    assertThat(e.createdAt()).isEqualTo("2023-11-14T22:13:20Z");
    assertThat(e.data().get("test").booleanValue()).isTrue();
    assertThat(e.payload().get("event").asText()).isEqualTo("user.created");
  }

  @Test
  void headerNamesAreCaseInsensitive() {
    Map<String, List<String>> h = new HashMap<>();
    h.put("Webhook-Id", List.of(ID));
    h.put("WEBHOOK-TIMESTAMP", List.of(" 1700000000 "));
    h.put("Webhook-Signature", List.of(KNOWN_SIGNATURE));
    assertThat(verifierAt(TS).verify(BODY.getBytes(StandardCharsets.UTF_8), h).id()).isEqualTo(ID);
  }

  @Test
  void acceptsAnyMatchingV1AmongSeveralAndIgnoresOtherVersions() {
    String sig = "v2,AAAA v1,bm90LWl0 garbage v1,!!! " + KNOWN_SIGNATURE + ",";
    assertThat(verifierAt(TS).verify(BODY, headers(ID, "1700000000", sig)).id()).isEqualTo(ID);
    String onlyV2 = "v2," + KNOWN_SIGNATURE.substring(3);
    assertThat(reasonOf(() -> verifierAt(TS).verify(BODY, headers(ID, "1700000000", onlyV2))))
        .isEqualTo(Reason.NO_MATCHING_SIGNATURE);
    // Repeated signature headers (as some proxies send) are combined.
    Map<String, List<String>> h = headers(ID, "1700000000", null);
    h.put("webhook-signature", List.of("v1,AAAA", KNOWN_SIGNATURE));
    assertThat(verifierAt(TS).verify(BODY, h).id()).isEqualTo(ID);
  }

  @Test
  void rejectsTampering() {
    WebhookVerifier v = verifierAt(TS);
    assertThat(
            reasonOf(
                () ->
                    v.verify(
                        BODY.replace("true", "false"), headers(ID, "1700000000", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.NO_MATCHING_SIGNATURE);
    assertThat(reasonOf(() -> v.verify(BODY, headers("evt_02", "1700000000", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.NO_MATCHING_SIGNATURE);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, "1700000001", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.NO_MATCHING_SIGNATURE);
    WebhookVerifier wrong =
        WebhookVerifier.builder()
            .secret("other_secret")
            .clock(Clock.fixed(Instant.ofEpochSecond(TS), ZoneOffset.UTC))
            .build();
    assertThat(reasonOf(() -> wrong.verify(BODY, headers(ID, "1700000000", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.NO_MATCHING_SIGNATURE);
  }

  @Test
  void enforcesToleranceBothWays() {
    Map<String, List<String>> h = headers(ID, "1700000000", KNOWN_SIGNATURE);
    assertThat(verifierAt(TS + 300).verify(BODY, h).id()).isEqualTo(ID);
    assertThat(verifierAt(TS - 300).verify(BODY, h).id()).isEqualTo(ID);
    assertThat(reasonOf(() -> verifierAt(TS + 301).verify(BODY, h)))
        .isEqualTo(Reason.TIMESTAMP_TOO_OLD);
    assertThat(reasonOf(() -> verifierAt(TS - 301).verify(BODY, h)))
        .isEqualTo(Reason.TIMESTAMP_IN_FUTURE);
    WebhookVerifier strict =
        WebhookVerifier.builder()
            .secret(SECRET)
            .tolerance(Duration.ofSeconds(10))
            .clock(Clock.fixed(Instant.ofEpochSecond(TS + 11), ZoneOffset.UTC))
            .build();
    assertThat(reasonOf(() -> strict.verify(BODY, h))).isEqualTo(Reason.TIMESTAMP_TOO_OLD);
  }

  @Test
  void rejectsMissingRepeatedAndMalformedHeaders() {
    WebhookVerifier v = verifierAt(TS);
    assertThat(reasonOf(() -> v.verify(BODY, headers(null, "1700000000", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.MISSING_HEADER);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, null, KNOWN_SIGNATURE))))
        .isEqualTo(Reason.MISSING_HEADER);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, "1700000000", null))))
        .isEqualTo(Reason.MISSING_HEADER);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, "1700000000", "  "))))
        .isEqualTo(Reason.MISSING_HEADER);
    Map<String, List<String>> twice = headers(null, "1700000000", KNOWN_SIGNATURE);
    twice.put("webhook-id", List.of(ID, "evt_other"));
    assertThat(reasonOf(() -> v.verify(BODY, twice))).isEqualTo(Reason.MISSING_HEADER);
    Map<String, List<String>> same = headers(null, "1700000000", KNOWN_SIGNATURE);
    same.put("webhook-id", List.of(ID, ID));
    assertThat(v.verify(BODY, same).id()).isEqualTo(ID);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, "17e8", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.INVALID_TIMESTAMP);
    assertThat(reasonOf(() -> v.verify(BODY, headers(ID, "-1", KNOWN_SIGNATURE))))
        .isEqualTo(Reason.INVALID_TIMESTAMP);
  }

  @Test
  void rejectsNonJsonOrNonObjectBodiesEvenWhenSigned() {
    WebhookVerifier v = verifierAt(TS);
    for (String body : List.of("not json", "[1,2]", "\"x\"", "{\"a\":1} trailing")) {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      String sig = v.sign(ID, TS, bytes);
      assertThat(reasonOf(() -> v.verify(bytes, headers(ID, "1700000000", sig))))
          .isEqualTo(Reason.INVALID_PAYLOAD);
    }
    byte[] invalidUtf8 = {(byte) 0xff, (byte) 0xfe};
    String sig = v.sign(ID, TS, invalidUtf8);
    assertThat(reasonOf(() -> v.verify(invalidUtf8, headers(ID, "1700000000", sig))))
        .isEqualTo(Reason.INVALID_PAYLOAD);
    byte[] minimal = "{}".getBytes(StandardCharsets.UTF_8);
    WebhookEvent e = v.verify(minimal, headers(ID, "1700000000", v.sign(ID, TS, minimal)));
    assertThat(e.event()).isEmpty();
    assertThat(e.data().isNull()).isTrue();
  }

  @Test
  void configuration() {
    assertThatThrownBy(() -> WebhookVerifier.builder().build())
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(
            () -> WebhookVerifier.builder().secret("s").tolerance(Duration.ofSeconds(-1)).build())
        .isInstanceOf(ConfigurationException.class);
    assertThat(WebhookVerifier.builder().secret(SECRET).build().toString()).doesNotContain(SECRET);
  }
}
