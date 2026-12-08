package org.bank.notification.service;

import lombok.RequiredArgsConstructor;
import org.bank.notification.model.NotificationTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Append-only record of template content at every create and edit (N12). */
@Component
@RequiredArgsConstructor
public class TemplateHistory {

    public record Entry(String templateCode, long templateVersion, UUID changedBy, OffsetDateTime changedAt,
                        String subjectTemplate, String bodyTemplate, String description, boolean sensitive) { }

    private final JdbcTemplate jdbc;

    public void record(NotificationTemplate template, UUID actor, OffsetDateTime at) {
        jdbc.update("""
                insert into notification_template_history (template_code, template_version, changed_by, changed_at,
                    subject_template, body_template, description, sensitive)
                values (?, ?, ?, ?, ?, ?, ?, ?)""",
                template.getCode(), template.getVersion(), actor, at, template.getSubjectTemplate(),
                template.getBodyTemplate(), template.getDescription(), template.isSensitive());
    }

    public List<Entry> list(String code) {
        return jdbc.query("select * from notification_template_history where template_code = ? order by id desc",
                (rs, n) -> new Entry(rs.getString("template_code"), rs.getLong("template_version"),
                        rs.getObject("changed_by", UUID.class), rs.getObject("changed_at", OffsetDateTime.class),
                        rs.getString("subject_template"), rs.getString("body_template"), rs.getString("description"),
                        rs.getBoolean("sensitive")),
                code);
    }
}
