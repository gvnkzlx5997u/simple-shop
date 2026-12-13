package com.simpleshop.goods.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.goods.entity.GoodsSpu;

/**
 * 款仓储。列表检索走 {@link JpaSpecificationExecutor}：关键字是「每个词都要命中」
 * 的变长条件，用 Specification 拼比固定 8 个占位参数更好读。
 */
public interface GoodsSpuRepository
        extends JpaRepository<GoodsSpu, String>, JpaSpecificationExecutor<GoodsSpu> {

    boolean existsByCategory_Id(String categoryId);

    @EntityGraph(attributePaths = {"category", "category.l1"})
    @Query("select g from GoodsSpu g where g.id = :id")
    Optional<GoodsSpu> findDetailById(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from GoodsSpu g where g.id = :id")
    Optional<GoodsSpu> findWithLockById(@Param("id") String id);

    /** 列表页需要类别链做展示，一次抓取避免逐行懒加载。 */
    @Override
    @EntityGraph(attributePaths = {"category", "category.l1"})
    Page<GoodsSpu> findAll(Specification<GoodsSpu> spec, Pageable pageable);
}