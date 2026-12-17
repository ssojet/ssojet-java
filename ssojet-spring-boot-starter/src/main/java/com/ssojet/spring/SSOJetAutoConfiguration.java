package com.ssojet.spring;

import com.ssojet.ConfigurationException;
import com.ssojet.management.RetryOptions;
import com.ssojet.management.SSOJetManagement;
import com.ssojet.oidc.SSOJetClient;
import com.ssojet.webhooks.WebhookVerifier;
import java.time.Duration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.server.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Creates the {@link SSOJetClient} ({@code ssojet.domain}), {@link SSOJetManagement} ({@code
 * ssojet.management.client-id}) and {@link WebhookVerifier} ({@code ssojet.webhook.secret}) beans.
 * Each backs off when you define your own.
 */
@AutoConfiguration
@EnableConfigurationProperties(SSOJetProperties.class)
public class SSOJetAutoConfiguration {

  /**
   * The OIDC login client.
   *
   * @param p the properties
   * @return the client
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnProperty(prefix = "ssojet", name = "domain")
  public SSOJetClient ssojetClient(SSOJetProperties p) {
    if (SSOJetConfigurer.isBlank(p.getAppBaseUrl())
        && SSOJetConfigurer.isBlank(p.getRedirectUri())) {
      throw new ConfigurationException(
          "ssojet.app-base-url or ssojet.redirect-uri is required when ssojet.domain is set");
    }
    SSOJetClient.Builder b =
        SSOJetClient.builder()
            .domain(p.getDomain())
            .clientId(p.getClientId())
            .clientSecret(p.getClientSecret())
            .redirectUri(SSOJetConfigurer.redirectUri(p))
            .scope(p.getScope())
            .issuer(p.getIssuer());
    if (p.getClockSkew() != null) {
      b.clockSkew(p.getClockSkew());
    }
    return b.build();
  }

  /**
   * The Management API client.
   *
   * @param p the properties
   * @return the client
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnProperty(prefix = "ssojet.management", name = "client-id")
  public SSOJetManagement ssojetManagement(SSOJetProperties p) {
    SSOJetProperties.Management m = p.getManagement();
    return SSOJetManagement.builder()
        .clientId(m.getClientId())
        .clientSecret(m.getClientSecret())
        .apiUrl(m.getApiUrl())
        .scope(m.getScope())
        .timeout(m.getTimeout())
        .retry(m.getMaxRetries() > 0 ? RetryOptions.of(m.getMaxRetries()) : RetryOptions.none())
        .build();
  }

  /**
   * The webhook verifier.
   *
   * @param p the properties
   * @return the verifier
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnProperty(prefix = "ssojet.webhook", name = "secret")
  public WebhookVerifier ssojetWebhookVerifier(SSOJetProperties p) {
    Duration tolerance = p.getWebhook().getTolerance();
    return WebhookVerifier.builder()
        .secret(p.getWebhook().getSecret())
        .tolerance(tolerance == null ? WebhookVerifier.DEFAULT_TOLERANCE : tolerance)
        .build();
  }

  /** Servlet-only beans. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @ConditionalOnClass(CookieSameSiteSupplier.class)
  static class ServletConfiguration {
    /**
     * {@code SameSite=Lax} on the session cookie, so it is sent on the top-level redirect back from
     * SSOJet but not on cross-site subrequests. The servlet container already marks it HttpOnly,
     * and Secure on https requests.
     *
     * @return the supplier
     */
    @Bean
    @ConditionalOnMissingBean(name = "ssojetSessionCookieSameSite")
    CookieSameSiteSupplier ssojetSessionCookieSameSite() {
      return CookieSameSiteSupplier.ofLax().whenHasName("JSESSIONID");
    }
  }
}
