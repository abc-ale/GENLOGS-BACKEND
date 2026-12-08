package com.genlogs.app.service;

import com.genlogs.app.model.Producto;
import com.genlogs.app.repository.ProductoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Los productos se muestran de menor a mayor: el más antiguo (id y código más
 * bajos, PRD-00001) primero y el más reciente al final, en Repuestos (panel
 * interno), en el buscador y en el catálogo público.
 */
@ExtendWith(MockitoExtension.class)
class OrdenProductosTest {

    @Mock private ProductoRepository productoRepository;

    @InjectMocks private ProductoService productoService;

    @Test
    @DisplayName("Repuestos: el listado paginado se ordena de menor a mayor (PRD-00001 primero)")
    @SuppressWarnings("unchecked")
    void listadoPaginadoDeMenorAMayor() {
        when(productoRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

        productoService.listarPaginado(null, null, null, null, 0, 12);

        ArgumentCaptor<Pageable> pagina = ArgumentCaptor.forClass(Pageable.class);
        verify(productoRepository).findAll(any(Specification.class), pagina.capture());
        Sort.Order orden = pagina.getValue().getSort().getOrderFor("idProducto");
        assertThat(orden).isNotNull();
        assertThat(orden.getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(pagina.getValue().getSort().getOrderFor("nombreProducto"))
                .as("ya no se ordena por nombre").isNull();
    }

    @Test
    @DisplayName("Catálogo público y buscador: las consultas terminan en ORDER BY idProducto ASC")
    void catalogoYBuscadorDeMenorAMayor() throws NoSuchMethodException {
        String catalogo = ProductoRepository.class.getMethod("findVisiblesWebConRelaciones")
                .getAnnotation(Query.class).value();
        String buscador = ProductoRepository.class.getMethod("buscarPorNombre", String.class)
                .getAnnotation(Query.class).value();

        for (String jpql : new String[] {catalogo, buscador}) {
            assertThat(jpql.replaceAll("\\s+", " ").trim()).endsWith("ORDER BY p.idProducto ASC");
        }
    }

    @Test
    @DisplayName("El orden usa el id del producto, que crece con cada producto nuevo")
    void ordenPorId() {
        assertThat(ProductoService.ORDEN_MENOR_A_MAYOR.getOrderFor("idProducto").getDirection())
                .isEqualTo(Sort.Direction.ASC);
        assertThat(Producto.class.getDeclaredFields())
                .anyMatch(f -> f.getName().equals("idProducto"));
    }
}
