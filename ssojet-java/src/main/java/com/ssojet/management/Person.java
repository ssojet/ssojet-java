package com.ssojet.management;

import java.util.Objects;

/**
 * A person named in an invitation.
 *
 * @param email the email (required)
 * @param firstName the first name, or null
 * @param lastName the last name, or null
 */
public record Person(String email, String firstName, String lastName) {
  /**
   * Requires the email.
   *
   * @param email the email
   * @param firstName the first name
   * @param lastName the last name
   */
  public Person {
    Objects.requireNonNull(email, "email");
  }

  /**
   * A person with only an email.
   *
   * @param email the email
   * @return the person
   */
  public static Person of(String email) {
    return new Person(email, null, null);
  }
}
