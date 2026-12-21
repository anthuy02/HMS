package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.model.ServiceCatalogItem;
import com.hms.domain.model.ServiceCategory;
import com.team12.hms.application.port.out.ServiceCatalogPort;
import com.team12.hms.infrastructure.persistence.entity.ServiceCatalogItemEntity;
import com.team12.hms.infrastructure.persistence.repository.ServiceCatalogItemRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public class ServiceCatalogPersistenceAdapter implements ServiceCatalogPort {

    private final ServiceCatalogItemRepository repository;
    private final EntityManager entityManager;

    public ServiceCatalogPersistenceAdapter(ServiceCatalogItemRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public List<ServiceCatalogItem> findAllOrdered() {
        return repository.findAllByOrderByCodeAsc().stream()
                .map(ServiceCatalogPersistenceAdapter::toDomain)
                .toList();
    }

    @Override
    public Optional<ServiceCatalogItem> findByCode(String code) {
        return repository.findById(code).map(ServiceCatalogPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<ServiceCatalogItem> findByCodeForUpdate(String code) {
        return repository.findByCodeForUpdate(code).map(ServiceCatalogPersistenceAdapter::toDomain);
    }

    @Override
    public boolean existsByCodeIgnoreCase(String code) {
        return repository.existsByCodeIgnoreCase(code);
    }

    @Override
    public ServiceCatalogItem create(ServiceCatalogItem item) {
        ServiceCatalogItemEntity entity = new ServiceCatalogItemEntity();
        entity.setCode(item.getCode());
        entity.setName(item.getName());
        entity.setCategory(item.getCategory().name());
        entity.setUnitPrice(item.getUnitPrice().setScale(0));
        entity.setActive(item.isActive());
        entityManager.persist(entity);
        entityManager.flush();
        return toDomain(entity);
    }

    @Override
    public ServiceCatalogItem update(ServiceCatalogItem item) {
        ServiceCatalogItemEntity entity = repository.findById(item.getCode())
                .orElseThrow(() -> new IllegalStateException("Service catalog item missing during update: " + item.getCode()));
        entity.setName(item.getName());
        entity.setUnitPrice(item.getUnitPrice().setScale(0));
        entity.setActive(item.isActive());
        return toDomain(repository.saveAndFlush(entity));
    }

    private static ServiceCatalogItem toDomain(ServiceCatalogItemEntity e) {
        BigDecimal price = e.getUnitPrice() != null ? e.getUnitPrice().setScale(0) : null;
        return ServiceCatalogItem.create(
                e.getCode(),
                e.getName(),
                ServiceCategory.valueOf(e.getCategory()),
                price,
                e.isActive()
        );
    }
}
