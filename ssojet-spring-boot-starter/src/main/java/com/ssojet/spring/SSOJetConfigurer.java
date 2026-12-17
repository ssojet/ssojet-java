package com.ssojet.spring;

import com.ssojet.oidc.SSOJetClient;
import java.net.URI;
import java.util.List;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Adds SSOJet login to a Spring Security filter chain:
 *
 * <pre>{@code
 * @Bean
 * SecurityFilterChain security(HttpSecurity http) throws Exception {
 *   http.authorizeHttpRequests(a -> a.requestMatchers("/").permitAll().anyRequest().authenticated())
 *       .with(SSOJetConfigurer.ssojet(), Customizer.withDefaults());
 *   return http.build();
 * }
 * }</pre>
 *
 * <p>It registers GET login and callback endpoints, a POST-only logout endpoint protected by Spring
 * Security's CSRF token, and an entry point that sends browsers to the login. It needs an {@link
 * SSOJetClient} and {@link SSOJetProperties} bean, which the starter's auto-configuration provides
 * when {@code ssojet.domain} is set.
 */
public final class SSOJetConfigurer extends AbstractHttpConfigurer<SSOJetConfigurer, HttpSecurity> {
  private SSOJetClient client;
  private SSOJetProperties properties;
  private SSOJetAuthoritiesMapper authoritiesMapper;

  private SSOJetConfigurer() {}

  /**
   * A new configurer.
   *
   * @return the configurer
   */
  public static SSOJetConfigurer ssojet() {
    return new SSOJetConfigurer();
  }

  /**
   * Uses this client instead of the {@link SSOJetClient} bean.
   *
   * @param client the client
   * @return this configurer
   */
  public SSOJetConfigurer client(SSOJetClient client) {
    this.client = client;
    return this;
  }

  /**
   * Uses these properties instead of the {@link SSOJetProperties} bean.
   *
   * @param properties the properties
   * @return this configurer
   */
  public SSOJetConfigurer properties(SSOJetProperties properties) {
    this.properties = properties;
    return this;
  }

  /**
   * Maps claims to authorities. Default: an {@link SSOJetAuthoritiesMapper} bean if there is one,
   * otherwise {@code ROLE_USER}.
   *
   * @param mapper the mapper
   * @return this configurer
   */
  public SSOJetConfigurer authoritiesMapper(SSOJetAuthoritiesMapper mapper) {
    this.authoritiesMapper = mapper;
    return this;
  }

  @Override
  public void init(HttpSecurity http) throws Exception {
    resolve(http);
    PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
    http.exceptionHandling(
        e ->
            e.authenticationEntryPoint(
                new SSOJetAuthenticationEntryPoint(properties.getLoginPath())));
    http.logout(
        l ->
            l.logoutRequestMatcher(paths.matcher(HttpMethod.POST, properties.getLogoutPath()))
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies("JSESSIONID")
                .logoutSuccessHandler(
                    new SSOJetLogoutSuccessHandler(
                        client,
                        baseUrl(properties),
                        properties.getPostLogoutPath(),
                        blankToNull(properties.getPostLogoutRedirectUri()))));
  }

  @Override
  public void configure(HttpSecurity http) {
    SecurityContextRepository repository = http.getSharedObject(SecurityContextRepository.class);
    if (repository == null) {
      repository = new HttpSessionSecurityContextRepository();
    }
    SSOJetLoginFilter filter =
        new SSOJetLoginFilter(
            client,
            properties.getLoginPath(),
            properties.getCallbackPath(),
            authoritiesMapper,
            repository);
    ApplicationContext context = http.getSharedObject(ApplicationContext.class);
    if (context != null) {
      context
          .getBeanProvider(SecurityContextHolderStrategy.class)
          .ifUnique(filter::setSecurityContextHolderStrategy);
    }
    http.addFilterAfter(postProcess(filter), LogoutFilter.class);
  }

  private void resolve(HttpSecurity http) {
    ApplicationContext context = http.getSharedObject(ApplicationContext.class);
    if (client == null) {
      client = context.getBean(SSOJetClient.class);
    }
    if (properties == null) {
      properties = context.getBean(SSOJetProperties.class);
    }
    if (authoritiesMapper == null) {
      authoritiesMapper =
          context
              .getBeanProvider(SSOJetAuthoritiesMapper.class)
              .getIfAvailable(() -> claims -> List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
  }

  /**
   * The public base URL: {@code app-base-url}, or else {@code redirect-uri} without its callback
   * path.
   */
  static String baseUrl(SSOJetProperties properties) {
    String url = properties.getAppBaseUrl();
    if (isBlank(url)) {
      url = properties.getRedirectUri();
      String callback = properties.getCallbackPath();
      if (callback != null && url.endsWith(callback)) {
        url = url.substring(0, url.length() - callback.length());
      } else {
        URI u = URI.create(url);
        url = u.getScheme() + "://" + u.getRawAuthority();
      }
    }
    return stripTrailingSlashes(url);
  }

  /** The redirect URI: {@code redirect-uri}, or else the base URL plus the callback path. */
  static String redirectUri(SSOJetProperties properties) {
    String explicit = properties.getRedirectUri();
    return isBlank(explicit) ? baseUrl(properties) + properties.getCallbackPath() : explicit;
  }

  static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String blankToNull(String s) {
    return isBlank(s) ? null : s;
  }

  private static String stripTrailingSlashes(String url) {
    while (url.endsWith("/")) {
      url = url.substring(0, url.length() - 1);
    }
    return url;
  }
}
