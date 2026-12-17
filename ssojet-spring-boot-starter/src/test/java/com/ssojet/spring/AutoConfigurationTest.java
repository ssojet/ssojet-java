package com.ssojet.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssojet.management.SSOJetManagement;
import com.ssojet.oidc.SSOJetClient;
import com.ssojet.webhooks.WebhookVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.server.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

class AutoConfigurationTest {
  static final String[] LOGIN = {
    "ssojet.domain=acme.auth.ssojet.com",
    "ssojet.client-id=c",
    "ssojet.client-secret=s",
    "ssojet.app-base-url=https://app.example.com/"
  };

  final ApplicationContextRunner plain =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(SSOJetAutoConfiguration.class));

  final WebApplicationContextRunner web =
      new WebApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  SSOJetAutoConfiguration.class,
                  SSOJetSecurityAutoConfiguration.class,
                  SecurityAutoConfiguration.class));

  @Test
  void nothingWithoutProperties() {
    plain.run(
        ctx -> {
          assertThat(ctx).doesNotHaveBean(SSOJetClient.class);
          assertThat(ctx).doesNotHaveBean(SSOJetManagement.class);
          assertThat(ctx).doesNotHaveBean(WebhookVerifier.class);
          assertThat(ctx).hasSingleBean(SSOJetProperties.class);
        });
  }

  @Test
  void loginClientFromProperties() {
    plain
        .withPropertyValues(LOGIN)
        .withPropertyValues("ssojet.scope=openid email", "ssojet.clock-skew=30s")
        .run(
            ctx -> {
              SSOJetClient client = ctx.getBean(SSOJetClient.class);
              assertThat(client.redirectUri()).hasToString("https://app.example.com/auth/callback");
              assertThat(client.issuer()).isEqualTo("https://acme.auth.ssojet.com/");
            });
  }

  @Test
  void loginRequiresAppBaseUrl() {
    plain
        .withPropertyValues("ssojet.domain=a.test", "ssojet.client-id=c", "ssojet.client-secret=s")
        .run(ctx -> assertThat(ctx).hasFailed());
  }

  @Test
  void managementAndWebhookFromProperties() {
    plain
        .withPropertyValues(
            "ssojet.management.client-id=m",
            "ssojet.management.client-secret=ms",
            "ssojet.management.max-retries=2",
            "ssojet.management.api-url=https://api.example.test/api/v1",
            "ssojet.webhook.secret=whsec",
            "ssojet.webhook.tolerance=60s")
        .run(
            ctx -> {
              assertThat(ctx.getBean(SSOJetManagement.class).toString())
                  .contains("https://api.example.test/api/v1")
                  .doesNotContain("ms]");
              assertThat(ctx.getBean(WebhookVerifier.class).toString()).contains("PT1M");
            });
    plain
        .withPropertyValues("ssojet.management.client-id=m", "ssojet.management.client-secret=ms")
        .run(ctx -> assertThat(ctx).hasSingleBean(SSOJetManagement.class));
  }

  @Test
  void defaultSecurityChainAndCookieSettings() {
    web.withPropertyValues(LOGIN)
        .run(
            ctx -> {
              assertThat(ctx).hasBean("ssojetSecurityFilterChain");
              assertThat(ctx).hasSingleBean(SSOJetTokenService.class);
              CookieSameSiteSupplier supplier =
                  ctx.getBean("ssojetSessionCookieSameSite", CookieSameSiteSupplier.class);
              assertThat(supplier.getSameSite(new jakarta.servlet.http.Cookie("JSESSIONID", "x")))
                  .isEqualTo(org.springframework.boot.web.server.Cookie.SameSite.LAX);
              assertThat(supplier.getSameSite(new jakarta.servlet.http.Cookie("other", "x")))
                  .isNull();
              SecurityFilterChain chain = ctx.getBean(SecurityFilterChain.class);
              assertThat(chain.matches(new MockHttpServletRequest("GET", "/x"))).isTrue();
              assertThat(chain.getFilters()).anyMatch(f -> f instanceof SSOJetLoginFilter);
            });
  }

  @Test
  void backsOffForApplicationSecurityChain() {
    web.withPropertyValues(LOGIN)
        .withUserConfiguration(OwnChain.class)
        .run(
            ctx -> {
              assertThat(ctx).doesNotHaveBean("ssojetSecurityFilterChain");
              assertThat(ctx.getBean(SecurityFilterChain.class).getFilters())
                  .anyMatch(f -> f instanceof SSOJetLoginFilter);
            });
  }

  @Test
  void noDefaultChainWithoutLogin() {
    web.run(ctx -> assertThat(ctx).doesNotHaveBean("ssojetSecurityFilterChain"));
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnChain {
    @Bean
    SecurityFilterChain own(HttpSecurity http) throws Exception {
      http.authorizeHttpRequests(
              a ->
                  a.requestMatchers(
                          org.springframework.security.web.servlet.util.matcher
                              .PathPatternRequestMatcher.withDefaults()
                              .matcher("/"))
                      .permitAll()
                      .anyRequest()
                      .authenticated())
          .with(
              SSOJetConfigurer.ssojet().authoritiesMapper(c -> java.util.List.of()),
              Customizer.withDefaults());
      return http.build();
    }
  }
}
