package com.restaurantos.repository;

import com.restaurantos.entity.TableEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TableRepository extends JpaRepository<TableEntity, UUID> {
    boolean existsByQrCodeToken(String qrCodeToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TableEntity t WHERE t.id IN :ids ORDER BY t.id ASC")
    List<TableEntity> findAllByIdInOrderByIdAscForUpdate(@Param("ids") Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TableEntity t WHERE t.id = :id")
    Optional<TableEntity> findByIdForUpdate(@Param("id") UUID id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE TableEntity t
        SET t.status = :newStatus, t.occupiedAt = :occupiedAt, t.updatedAt = :updatedAt
        WHERE t.id = :tableId AND UPPER(t.status) = UPPER(:expectedStatus)
        """)
    int updateStatusIfMatches(
            @Param("tableId") UUID tableId,
            @Param("expectedStatus") String expectedStatus,
            @Param("newStatus") String newStatus,
            @Param("occupiedAt") Instant occupiedAt,
            @Param("updatedAt") Instant updatedAt);
}
