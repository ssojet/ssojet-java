package com.ssojet.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssojet.management.SSOJetManagement;
import com.ssojet.oidc.SSOJetClient;
import com.ssojet.webhooks.WebhookVerifier;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.server.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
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
  void standardEnvironmentVariablesBind() {
    Map<String, Object> env = new HashMap<>();
    env.put("SSOJET_DOMAIN", "acme.auth.ssojet.com");
    env.put("SSOJET_CLIENT_ID", "c");
    env.put("SSOJET_CLIENT_SECRET", "s");
    env.put("SSOJET_REDIRECT_URI", "https://app.example.com/auth/callback");
    env.put("SSOJET_POST_LOGOUT_REDIRECT_URI", "https://app.example.com/bye");
    env.put("SSOJET_MANAGEMENT_CLIENT_ID", "m");
    env.put("SSOJET_MANAGEMENT_CLIENT_SECRET", "ms");
    env.put("SSOJET_WEBHOOK_SECRET", "whsec");
    plain
        .withInitializer(
            ctx ->
                ctx.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                        new SystemEnvironmentPropertySource(
                            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env)))
        .run(
            ctx -> {
              assertThat(ctx).hasNotFailed();
              SSOJetProperties p = ctx.getBean(SSOJetProperties.class);
              assertThat(p.getDomain()).isEqualTo("acme.auth.ssojet.com");
              assertThat(p.getClientId()).isEqualTo("c");
              assertThat(p.getClientSecret()).isEqualTo("s");
              assertThat(p.getPostLogoutRedirectUri()).isEqualTo("https://app.example.com/bye");
              assertThat(p.getManagement().getClientId()).isEqualTo("m");
              assertThat(p.getManagement().getClientSecret()).isEqualTo("ms");
              assertThat(p.getWebhook().getSecret()).isEqualTo("whsec");
              assertThat(ctx.getBean(SSOJetClient.class).redirectUri())
                  .hasToString("https://app.example.com/auth/callback");
              assertThat(ctx).hasSingleBean(SSOJetManagement.class);
              assertThat(ctx).hasSingleBean(WebhookVerifier.class);
            });
  }

  @Test
  void redirectUriReplacesAppBaseUrl() {
    plain
        .withPropertyValues(
            "ssojet.domain=acme.auth.ssojet.com",
            "ssojet.client-id=c",
            "ssojet.client-secret=s",
            "ssojet.redirect-uri=https://app.example.com/ctx/auth/callback")
        .run(
            ctx -> {
              assertThat(ctx.getBean(SSOJetClient.class).redirectUri())
                  .hasToString("https://app.example.com/ctx/auth/callback");
              assertThat(SSOJetConfigurer.baseUrl(ctx.getBean(SSOJetProperties.class)))
                  .isEqualTo("https://app.example.com/ctx");
            });
    SSOJetProperties p = new SSOJetProperties();
    p.setRedirectUri("https://app.example.com/other/cb");
    assertThat(SSOJetConfigurer.baseUrl(p)).isEqualTo("https://app.example.com");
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
