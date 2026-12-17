package com.ssojet.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssojet.ConfigurationException;
import com.ssojet.SessionException;
import com.ssojet.internal.Json;
import com.ssojet.internal.Secrets;
import com.ssojet.oidc.LoginTransaction;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Seals values for cookies with AES-256-GCM: confidential, tamper-evident, bound to a purpose and
 * with an expiry inside the ciphertext.
 *
 * <p>Keys are derived with HKDF-SHA256 from secrets of at least 32 characters. The first secret
 * seals; every secret is tried when unsealing, so a secret can be rotated by putting the new one
 * first and keeping the old one until existing cookies expire.
 */
public final class CookieSealer {
  /** Minimum secret length, in characters. */
  public static final int MIN_SECRET_LENGTH = 32;

  /** Purpose under which {@link #sealTransaction} seals. */
  public static final String TRANSACTION_PURPOSE = "login-transaction";

  private static final String PREFIX = "v1.";
  private static final int IV_LENGTH = 12;
  private static final int TAG_BITS = 128;
  private static final byte[] HKDF_SALT =
      "ssojet-java cookie sealer v1".getBytes(StandardCharsets.UTF_8);

  private final List<SecretKey> keys;
  private final Clock clock;

  private CookieSealer(List<String> secrets, Clock clock) {
    if (secrets == null || secrets.isEmpty()) {
      throw new ConfigurationException("At least one secret is required");
    }
    List<SecretKey> derived = new ArrayList<>();
    for (String s : secrets) {
      if (s == null || s.length() < MIN_SECRET_LENGTH) {
        throw new ConfigurationException(
            "Each secret must be at least " + MIN_SECRET_LENGTH + " characters");
      }
      if (new HashSet<>(List.of(s.split(""))).size() == 1 || s.isBlank()) {
        throw new ConfigurationException(
            "A secret must not be whitespace or a single repeated character");
      }
      derived.add(new SecretKeySpec(hkdf(s.getBytes(StandardCharsets.UTF_8)), "AES"));
    }
    this.keys = List.copyOf(derived);
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /**
   * A sealer for the given secrets, the first of which seals.
   *
   * @param secrets random secrets of at least 32 characters ({@code openssl rand -base64 32})
   * @return the sealer
   * @throws ConfigurationException when a secret is too short or degenerate
   */
  public static CookieSealer create(List<String> secrets) {
    return new CookieSealer(secrets, Clock.systemUTC());
  }

  /**
   * As {@link #create(List)}, with a clock for tests.
   *
   * @param secrets the secrets
   * @param clock the clock
   * @return the sealer
   */
  public static CookieSealer create(List<String> secrets, Clock clock) {
    return new CookieSealer(secrets, clock);
  }

  /**
   * Encrypts and authenticates a value.
   *
   * @param plaintext the value
   * @param purpose what the value is for; unsealing with another purpose fails
   * @param ttl how long the sealed value is accepted
   * @return a cookie-safe string
   */
  public String seal(byte[] plaintext, String purpose, Duration ttl) {
    Objects.requireNonNull(plaintext, "plaintext");
    long expires = clock.instant().plus(ttl).getEpochSecond();
    byte[] iv = Secrets.randomBytes(IV_LENGTH);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, keys.get(0), new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(aad(purpose));
      byte[] body =
          ByteBuffer.allocate(8 + plaintext.length).putLong(expires).put(plaintext).array();
      byte[] ct = cipher.doFinal(body);
      byte[] out = ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array();
      return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("AES-GCM is not available", e);
    }
  }

  /**
   * Decrypts a sealed value.
   *
   * @param sealed the value from {@link #seal}
   * @param purpose the purpose it was sealed for
   * @return the plaintext
   * @throws SessionException when it is malformed, tampered with, for another purpose or expired
   */
  public byte[] unseal(String sealed, String purpose) {
    if (sealed == null || !sealed.startsWith(PREFIX)) {
      throw new SessionException("Sealed value is missing or malformed");
    }
    byte[] raw;
    try {
      raw = Base64.getUrlDecoder().decode(sealed.substring(PREFIX.length()));
    } catch (IllegalArgumentException e) {
      throw new SessionException("Sealed value is malformed", e);
    }
    if (raw.length < IV_LENGTH + TAG_BITS / 8 + 8) {
      throw new SessionException("Sealed value is malformed");
    }
    for (SecretKey key : keys) {
      byte[] body;
      try {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, raw, 0, IV_LENGTH));
        cipher.updateAAD(aad(purpose));
        body = cipher.doFinal(raw, IV_LENGTH, raw.length - IV_LENGTH);
      } catch (GeneralSecurityException e) {
        continue; // Try the next key.
      }
      ByteBuffer buf = ByteBuffer.wrap(body);
      long expires = buf.getLong();
      if (clock.instant().isAfter(Instant.ofEpochSecond(expires))) {
        throw new SessionException("Sealed value has expired");
      }
      byte[] plaintext = new byte[buf.remaining()];
      buf.get(plaintext);
      return plaintext;
    }
    throw new SessionException("Sealed value could not be decrypted");
  }

  /**
   * Seals a login transaction for a short-lived cookie (HttpOnly, Secure, SameSite=Lax).
   *
   * @param tx the transaction
   * @param ttl its lifetime, normally {@link com.ssojet.oidc.SSOJetClient#TRANSACTION_TTL}
   * @return the cookie value
   */
  public String sealTransaction(LoginTransaction tx, Duration ttl) {
    ObjectNode node = Json.MAPPER.createObjectNode();
    node.put("state", tx.state());
    node.put("nonce", tx.nonce());
    node.put("code_verifier", tx.codeVerifier());
    node.put("return_to", tx.returnTo());
    node.put("created_at", tx.createdAt().getEpochSecond());
    try {
      return seal(Json.MAPPER.writeValueAsBytes(node), TRANSACTION_PURPOSE, ttl);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Opens a sealed login transaction.
   *
   * @param sealed the cookie value
   * @return the transaction
   * @throws SessionException when it is invalid or expired
   */
  public LoginTransaction unsealTransaction(String sealed) {
    byte[] plain = unseal(sealed, TRANSACTION_PURPOSE);
    JsonNode node;
    try {
      node = Json.MAPPER.readTree(plain);
    } catch (IOException e) {
      throw new SessionException("Sealed transaction is not valid JSON", e);
    }
    String state = Json.str(node, "state");
    String nonce = Json.str(node, "nonce");
    String verifier = Json.str(node, "code_verifier");
    if (state == null || nonce == null || verifier == null) {
      throw new SessionException("Sealed transaction is incomplete");
    }
    return new LoginTransaction(
        state,
        nonce,
        verifier,
        Json.str(node, "return_to"),
        Instant.ofEpochSecond(Json.num(node, "created_at")));
  }

  private static byte[] aad(String purpose) {
    return ("ssojet:" + Objects.requireNonNull(purpose, "purpose"))
        .getBytes(StandardCharsets.UTF_8);
  }

  /** HKDF-SHA256 (RFC 5869), one 32-byte output block. */
  private static byte[] hkdf(byte[] ikm) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(HKDF_SALT, "HmacSHA256"));
      byte[] prk = mac.doFinal(ikm);
      mac.init(new SecretKeySpec(prk, "HmacSHA256"));
      mac.update("aes-256-gcm".getBytes(StandardCharsets.UTF_8));
      mac.update((byte) 1);
      return mac.doFinal();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }

  @Override
  public String toString() {
    return "CookieSealer[keys=" + keys.size() + "]";
  }
}
