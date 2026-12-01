package com.genlogs.app.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.genlogs.app.model.ProductoCaracteristica;
import com.genlogs.app.model.ProductoCaracteristicaId;

public interface ProductoCaracteristicaRepository extends JpaRepository<ProductoCaracteristica, ProductoCaracteristicaId> {

    List<ProductoCaracteristica> findByProducto_IdProductoAndStatus(Long idProducto, String status);

    /** Las características de varios productos en una sola consulta (catálogo web, evita N+1). */
    @Query("SELECT pc FROM ProductoCaracteristica pc JOIN FETCH pc.caracteristica "
            + "WHERE pc.producto.idProducto IN :ids AND pc.status = :status")
    List<ProductoCaracteristica> findActivasDeProductos(@Param("ids") Collection<Long> ids,
                                                       @Param("status") String status);

    Optional<ProductoCaracteristica> findByProducto_IdProductoAndCaracteristica_IdCaracteristica(
            Long idProducto, Integer idCaracteristica);
}
