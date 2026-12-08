package com.genlogs.app.service;

import com.genlogs.app.model.Producto;
import com.genlogs.app.repository.ProductoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Orden de los productos.
 *  - Por defecto, por código de menor a mayor (PRD-00001, PRD-00002…), en Repuestos,
 *    el buscador y el catálogo público. Se ordena por el código y no por el id interno,
 *    porque el id no sigue el orden de los códigos (PRD-00023 tiene el id 449).
 *  - En Repuestos, el selector "Ordenar por" puede pedir: codigo-asc (menor a mayor),
 *    codigo-desc (mayor a menor), nombre-asc (A-Z) o stock-desc (más stock primero).
 */
@ExtendWith(MockitoExtension.class)
class OrdenProductosTest {

    @Mock private ProductoRepository productoRepository;

    @InjectMocks private ProductoService productoService;

    @SuppressWarnings("unchecked")
    private Sort ordenUsado(String orden) {
        when(productoRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        if (orden == null) {
            productoService.listarPaginado(null, null, null, null, 0, 12);
        } else {
            productoService.listarPaginado(null, null, null, null, 0, 12, orden);
        }
        ArgumentCaptor<Pageable> pagina = ArgumentCaptor.forClass(Pageable.class);
        verify(productoRepository).findAll(any(Specification.class), pagina.capture());
        return pagina.getValue().getSort();
    }

    @Test
    @DisplayName("Repuestos: sin elegir orden, los productos van de menor a mayor (PRD-00001 primero)")
    void porDefectoDeMenorAMayor() {
        assertThat(ordenUsado(null).toString()).isEqualTo("codigoProducto: ASC,idProducto: ASC");
    }

    @ParameterizedTest(name = "orden={0} → {1}")
    @CsvSource(delimiter = '|', textBlock = """
            codigo-asc  | codigoProducto: ASC,idProducto: ASC
            codigo-desc | codigoProducto: DESC,idProducto: DESC
            nombre-asc  | nombreProducto: ASC,codigoProducto: ASC
            stock-desc  | stock: DESC,codigoProducto: ASC
            STOCK-DESC  | stock: DESC,codigoProducto: ASC
            desconocido | codigoProducto: ASC,idProducto: ASC
            ''          | codigoProducto: ASC,idProducto: ASC
            """)
    @DisplayName("Repuestos: cada opción del selector \"Ordenar por\" usa su orden")
    void opcionesDelSelector(String orden, String esperado) {
        assertThat(ordenUsado(orden).toString()).isEqualTo(esperado);
    }

    @Test
    @DisplayName("Catálogo público y buscador: las consultas ordenan por código de menor a mayor")
    void catalogoYBuscadorDeMenorAMayor() throws NoSuchMethodException {
        String catalogo = ProductoRepository.class.getMethod("findVisiblesWebConRelaciones")
                .getAnnotation(Query.class).value();
        String buscador = ProductoRepository.class.getMethod("buscarPorNombre", String.class)
                .getAnnotation(Query.class).value();

        for (String jpql : new String[] {catalogo, buscador}) {
            assertThat(jpql.replaceAll("\\s+", " ").trim()).endsWith("ORDER BY p.codigoProducto ASC, p.idProducto ASC");
        }
    }

    @Test
    @DisplayName("Con códigos con ceros a la izquierda, el orden de texto es el mismo que el numérico")
    void codigosConCerosSeOrdenanBien() {
        java.util.List<String> codigos = new java.util.ArrayList<>(
                java.util.List.of("PRD-00023", "PRD-00009", "PRD-00448", "PRD-00001", "PRD-00100"));
        java.util.Collections.sort(codigos);
        assertThat(codigos).containsExactly("PRD-00001", "PRD-00009", "PRD-00023", "PRD-00100", "PRD-00448");
    }

    @Test
    @DisplayName("Los campos usados para ordenar existen en la entidad Producto")
    void camposDeOrdenExisten() {
        assertThat(Producto.class.getDeclaredFields())
                .extracting(java.lang.reflect.Field::getName)
                .contains("idProducto", "codigoProducto", "nombreProducto", "stock");
    }
}
