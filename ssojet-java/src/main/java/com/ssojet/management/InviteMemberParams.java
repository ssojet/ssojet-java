package com.ssojet.management;

import java.util.List;

/**
 * An invitation to a tenant. Build with {@link #builder(Person, Person, List)}.
 *
 * @param invitee who to invite
 * @param inviter who is inviting; shown in the invitation email
 * @param roleIds at least one role ID
 * @param expiresInMinutes lifetime in minutes, or null for 10080 (7 days)
 * @param sendEmail whether SSOJet sends the invitation email
 */
public record InviteMemberParams(
    Person invitee,
    Person inviter,
    List<String> roleIds,
    Integer expiresInMinutes,
    boolean sendEmail) {

  /**
   * A builder; the email is sent by default.
   *
   * @param invitee who to invite
   * @param inviter who is inviting
   * @param roleIds at least one role ID
   * @return the builder
   */
  public static Builder builder(Person invitee, Person inviter, List<String> roleIds) {
    return new Builder(invitee, inviter, roleIds);
  }

  /** Builds {@link InviteMemberParams}. */
  public static final class Builder {
    private final Person invitee;
    private final Person inviter;
    private final List<String> roleIds;
    private Integer expiresInMinutes;
    private boolean sendEmail = true;

    private Builder(Person invitee, Person inviter, List<String> roleIds) {
      this.invitee = invitee;
      this.inviter = inviter;
      this.roleIds = roleIds;
    }

    /**
     * Lifetime of the invitation.
     *
     * @param minutes the lifetime in minutes
     * @return this builder
     */
    public Builder expiresInMinutes(int minutes) {
      this.expiresInMinutes = minutes;
      return this;
    }

    /**
     * Whether SSOJet sends the invitation email. Default true.
     *
     * @param sendEmail whether to send it
     * @return this builder
     */
    public Builder sendEmail(boolean sendEmail) {
      this.sendEmail = sendEmail;
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public InviteMemberParams build() {
      return new InviteMemberParams(invitee, inviter, roleIds, expiresInMinutes, sendEmail);
    }
  }
}
