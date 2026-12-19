package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import com.team12.hms.application.port.out.VoucherPort;
import com.team12.hms.infrastructure.persistence.entity.VoucherEntity;
import com.team12.hms.infrastructure.persistence.repository.VoucherRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public class VoucherPersistenceAdapter implements VoucherPort {

    private final VoucherRepository repository;
    private final EntityManager entityManager;

    public VoucherPersistenceAdapter(VoucherRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public List<Voucher> findAllOrdered() {
        return repository.findAllByOrderByCodeAsc().stream()
                .map(VoucherPersistenceAdapter::toDomain)
                .toList();
    }

    @Override
    public Optional<Voucher> findByCode(String code) {
        return repository.findById(code).map(VoucherPersistenceAdapter::toDomain);
    }

    @Override
    public boolean existsByCode(String code) {
        return repository.existsById(code);
    }

    @Override
    public Voucher create(Voucher voucher) {
        VoucherEntity entity = new VoucherEntity();
        entity.setCode(voucher.getCode());
        applyFields(entity, voucher);
        entityManager.persist(entity);
        entityManager.flush();
        return toDomain(entity);
    }

    @Override
    public Voucher update(Voucher voucher) {
        VoucherEntity entity = repository.findById(voucher.getCode())
                .orElseThrow(() -> new IllegalStateException("Voucher missing during update: " + voucher.getCode()));
        applyFields(entity, voucher);
        return toDomain(repository.saveAndFlush(entity));
    }

    private static void applyFields(VoucherEntity entity, Voucher voucher) {
        entity.setType(voucher.getType().name());
        entity.setValue(voucher.getValue());
        entity.setMaxDiscount(voucher.getMaxDiscount() != null ? voucher.getMaxDiscount().setScale(0) : null);
        entity.setMinNights((short) voucher.getMinNights());
        entity.setValidFrom(voucher.getValidFrom());
        entity.setValidTo(voucher.getValidTo());
    }

    private static Voucher toDomain(VoucherEntity e) {
        BigDecimal maxDiscount = e.getMaxDiscount() != null ? e.getMaxDiscount().setScale(0) : null;
        return Voucher.create(
                e.getCode(),
                VoucherType.valueOf(e.getType()),
                e.getValue(),
                maxDiscount,
                e.getMinNights(),
                e.getValidFrom(),
                e.getValidTo()
        );
    }
}
