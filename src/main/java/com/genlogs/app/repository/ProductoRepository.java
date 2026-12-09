package com.genlogs.app.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import com.genlogs.app.model.Producto;

public interface ProductoRepository extends JpaRepository<Producto, Long>, JpaSpecificationExecutor<Producto> {

    Optional<Producto> findByCodigoProducto(String codigoProducto);

    /** Códigos con el formato automático (PRD-…), para calcular el siguiente. */
    @Query("SELECT p.codigoProducto FROM Producto p WHERE p.codigoProducto LIKE 'PRD-%'")
    List<String> findCodigosAutomaticos();

    List<Producto> findByStatusAndVisibleWeb(String status, Boolean visibleWeb);

    /**
     * Catálogo web: los productos visibles junto con su categoría, marca y unidad en
     * una sola consulta (antes cada producto disparaba consultas aparte), por código
     * de menor a mayor (PRD-00001 primero).
     */
    @Query("SELECT p FROM Producto p JOIN FETCH p.categoriaProducto LEFT JOIN FETCH p.marca "
            + "JOIN FETCH p.unidadMedida WHERE p.status = 'A' AND p.visibleWeb = true "
            + "ORDER BY p.codigoProducto ASC, p.idProducto ASC")
    List<Producto> findVisiblesWebConRelaciones();

    List<Producto> findByCategoriaProducto_IdCategoriaProductoAndStatus(Integer idCategoriaProducto, String status);

    @Query("""
           SELECT p FROM Producto p
           WHERE p.status = 'A'
             AND LOWER(p.nombreProducto) LIKE LOWER(CONCAT('%', :texto, '%'))
           ORDER BY p.codigoProducto ASC, p.idProducto ASC
           """)
    List<Producto> buscarPorNombre(String texto);
}