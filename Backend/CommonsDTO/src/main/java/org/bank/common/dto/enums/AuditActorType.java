package org.bank.common.dto.enums;

/** Kind of principal that performed an audited action. */
public enum AuditActorType {
    /** A person authenticated through Identity (staff or customer). */
    USER,
    /** Another microservice acting with its own credentials. */
    SERVICE,
    /** An internal job or the platform itself (scheduled tasks, migrations). */
    SYSTEM
}
