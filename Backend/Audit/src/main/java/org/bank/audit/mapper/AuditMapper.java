package org.bank.audit.mapper;

import org.bank.audit.model.AuditLog;
import org.bank.audit.service.PayloadCodec;
import org.bank.common.dto.response.AuditLogResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapStructConfig.class, uses = PayloadCodec.class)
public interface AuditMapper {

    @Mapping(target = "payload", source = "payloadJson", qualifiedByName = "readPayload")
    AuditLogResponse toResponse(AuditLog log);
}
