package com.ssojet.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssojet.ConfigurationException;
import com.ssojet.SessionException;
import com.ssojet.oidc.LoginTransaction;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class CookieSealerTest {
  static final String K1 = "k1-0123456789abcdefghijklmnopqrstuv";
  static final String K2 = "k2-0123456789abcdefghijklmnopqrstuv";
  static final byte[] DATA = "hello".getBytes(StandardCharsets.UTF_8);

  @Test
  void roundTrips() {
    CookieSealer s = CookieSealer.create(List.of(K1));
    String sealed = s.seal(DATA, "p", Duration.ofMinutes(1));
    assertThat(sealed).startsWith("v1.").doesNotContain("hello").matches("v1\\.[A-Za-z0-9_-]+");
    assertThat(s.unseal(sealed, "p")).isEqualTo(DATA);
    assertThat(s.seal(DATA, "p", Duration.ofMinutes(1))).isNotEqualTo(sealed);
    assertThat(s.toString()).doesNotContain(K1);
  }

  @Test
  void rejectsTamperingWrongPurposeAndWrongKey() {
    CookieSealer s = CookieSealer.create(List.of(K1));
    String sealed = s.seal(DATA, "p", Duration.ofMinutes(1));
    byte[] raw = Base64.getUrlDecoder().decode(sealed.substring(3));
    for (int i : new int[] {0, 12, raw.length - 1}) {
      byte[] copy = raw.clone();
      copy[i] ^= 1;
      String tampered = "v1." + Base64.getUrlEncoder().withoutPadding().encodeToString(copy);
      assertThatThrownBy(() -> s.unseal(tampered, "p")).isInstanceOf(SessionException.class);
    }
    assertThatThrownBy(() -> s.unseal(sealed, "other")).isInstanceOf(SessionException.class);
    assertThatThrownBy(() -> CookieSealer.create(List.of(K2)).unseal(sealed, "p"))
        .hasMessageContaining("could not be decrypted");
    assertThatThrownBy(() -> s.unseal(null, "p")).isInstanceOf(SessionException.class);
    assertThatThrownBy(() -> s.unseal("v2.abc", "p")).isInstanceOf(SessionException.class);
    assertThatThrownBy(() -> s.unseal("v1.%%%", "p")).isInstanceOf(SessionException.class);
    assertThatThrownBy(() -> s.unseal("v1.AAAA", "p")).isInstanceOf(SessionException.class);
  }

  @Test
  void expires() {
    Instant now = Instant.parse("2026-01-01T00:00:00Z");
    CookieSealer then = CookieSealer.create(List.of(K1), Clock.fixed(now, ZoneOffset.UTC));
    String sealed = then.seal(DATA, "p", Duration.ofMinutes(10));
    CookieSealer later =
        CookieSealer.create(List.of(K1), Clock.fixed(now.plusSeconds(601), ZoneOffset.UTC));
    assertThatThrownBy(() -> later.unseal(sealed, "p")).hasMessageContaining("expired");
  }

  @Test
  void rotatesKeys() {
    String sealedWithOld = CookieSealer.create(List.of(K1)).seal(DATA, "p", Duration.ofMinutes(1));
    CookieSealer rotated = CookieSealer.create(List.of(K2, K1));
    assertThat(rotated.unseal(sealedWithOld, "p")).isEqualTo(DATA);
    String sealedWithNew = rotated.seal(DATA, "p", Duration.ofMinutes(1));
    assertThatThrownBy(() -> CookieSealer.create(List.of(K1)).unseal(sealedWithNew, "p"))
        .isInstanceOf(SessionException.class);
  }

  @Test
  void validatesSecrets() {
    assertThatThrownBy(() -> CookieSealer.create(List.of()))
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> CookieSealer.create(null)).isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> CookieSealer.create(List.of("short"))).hasMessageContaining("32");
    assertThatThrownBy(() -> CookieSealer.create(List.of("a".repeat(40))))
        .hasMessageContaining("repeated");
    assertThatThrownBy(() -> CookieSealer.create(List.of(" ".repeat(40))))
        .isInstanceOf(ConfigurationException.class);
  }

  @Test
  void sealsTransactions() {
    CookieSealer s = CookieSealer.create(List.of(K1));
    LoginTransaction tx =
        new LoginTransaction("st", "no", "ve", "/x", Instant.ofEpochSecond(1_800_000_000L));
    String sealed = s.sealTransaction(tx, Duration.ofMinutes(10));
    assertThat(s.unsealTransaction(sealed)).isEqualTo(tx);
    String other =
        s.seal(
            "{\"state\":\"s\"}".getBytes(StandardCharsets.UTF_8),
            CookieSealer.TRANSACTION_PURPOSE,
            Duration.ofMinutes(1));
    assertThatThrownBy(() -> s.unsealTransaction(other)).hasMessageContaining("incomplete");
    String notJson = s.seal(DATA, CookieSealer.TRANSACTION_PURPOSE, Duration.ofMinutes(1));
    assertThatThrownBy(() -> s.unsealTransaction(notJson)).hasMessageContaining("JSON");
    // A sealed session value cannot be replayed as a transaction.
    String session = s.seal(DATA, "session", Duration.ofMinutes(1));
    assertThatThrownBy(() -> s.unsealTransaction(session)).isInstanceOf(SessionException.class);
  }
}
