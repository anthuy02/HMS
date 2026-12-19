package com.team12.hms.application.port.in;

import com.hms.domain.model.ServiceCatalogItem;

import java.math.BigDecimal;
import java.util.List;

public interface ServiceCatalogUseCase {
    List<ServiceCatalogItem> listCatalog();
    ServiceCatalogItem createItem(String code, String name, String category, BigDecimal unitPrice, Boolean active);
    ServiceCatalogItem updateItem(String code, String name, String category, BigDecimal unitPrice, Boolean active);
}
