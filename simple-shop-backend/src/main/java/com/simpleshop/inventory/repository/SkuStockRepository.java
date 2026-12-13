package com.simpleshop.inventory.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.inventory.entity.SkuStock;

public interface SkuStockRepository extends JpaRepository<SkuStock, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SkuStock s where s.skuId = :skuId")
    Optional<SkuStock> findWithLockBySkuId(@Param("skuId") String skuId);

    List<SkuStock> findBySkuIdIn(Collection<String> skuIds);
}