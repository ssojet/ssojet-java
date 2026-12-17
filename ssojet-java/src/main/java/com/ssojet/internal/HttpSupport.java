package com.ssojet.internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.StringJoiner;

/** Small helpers around {@link HttpClient}. Internal. */
public final class HttpSupport {
  /** Largest response body read; anything longer is refused. */
  public static final int MAX_BODY_BYTES = 4 * 1024 * 1024;

  /** The User-Agent sent with every request. */
  public static final String USER_AGENT = "ssojet-java/" + Version.VERSION;

  private HttpSupport() {}

  /** A response with its body read as UTF-8 text. */
  public record Response(int status, HttpHeaders headers, String body) {
    /**
     * Whether the status is 2xx.
     *
     * @return true for 200-299
     */
    public boolean ok() {
      return status >= 200 && status < 300;
    }
  }

  /**
   * A new HTTP client with a connect timeout and no automatic redirects. Redirects are not followed
   * so that a bearer token is never replayed to another host.
   *
   * @param connectTimeout connect timeout
   * @return the client
   */
  public static HttpClient newClient(Duration connectTimeout) {
    return HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  /**
   * Sends a request and reads the body, refusing bodies over {@link #MAX_BODY_BYTES}.
   *
   * @param client the client
   * @param request the request
   * @return the response
   * @throws IOException on a network failure or an oversized body
   * @throws InterruptedException when interrupted
   */
  public static Response send(HttpClient client, HttpRequest request)
      throws IOException, InterruptedException {
    HttpResponse<InputStream> res = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
    try (InputStream in = res.body()) {
      byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
      if (bytes.length > MAX_BODY_BYTES) {
        throw new IOException("Response body is larger than " + MAX_BODY_BYTES + " bytes");
      }
      return new Response(
          res.statusCode(), res.headers(), new String(bytes, StandardCharsets.UTF_8));
    }
  }

  /**
   * Encodes form fields as {@code application/x-www-form-urlencoded}.
   *
   * @param fields the fields, in order
   * @return the encoded body
   */
  public static String form(Map<String, String> fields) {
    StringJoiner joiner = new StringJoiner("&");
    fields.forEach(
        (k, v) -> {
          if (v != null) {
            joiner.add(encode(k) + "=" + encode(v));
          }
        });
    return joiner.toString();
  }

  /**
   * Percent-encodes a query value or form field ({@code +} for space is avoided).
   *
   * @param value the value
   * @return the encoded value
   */
  public static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }

  /**
   * Whether a URI uses https, or http on a loopback host (for local development).
   *
   * @param uri the URI
   * @return true when acceptable
   */
  public static boolean isHttpsOrLoopback(URI uri) {
    String scheme = uri.getScheme();
    if ("https".equalsIgnoreCase(scheme)) {
      return uri.getHost() != null;
    }
    if (!"http".equalsIgnoreCase(scheme) || uri.getHost() == null) {
      return false;
    }
    String host = uri.getHost();
    return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
  }
}
