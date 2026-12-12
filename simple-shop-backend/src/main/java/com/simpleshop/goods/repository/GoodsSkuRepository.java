package com.simpleshop.goods.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.goods.entity.GoodsSku;

public interface GoodsSkuRepository extends JpaRepository<GoodsSku, String> {

    List<GoodsSku> findBySpu_IdOrderBySortNoAsc(String spuId);

    List<GoodsSku> findBySpu_IdInOrderBySortNoAsc(Collection<String> spuIds);

    Optional<GoodsSku> findByIdAndSpu_Id(String id, String spuId);

    boolean existsBySkuCode(String skuCode);

    /** 单件取详情：带上款与类别链，供购物车/收藏/下单快照使用。 */
    @EntityGraph(attributePaths = {"spu", "spu.category", "spu.category.l1"})
    @Query("select s from GoodsSku s where s.id = :id")
    Optional<GoodsSku> findDetailById(@Param("id") String id);

    /** 批量取详情：一次抓完款与类别链，避免列表逐行查询。 */
    @EntityGraph(attributePaths = {"spu", "spu.category", "spu.category.l1"})
    @Query("select s from GoodsSku s where s.id in :ids")
    List<GoodsSku> findDetailsByIdIn(@Param("ids") Collection<String> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from GoodsSku s where s.id = :id")
    Optional<GoodsSku> findWithLockById(@Param("id") String id);

    /** 卖家按款筛订单时，先把款展开成 SKU 集合；款下没有变体时返回空表。 */
    @Query("select s.id from GoodsSku s where s.spu.id = :spuId")
    List<String> findIdsBySpuId(@Param("spuId") String spuId);
}