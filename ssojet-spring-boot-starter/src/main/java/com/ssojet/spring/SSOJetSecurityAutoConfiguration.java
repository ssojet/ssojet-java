package com.ssojet.spring;

import com.ssojet.oidc.SSOJetClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.security.ConditionalOnDefaultWebSecurity;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * When the application defines no {@link SecurityFilterChain} of its own, requires a signed-in
 * SSOJet user for every request, with the login, callback and logout endpoints of {@link
 * SSOJetConfigurer}. Define your own chain (and apply {@link SSOJetConfigurer}) to choose which
 * paths are public.
 */
@AutoConfiguration(before = SecurityAutoConfiguration.class, after = SSOJetAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(SecurityFilterChain.class)
public class SSOJetSecurityAutoConfiguration {

  /**
   * The default filter chain.
   *
   * @param http the builder
   * @return the chain
   * @throws Exception when Spring Security fails to build it
   */
  @Bean
  @Order(SecurityProperties.BASIC_AUTH_ORDER)
  @ConditionalOnDefaultWebSecurity
  @ConditionalOnBean(SSOJetClient.class)
  public SecurityFilterChain ssojetSecurityFilterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
        .with(SSOJetConfigurer.ssojet(), Customizer.withDefaults());
    return http.build();
  }

  /**
   * Access tokens with refresh.
   *
   * @param client the client
   * @return the service
   */
  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(SSOJetClient.class)
  public SSOJetTokenService ssojetTokenService(SSOJetClient client) {
    return new SSOJetTokenService(client);
  }
}
