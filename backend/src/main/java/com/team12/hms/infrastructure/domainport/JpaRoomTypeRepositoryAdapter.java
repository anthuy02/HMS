package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.RoomType;
import com.hms.domain.port.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class JpaRoomTypeRepositoryAdapter implements RoomTypeRepository {
    private final com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository jpa;

    private final jakarta.persistence.EntityManager em;
    private final com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout;

    public JpaRoomTypeRepositoryAdapter(com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository jpa,
                                        jakarta.persistence.EntityManager em,
                                        com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout) {
        this.jpa = jpa;
        this.em = em;
        this.lockTimeout = lockTimeout;
    }

    @Override
    public Optional<RoomType> findById(UUID id) {
        return jpa.findById(id).map(JpaRoomTypeRepositoryAdapter::toDomain);
    }

    /** BR-92: SELECT ... FOR UPDATE; phải gọi trong giao dịch đang hoạt động. */
    @Override
    public Optional<RoomType> findByIdForUpdate(UUID id) {
        lockTimeout.apply(em);
        return jpa.lockById(id).map(JpaRoomTypeRepositoryAdapter::toDomain);
    }

    private static RoomType toDomain(RoomTypeEntity e) {
        return RoomType.create(e.getRoomTypeId(), e.getRoomTypeName(), e.getBaseNightlyRate(), e.getMaxCapacity());
    }
}
