package org.bank.common.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.bank.common.dto.enums.NotificationChannel;

import java.util.Map;

/**
 * Queues one notification for asynchronous delivery. Either {@code templateCode} (rendered with {@code params}) or an
 * explicit {@code subject} and {@code body} must be given. {@code externalId} makes the call idempotent: a repeated
 * request with the same value returns the notification created by the first one. {@code channel} defaults to EMAIL.
 * {@code branchCode} names the branch the message is about, so that branch-bound staff can see it; leave it out when
 * the message belongs to no branch.
 */
public record SendNotificationRequest(
        NotificationChannel channel,
        @Size(max = 120) @Pattern(regexp = "[A-Z0-9]+(_[A-Z0-9]+)*",
                message = "must be an upper-case template code, e.g. MFA_CODE") String templateCode,
        @NotBlank @Size(max = 320) String recipient,
        @Size(max = 512) String subject,
        @Size(max = 20000) String body,
        @Size(max = 30, message = "must not have more than 30 parameters") Map<@NotBlank @Size(max = 60) String, @Size(max = 2000) String> params,
        @Size(max = 128) @Pattern(regexp = "[A-Za-z0-9._:-]*",
                message = "may contain letters, digits and . _ : - only") String externalId,
        @Size(max = 20) String branchCode) {

    /** A message that belongs to no branch. */
    public SendNotificationRequest(NotificationChannel channel, String templateCode, String recipient, String subject,
                                   String body, Map<String, String> params, String externalId) {
        this(channel, templateCode, recipient, subject, body, params, externalId, null);
    }
}
