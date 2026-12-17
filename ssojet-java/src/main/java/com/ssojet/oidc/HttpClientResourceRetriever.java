package com.ssojet.oidc;

import com.nimbusds.jose.util.Resource;
import com.nimbusds.jose.util.ResourceRetriever;
import com.ssojet.internal.HttpSupport;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;

/** Fetches the JWKS with the client's {@link HttpClient}, so proxies and timeouts match. */
final class HttpClientResourceRetriever implements ResourceRetriever {
  private final HttpClient http;
  private final Duration timeout;

  HttpClientResourceRetriever(HttpClient http, Duration timeout) {
    this.http = http;
    this.timeout = timeout;
  }

  @Override
  public Resource retrieveResource(URL url) throws IOException {
    HttpRequest request;
    try {
      request =
          HttpRequest.newBuilder(url.toURI())
              .timeout(timeout)
              .header("Accept", "application/json")
              .header("User-Agent", HttpSupport.USER_AGENT)
              .GET()
              .build();
    } catch (URISyntaxException e) {
      throw new IOException("Invalid JWKS URL", e);
    }
    HttpSupport.Response res;
    try {
      res = HttpSupport.send(http, request);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InterruptedIOException("Interrupted while fetching the JWKS");
    }
    if (!res.ok()) {
      throw new IOException("JWKS request failed with HTTP " + res.status());
    }
    return new Resource(res.body(), res.headers().firstValue("Content-Type").orElse(null));
  }
}
