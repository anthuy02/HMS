package com.team12.hms.web.controller;

import com.hms.domain.model.ServiceCatalogItem;
import com.team12.hms.application.port.in.ServiceCatalogUseCase;
import com.team12.hms.web.dto.SystemConfigDtos;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/service-catalog")
public class ServiceCatalogController {

    private final ServiceCatalogUseCase serviceCatalogUseCase;

    public ServiceCatalogController(ServiceCatalogUseCase serviceCatalogUseCase) {
        this.serviceCatalogUseCase = serviceCatalogUseCase;
    }

    @GetMapping
    public ResponseEntity<List<SystemConfigDtos.ServiceCatalogItemDto>> listCatalog() {
        List<SystemConfigDtos.ServiceCatalogItemDto> items = serviceCatalogUseCase.listCatalog().stream()
                .map(ServiceCatalogController::toDto)
                .toList();
        return ResponseEntity.ok(items);
    }

    @PostMapping
    public ResponseEntity<SystemConfigDtos.ServiceCatalogItemDto> createItem(
            @RequestBody SystemConfigDtos.CreateServiceCatalogRequest req) {
        ServiceCatalogItem created = serviceCatalogUseCase.createItem(
                req.code(),
                req.name(),
                req.category(),
                req.unitPrice(),
                req.active()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @PutMapping("/{code}")
    public ResponseEntity<SystemConfigDtos.ServiceCatalogItemDto> updateItem(
            @PathVariable String code,
            @RequestBody SystemConfigDtos.UpdateServiceCatalogRequest req) {
        ServiceCatalogItem updated = serviceCatalogUseCase.updateItem(
                code,
                req.name(),
                req.category(),
                req.unitPrice(),
                req.active()
        );
        return ResponseEntity.ok(toDto(updated));
    }

    private static SystemConfigDtos.ServiceCatalogItemDto toDto(ServiceCatalogItem item) {
        return new SystemConfigDtos.ServiceCatalogItemDto(
                item.getCode(),
                item.getName(),
                item.getCategory().name(),
                item.getUnitPrice(),
                item.isActive()
        );
    }
}
