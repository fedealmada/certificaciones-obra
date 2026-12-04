package com.obra.certificaciones.material.repository;

import com.obra.certificaciones.material.entity.RecepcionMaterial;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RecepcionMaterialRepository extends JpaRepository<RecepcionMaterial, Long> {
    @Override
    @EntityGraph(attributePaths = {"ordenCompra", "items", "items.itemOrdenCompra"})
    Optional<RecepcionMaterial> findById(Long id);

    @Query("""
            select distinct recepcion
            from RecepcionMaterial recepcion
            left join fetch recepcion.items item
            left join fetch item.itemOrdenCompra
            where recepcion.ordenCompra.id = :ordenCompraId
            order by recepcion.fecha asc, recepcion.id asc
            """)
    List<RecepcionMaterial> findByOrdenCompraIdOrderByFechaAscIdAsc(@Param("ordenCompraId") Long ordenCompraId);

    @Query(value = """
            select recepcion.id from RecepcionMaterial recepcion
            where recepcion.ordenCompra.id = :ordenCompraId
            order by recepcion.fecha desc, recepcion.id desc
            """,
            countQuery = """
            select count(recepcion.id) from RecepcionMaterial recepcion
            where recepcion.ordenCompra.id = :ordenCompraId
            """)
    Page<Long> buscarIdsPorOrdenCompra(@Param("ordenCompraId") Long ordenCompraId, Pageable pageable);

    @EntityGraph(attributePaths = {"items", "items.itemOrdenCompra", "ordenCompra"})
    List<RecepcionMaterial> findByIdIn(List<Long> ids);

    @EntityGraph(attributePaths = {"items", "items.itemOrdenCompra", "items.itemOrdenCompra.materialCatalogo",
            "ordenCompra", "ordenCompra.proveedorEntidad"})
    @Query("select distinct recepcion from RecepcionMaterial recepcion where recepcion.ordenCompra.obra.id = :obraId order by recepcion.fecha asc, recepcion.id asc")
    List<RecepcionMaterial> findByObraIdWithDetalle(@Param("obraId") Long obraId);

    long countByOrdenCompraId(Long ordenCompraId);

    @Query("""
            select recepcion.ordenCompra.id, count(recepcion)
            from RecepcionMaterial recepcion
            where recepcion.ordenCompra.id in :ordenCompraIds
            group by recepcion.ordenCompra.id
            """)
    List<Object[]> countByOrdenCompraIds(@Param("ordenCompraIds") List<Long> ordenCompraIds);
}
