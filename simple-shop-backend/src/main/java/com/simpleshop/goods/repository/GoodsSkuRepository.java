package com.simpleshop.goods.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.enums.GoodsStatus;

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

    /**
     * 智能体目录：按变体分页，只取在售款。
     *
     * <p>三条排序键缺一不可——{@code create_at} 决定新发布商品在第 1 页，后两个键把
     * 同秒发布、同款多规格的并列项定死，否则翻页会出现重复或漏行。
     *
     * <p>只 fetch 到 to-one 的款与类别链；图集与库存是集合，必须另做批量查询，
     * 否则 Hibernate 会把分页退化成内存分页。
     */
    @Query(value = """
            select s from GoodsSku s
              join fetch s.spu p
              join fetch p.category c
              join fetch c.l1
             where p.status = :status
             order by p.createAt desc, p.id asc, s.sortNo asc, s.id asc
            """,
            countQuery = "select count(s) from GoodsSku s join s.spu p where p.status = :status")
    Page<GoodsSku> findPageBySpuStatus(@Param("status") GoodsStatus status, Pageable pageable);
}
