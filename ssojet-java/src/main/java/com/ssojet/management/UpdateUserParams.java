package com.ssojet.management;

import java.util.Map;

/**
 * Changes to a user; null fields keep their current value. The email cannot be changed. Build with
 * {@link #builder()}.
 *
 * @param phone new phone, or null
 * @param firstName new first name, or null
 * @param lastName new last name, or null
 * @param avatarUrl new avatar URL, or null
 * @param userMetadata new metadata, or null
 * @param isActive activate or deactivate, or null
 */
public record UpdateUserParams(
    String phone,
    String firstName,
    String lastName,
    String avatarUrl,
    Map<String, Object> userMetadata,
    Boolean isActive) {

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /** Builds {@link UpdateUserParams}. */
  public static final class Builder {
    private String phone;
    private String firstName;
    private String lastName;
    private String avatarUrl;
    private Map<String, Object> userMetadata;
    private Boolean isActive;

    private Builder() {}

    /**
     * New phone.
     *
     * @param phone the phone
     * @return this builder
     */
    public Builder phone(String phone) {
      this.phone = phone;
      return this;
    }

    /**
     * New first name.
     *
     * @param firstName the first name
     * @return this builder
     */
    public Builder firstName(String firstName) {
      this.firstName = firstName;
      return this;
    }

    /**
     * New last name.
     *
     * @param lastName the last name
     * @return this builder
     */
    public Builder lastName(String lastName) {
      this.lastName = lastName;
      return this;
    }

    /**
     * New avatar URL.
     *
     * @param avatarUrl the URL
     * @return this builder
     */
    public Builder avatarUrl(String avatarUrl) {
      this.avatarUrl = avatarUrl;
      return this;
    }

    /**
     * New metadata.
     *
     * @param userMetadata the metadata
     * @return this builder
     */
    public Builder userMetadata(Map<String, Object> userMetadata) {
      this.userMetadata = userMetadata;
      return this;
    }

    /**
     * Activates or deactivates the user.
     *
     * @param isActive the state
     * @return this builder
     */
    public Builder isActive(boolean isActive) {
      this.isActive = isActive;
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public UpdateUserParams build() {
      return new UpdateUserParams(phone, firstName, lastName, avatarUrl, userMetadata, isActive);
    }
  }
}
