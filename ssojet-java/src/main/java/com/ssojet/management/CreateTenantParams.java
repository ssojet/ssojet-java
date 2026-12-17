package com.ssojet.management;

import java.util.List;
import java.util.Map;

/**
 * A new tenant. Build with {@link #builder(String, List)}.
 *
 * @param name unique name; SSOJet stores it lower-cased
 * @param domains at least one email domain, e.g. {@code acme.com}
 * @param displayName the display name, or null
 * @param externalId your own ID, or null
 * @param metadata custom metadata, or null
 * @param ownerUserIds users to add as owners, or empty
 */
public record CreateTenantParams(
    String name,
    List<String> domains,
    String displayName,
    String externalId,
    Map<String, Object> metadata,
    List<String> ownerUserIds) {

  /**
   * A builder for a tenant with a name and domains.
   *
   * @param name the name
   * @param domains the domains
   * @return the builder
   */
  public static Builder builder(String name, List<String> domains) {
    return new Builder(name, domains);
  }

  /** Builds {@link CreateTenantParams}. */
  public static final class Builder {
    private final String name;
    private final List<String> domains;
    private String displayName;
    private String externalId;
    private Map<String, Object> metadata;
    private List<String> ownerUserIds = List.of();

    private Builder(String name, List<String> domains) {
      this.name = name;
      this.domains = domains;
    }

    /**
     * The display name.
     *
     * @param displayName the display name
     * @return this builder
     */
    public Builder displayName(String displayName) {
      this.displayName = displayName;
      return this;
    }

    /**
     * Your own ID for the tenant.
     *
     * @param externalId the ID
     * @return this builder
     */
    public Builder externalId(String externalId) {
      this.externalId = externalId;
      return this;
    }

    /**
     * Custom metadata.
     *
     * @param metadata the metadata
     * @return this builder
     */
    public Builder metadata(Map<String, Object> metadata) {
      this.metadata = metadata;
      return this;
    }

    /**
     * Users to add as owners of the new tenant.
     *
     * @param userIds the user IDs
     * @return this builder
     */
    public Builder ownerUserIds(List<String> userIds) {
      this.ownerUserIds = List.copyOf(userIds);
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public CreateTenantParams build() {
      return new CreateTenantParams(name, domains, displayName, externalId, metadata, ownerUserIds);
    }
  }
}
