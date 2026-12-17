package com.ssojet.management;

import java.util.List;
import java.util.Map;

/**
 * Changes to a tenant; null fields are not changed. Build with {@link #builder()}.
 *
 * @param name new name, or null
 * @param displayName new display name, or null
 * @param externalId new external ID, or null
 * @param domains replaces the domains, or null
 * @param metadata replaces the metadata, or null to keep the current metadata
 * @param allowProfilesOutsideTenant the tenant rule, or null
 */
public record UpdateTenantParams(
    String name,
    String displayName,
    String externalId,
    List<String> domains,
    Map<String, Object> metadata,
    Boolean allowProfilesOutsideTenant) {

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /** Builds {@link UpdateTenantParams}. */
  public static final class Builder {
    private String name;
    private String displayName;
    private String externalId;
    private List<String> domains;
    private Map<String, Object> metadata;
    private Boolean allowProfilesOutsideTenant;

    private Builder() {}

    /**
     * New name.
     *
     * @param name the name
     * @return this builder
     */
    public Builder name(String name) {
      this.name = name;
      return this;
    }

    /**
     * New display name.
     *
     * @param displayName the display name
     * @return this builder
     */
    public Builder displayName(String displayName) {
      this.displayName = displayName;
      return this;
    }

    /**
     * New external ID.
     *
     * @param externalId the ID
     * @return this builder
     */
    public Builder externalId(String externalId) {
      this.externalId = externalId;
      return this;
    }

    /**
     * Replaces the domains.
     *
     * @param domains the domains
     * @return this builder
     */
    public Builder domains(List<String> domains) {
      this.domains = List.copyOf(domains);
      return this;
    }

    /**
     * Replaces the metadata.
     *
     * @param metadata the metadata
     * @return this builder
     */
    public Builder metadata(Map<String, Object> metadata) {
      this.metadata = metadata;
      return this;
    }

    /**
     * Whether members may have profiles outside the tenant.
     *
     * @param allow the rule
     * @return this builder
     */
    public Builder allowProfilesOutsideTenant(boolean allow) {
      this.allowProfilesOutsideTenant = allow;
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public UpdateTenantParams build() {
      return new UpdateTenantParams(
          name, displayName, externalId, domains, metadata, allowProfilesOutsideTenant);
    }
  }
}
