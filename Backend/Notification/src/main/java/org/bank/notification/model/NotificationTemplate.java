package org.bank.notification.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.util.UuidV7Generator;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Reusable message text with {{placeholders}}, addressed by its unique code. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "notification_templates")
public class NotificationTemplate {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "code", nullable = false, updatable = false, length = 120)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false, length = 20)
    private NotificationChannel channel;

    @Column(name = "subject_template", length = 512)
    private String subjectTemplate;

    @Column(name = "body_template", nullable = false)
    private String bodyTemplate;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "sensitive", nullable = false)
    private boolean sensitive;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by")
    private UUID updatedBy;

    public static NotificationTemplate create(String code, NotificationChannel channel, String subjectTemplate,
                                              String bodyTemplate, String description, boolean sensitive,
                                              UUID by, OffsetDateTime now) {
        NotificationTemplate t = new NotificationTemplate();
        t.code = code;
        t.channel = channel;
        t.subjectTemplate = subjectTemplate;
        t.bodyTemplate = bodyTemplate;
        t.description = description;
        t.sensitive = sensitive;
        t.createdAt = now;
        t.updatedAt = now;
        t.createdBy = by;
        t.updatedBy = by;
        return t;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UuidV7Generator.generateUUIDV7();
        }
    }

    public void update(String subjectTemplate, String bodyTemplate, String description, boolean sensitive,
                       UUID by, OffsetDateTime now) {
        this.subjectTemplate = subjectTemplate;
        this.bodyTemplate = bodyTemplate;
        this.description = description;
        this.sensitive = sensitive;
        this.updatedBy = by;
        this.updatedAt = now;
    }
}
