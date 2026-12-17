package com.ssojet.oidc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReturnToTest {
  @ParameterizedTest
  @ValueSource(
      strings = {"/", "/dashboard", "/a/b?x=1&y=%2F#frag", "/caf%C3%A9", "/a//b", "/a\\b", "/%20x"})
  void keepsSameOriginPaths(String path) {
    assertThat(ReturnTo.sanitize(path)).isEqualTo(path);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "dashboard",
        "https://evil.test",
        "//evil.test",
        "/\\evil.test",
        "\\\\evil.test",
        "/%2Fevil.test",
        "/%2fevil.test",
        "/%5Cevil.test",
        "/%252F%252Fevil.test",
        "/%25252F%25252Fevil.test",
        "/\tevil",
        "/\n/evil",
        "/%09/evil.test",
        "/%0d%0aSet-Cookie:x",
        "/ x",
        "/%zz",
        "javascript:alert(1)",
        " /x"
      })
  void refusesEverythingElse(String path) {
    assertThat(ReturnTo.sanitize(path)).isEqualTo("/");
    assertThat(ReturnTo.isSafe(path)).isFalse();
  }

  @org.junit.jupiter.api.Test
  void refusesNullAndOverlong() {
    assertThat(ReturnTo.sanitize(null)).isEqualTo("/");
    assertThat(ReturnTo.sanitize("/" + "a".repeat(3000))).isEqualTo("/");
  }
}
