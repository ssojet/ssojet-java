package com.ssojet.spring;

import com.ssojet.oidc.IdTokenClaims;
import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;

/**
 * Maps a signed-in user's verified claims to Spring Security authorities. Define a bean of this
 * type to replace the default, which grants {@code ROLE_USER}.
 */
@FunctionalInterface
public interface SSOJetAuthoritiesMapper {
  /**
   * The authorities of a user.
   *
   * @param claims the verified ID token claims
   * @return the authorities
   */
  Collection<? extends GrantedAuthority> authorities(IdTokenClaims claims);
}
