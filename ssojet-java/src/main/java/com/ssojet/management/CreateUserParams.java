package com.ssojet.management;

import java.util.Map;

/**
 * A new user. Build with {@link #builder(String)}.
 *
 * @param email the email (required); SSOJet stores it lower-cased
 * @param phone the phone, or null
 * @param firstName the first name, or null
 * @param lastName the last name, or null
 * @param avatarUrl the avatar URL, or null
 * @param userMetadata custom metadata, or null
 */
public record CreateUserParams(
    String email,
    String phone,
    String firstName,
    String lastName,
    String avatarUrl,
    Map<String, Object> userMetadata) {

  /**
   * A builder for a user with an email.
   *
   * @param email the email
   * @return the builder
   */
  public static Builder builder(String email) {
    return new Builder(email);
  }

  /** Builds {@link CreateUserParams}. */
  public static final class Builder {
    private final String email;
    private String phone;
    private String firstName;
    private String lastName;
    private String avatarUrl;
    private Map<String, Object> userMetadata;

    private Builder(String email) {
      this.email = email;
    }

    /**
     * The phone.
     *
     * @param phone the phone
     * @return this builder
     */
    public Builder phone(String phone) {
      this.phone = phone;
      return this;
    }

    /**
     * The first name.
     *
     * @param firstName the first name
     * @return this builder
     */
    public Builder firstName(String firstName) {
      this.firstName = firstName;
      return this;
    }

    /**
     * The last name.
     *
     * @param lastName the last name
     * @return this builder
     */
    public Builder lastName(String lastName) {
      this.lastName = lastName;
      return this;
    }

    /**
     * The avatar URL.
     *
     * @param avatarUrl the URL
     * @return this builder
     */
    public Builder avatarUrl(String avatarUrl) {
      this.avatarUrl = avatarUrl;
      return this;
    }

    /**
     * Custom metadata.
     *
     * @param userMetadata the metadata
     * @return this builder
     */
    public Builder userMetadata(Map<String, Object> userMetadata) {
      this.userMetadata = userMetadata;
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public CreateUserParams build() {
      return new CreateUserParams(email, phone, firstName, lastName, avatarUrl, userMetadata);
    }
  }
}
