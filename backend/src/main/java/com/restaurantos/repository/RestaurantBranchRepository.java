package com.restaurantos.repository;

import com.restaurantos.entity.RestaurantBranchEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RestaurantBranchRepository extends JpaRepository<RestaurantBranchEntity, UUID> {

    List<RestaurantBranchEntity> findAllByOrderByCreatedAtAsc();

    Optional<RestaurantBranchEntity> findByBranchCodeIgnoreCase(String branchCode);

    Optional<RestaurantBranchEntity> findFirstByIsActiveTrueOrderByCreatedAtAsc();
}
