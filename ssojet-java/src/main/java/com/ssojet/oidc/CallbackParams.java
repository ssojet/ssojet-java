package com.ssojet.oidc;

import java.util.List;
import java.util.Map;

/**
 * The query parameters of the redirect back from SSOJet. Every value is attacker-controlled input.
 *
 * @param code the authorization code, or null
 * @param state the state, or null
 * @param error the error code, or null
 * @param errorDescription the error description, or null
 */
public record CallbackParams(String code, String state, String error, String errorDescription) {

  /**
   * Reads the parameters from a servlet-style parameter map. A parameter given more than once is
   * treated as absent, so that an attacker cannot smuggle a second value.
   *
   * @param params the query parameters
   * @return the callback parameters
   */
  public static CallbackParams fromParameterMap(Map<String, String[]> params) {
    return new CallbackParams(
        single(params.get("code")),
        single(params.get("state")),
        single(params.get("error")),
        single(params.get("error_description")));
  }

  /**
   * Reads the parameters from a multi-valued map, as {@link #fromParameterMap}.
   *
   * @param params the query parameters
   * @return the callback parameters
   */
  public static CallbackParams fromMultiValueMap(Map<String, List<String>> params) {
    return new CallbackParams(
        single(params.get("code")),
        single(params.get("state")),
        single(params.get("error")),
        single(params.get("error_description")));
  }

  private static String single(String[] values) {
    return (values != null && values.length == 1) ? values[0] : null;
  }

  private static String single(List<String> values) {
    return (values != null && values.size() == 1) ? values.get(0) : null;
  }
}
