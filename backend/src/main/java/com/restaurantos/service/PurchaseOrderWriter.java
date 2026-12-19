package com.restaurantos.service;

import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.PurchaseOrderItemEntity;
import com.restaurantos.repository.PurchaseOrderItemRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PurchaseOrderWriter {

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderItemRepository purchaseOrderItemRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PurchaseOrderEntity insertPurchaseOrder(PurchaseOrderEntity po, List<PurchaseOrderItemEntity> items) {
        PurchaseOrderEntity savedPo = purchaseOrderRepository.saveAndFlush(po);
        purchaseOrderItemRepository.saveAll(items);
        purchaseOrderItemRepository.flush();
        return savedPo;
    }
}
