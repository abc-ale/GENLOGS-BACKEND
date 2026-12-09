package com.genlogs.app.service;

import com.genlogs.app.dto.ProductoRequest;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.model.CategoriaProducto;
import com.genlogs.app.model.Producto;
import com.genlogs.app.model.UnidadMedida;
import com.genlogs.app.repository.CategoriaProductoRepository;
import com.genlogs.app.repository.DocumentoProductoRepository;
import com.genlogs.app.repository.ProductoCaracteristicaRepository;
import com.genlogs.app.repository.ProductoImagenRepository;
import com.genlogs.app.repository.ProductoRepository;
import com.genlogs.app.repository.UnidadMedidaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Código automático del producto nuevo.
 *  - Sin código, el backend asigna el siguiente: el número más alto de PRD-##### más uno.
 *  - Los códigos con otro formato no cuentan; siempre con 5 dígitos (PRD-00431).
 *  - Si se envía un código, se respeta (carga masiva, migraciones).
 *  - Al editar, un código vacío conserva el actual.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CodigoAutomaticoProductoTest {

    @Mock private ProductoRepository productoRepository;
    @Mock private CategoriaProductoRepository categoriaProductoRepository;
    @Mock private UnidadMedidaRepository unidadMedidaRepository;
    // Los usa la respuesta (características, imágenes y documentos del producto).
    @Mock private ProductoCaracteristicaRepository productoCaracteristicaRepository;
    @Mock private ProductoImagenRepository productoImagenRepository;
    @Mock private DocumentoProductoRepository documentoProductoRepository;

    @InjectMocks private ProductoService productoService;

    @BeforeEach
    void preparar() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("jefe1", null, List.of()));
        CategoriaProducto categoria = new CategoriaProducto();
        categoria.setIdCategoriaProducto(5);
        categoria.setNombreCategoria("Rodamientos");
        UnidadMedida unidad = new UnidadMedida();
        unidad.setIdUnidadMedida(1);
        unidad.setNombreUnidad("Unidad");
        unidad.setCodigoUnidad("UND");
        when(categoriaProductoRepository.findById(5)).thenReturn(Optional.of(categoria));
        when(unidadMedidaRepository.findById(1)).thenReturn(Optional.of(unidad));
        when(productoRepository.findByCodigoProducto(any())).thenReturn(Optional.empty());
        when(productoRepository.save(any(Producto.class))).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private static ProductoRequest solicitud(String codigo) {
        ProductoRequest r = new ProductoRequest();
        r.setIdCategoriaProducto(5);
        r.setIdUnidadMedida(1);
        r.setCodigoProducto(codigo);
        r.setNombreProducto("Rodamiento rígido de bolas 6205");
        r.setStock(10);
        r.setVisibleWeb(true);
        return r;
    }

    private Producto guardado() {
        ArgumentCaptor<Producto> captor = ArgumentCaptor.forClass(Producto.class);
        verify(productoRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("El siguiente código es el número más alto + 1, con 5 dígitos")
    void siguienteCodigoDespuesDelMayor() {
        when(productoRepository.findCodigosAutomaticos())
                .thenReturn(List.of("PRD-00001", "PRD-00430", "PRD-00023", "PRD-00429"));
        assertThat(productoService.siguienteCodigo()).isEqualTo("PRD-00431");
    }

    @Test
    @DisplayName("Ignora los códigos que no tienen el formato PRD-#####")
    void ignoraCodigosConOtroFormato() {
        when(productoRepository.findCodigosAutomaticos())
                .thenReturn(List.of("PRD-00007", "PRD-ESPECIAL", "PRD-12A", " PRD-00009 "));
        assertThat(productoService.siguienteCodigo()).isEqualTo("PRD-00010");
    }

    @Test
    @DisplayName("Sin productos, el primer código es PRD-00001")
    void primerCodigo() {
        when(productoRepository.findCodigosAutomaticos()).thenReturn(List.of());
        assertThat(productoService.siguienteCodigo()).isEqualTo("PRD-00001");
    }

    @Test
    @DisplayName("Al crear sin código (vacío o null), se asigna el siguiente automáticamente")
    void creaConCodigoAutomatico() {
        when(productoRepository.findCodigosAutomaticos()).thenReturn(List.of("PRD-00430"));

        productoService.registrar(solicitud("  "));
        assertThat(guardado().getCodigoProducto()).isEqualTo("PRD-00431");
    }

    @Test
    @DisplayName("Al crear con null también se asigna el código")
    void creaConCodigoNull() {
        when(productoRepository.findCodigosAutomaticos()).thenReturn(List.of("PRD-00002"));

        productoService.registrar(solicitud(null));
        assertThat(guardado().getCodigoProducto()).isEqualTo("PRD-00003");
    }

    @Test
    @DisplayName("Si se envía un código, se respeta (sin espacios alrededor)")
    void respetaCodigoEnviado() {
        productoService.registrar(solicitud(" REP-ESP-01 "));
        assertThat(guardado().getCodigoProducto()).isEqualTo("REP-ESP-01");
        verify(productoRepository, never()).findCodigosAutomaticos();
    }

    @Test
    @DisplayName("Un código enviado que ya existe sigue dando error")
    void codigoRepetido() {
        when(productoRepository.findByCodigoProducto("PRD-00001")).thenReturn(Optional.of(new Producto()));

        assertThatThrownBy(() -> productoService.registrar(solicitud("PRD-00001")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PRD-00001");
        verify(productoRepository, never()).save(any());
    }

    @Test
    @DisplayName("Al editar, un código vacío conserva el código actual")
    void editarConservaCodigo() {
        Producto existente = new Producto();
        existente.setIdProducto(449L);
        existente.setCodigoProducto("PRD-00023");
        when(productoRepository.findById(449L)).thenReturn(Optional.of(existente));

        productoService.actualizar(449L, solicitud(""));
        assertThat(guardado().getCodigoProducto()).isEqualTo("PRD-00023");
    }
}
