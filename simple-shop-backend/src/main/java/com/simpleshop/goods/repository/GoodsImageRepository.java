package com.simpleshop.goods.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.goods.entity.GoodsImage;

public interface GoodsImageRepository extends JpaRepository<GoodsImage, String> {

    List<GoodsImage> findBySpu_IdOrderBySortNoAsc(String spuId);

    List<GoodsImage> findBySpu_IdInOrderBySortNoAsc(Collection<String> spuIds);

    @Query("select i from GoodsImage i where i.spu.id = :spuId and i.isMain = 1")
    Optional<GoodsImage> findMainBySpuId(@Param("spuId") String spuId);
}