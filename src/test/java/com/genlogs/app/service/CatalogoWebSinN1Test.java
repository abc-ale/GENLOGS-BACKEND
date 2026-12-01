package com.genlogs.app.service;

import com.genlogs.app.dto.ProductoResponse;
import com.genlogs.app.model.CaracteristicaTecnica;
import com.genlogs.app.model.CategoriaProducto;
import com.genlogs.app.model.DocumentoProducto;
import com.genlogs.app.model.Marca;
import com.genlogs.app.model.Producto;
import com.genlogs.app.model.ProductoCaracteristica;
import com.genlogs.app.model.ProductoImagen;
import com.genlogs.app.model.TipoDocumentoProducto;
import com.genlogs.app.model.UnidadMedida;
import com.genlogs.app.repository.DocumentoProductoRepository;
import com.genlogs.app.repository.ProductoCaracteristicaRepository;
import com.genlogs.app.repository.ProductoImagenRepository;
import com.genlogs.app.repository.ProductoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Catálogo web público (/api/productos/web) sin consultas N+1.
 *
 * Antes se hacían 3 consultas por producto (características, imágenes y documentos);
 * con cientos de productos y la base en Supabase la respuesta tardaba más de 40 s.
 * Ahora son 4 consultas en total, sin importar cuántos productos haya, y la
 * respuesta tiene exactamente los mismos datos.
 */
@ExtendWith(MockitoExtension.class)
class CatalogoWebSinN1Test {

    @Mock private ProductoRepository productoRepository;
    @Mock private ProductoCaracteristicaRepository productoCaracteristicaRepository;
    @Mock private ProductoImagenRepository productoImagenRepository;
    @Mock private DocumentoProductoRepository documentoProductoRepository;

    @InjectMocks private ProductoService productoService;

    private static Producto producto(long id, String nombre, Marca marca) {
        CategoriaProducto categoria = new CategoriaProducto();
        categoria.setIdCategoriaProducto(1);
        categoria.setNombreCategoria("Transmisión");
        UnidadMedida unidad = new UnidadMedida();
        unidad.setIdUnidadMedida(1);
        unidad.setCodigoUnidad("UND");

        Producto p = new Producto();
        p.setIdProducto(id);
        p.setCodigoProducto("PRD-" + id);
        p.setNombreProducto(nombre);
        p.setCategoriaProducto(categoria);
        p.setUnidadMedida(unidad);
        p.setMarca(marca);
        p.setVisibleWeb(true);
        p.setStatus("A");
        return p;
    }

    private static ProductoCaracteristica caracteristica(Producto p, String nombre, String valor) {
        CaracteristicaTecnica c = new CaracteristicaTecnica();
        c.setIdCaracteristica(nombre.length());
        c.setNombreCaracteristica(nombre);
        ProductoCaracteristica pc = new ProductoCaracteristica();
        pc.setProducto(p);
        pc.setCaracteristica(c);
        pc.setValorCaracteristica(valor);
        return pc;
    }

    private static ProductoImagen imagen(Producto p, long id, boolean principal) {
        ProductoImagen i = new ProductoImagen();
        i.setIdProductoImagen(id);
        i.setProducto(p);
        i.setUrlImagen("https://genlogs.test/uploads/" + id + ".png");
        i.setEsPrincipal(principal);
        return i;
    }

    private static DocumentoProducto documento(Producto p, long id) {
        DocumentoProducto d = new DocumentoProducto();
        d.setIdDocumento(id);
        d.setProducto(p);
        d.setTipoDocumento(TipoDocumentoProducto.MANUAL);
        d.setNombreDocumento("Manual " + id);
        d.setUrlDocumento("https://genlogs.test/uploads/manual-" + id + ".pdf");
        return d;
    }

    @Test
    @DisplayName("El catálogo web usa 4 consultas en total y nunca una consulta por producto")
    void cuatroConsultasEnTotal() {
        Marca skf = new Marca();
        skf.setIdMarca(7);
        skf.setNombreMarca("SKF");
        Producto cadena = producto(1L, "Cadena de rodillos", skf);
        Producto faja = producto(2L, "Faja en V", null);
        Producto rodaje = producto(3L, "Rodaje", skf);

        when(productoRepository.findVisiblesWebConRelaciones()).thenReturn(List.of(cadena, faja, rodaje));
        when(productoCaracteristicaRepository.findActivasDeProductos(any(), any())).thenReturn(List.of(
                caracteristica(cadena, "Material", "Acero"),
                caracteristica(cadena, "Paso", "35 mm"),
                caracteristica(rodaje, "Diámetro", "40 mm")));
        when(productoImagenRepository.findByProducto_IdProductoInAndStatus(any(), any())).thenReturn(List.of(
                imagen(cadena, 10L, false), imagen(cadena, 11L, true), imagen(faja, 12L, true)));
        when(documentoProductoRepository.findByProducto_IdProductoInAndStatus(any(), any())).thenReturn(List.of(
                documento(rodaje, 20L)));

        List<ProductoResponse> respuesta = productoService.listarVisiblesWeb();

        // Cada producto recibe solo lo suyo, igual que antes.
        assertThat(respuesta).extracting(ProductoResponse::getNombreProducto)
                .containsExactly("Cadena de rodillos", "Faja en V", "Rodaje");
        ProductoResponse r1 = respuesta.get(0);
        assertThat(r1.getCaracteristicas()).extracting(ProductoResponse.CaracteristicaValorResponse::getValor)
                .containsExactly("Acero", "35 mm");
        assertThat(r1.getImagenes()).hasSize(2);
        assertThat(r1.getImagenPrincipal()).endsWith("/11.png");
        assertThat(r1.getDocumentos()).isEmpty();
        assertThat(r1.getMarcaNombre()).isEqualTo("SKF");

        ProductoResponse r2 = respuesta.get(1);
        assertThat(r2.getCaracteristicas()).isEmpty();
        assertThat(r2.getImagenPrincipal()).endsWith("/12.png");
        assertThat(r2.getMarcaNombre()).isNull();

        ProductoResponse r3 = respuesta.get(2);
        assertThat(r3.getDocumentos()).extracting(ProductoResponse.DocumentoResponse::getNombreDocumento)
                .containsExactly("Manual 20");
        assertThat(r3.getImagenes()).isEmpty();

        // Una consulta por tipo de dato, no una por producto.
        verify(productoCaracteristicaRepository, times(1)).findActivasDeProductos(any(), any());
        verify(productoImagenRepository, times(1)).findByProducto_IdProductoInAndStatus(any(), any());
        verify(documentoProductoRepository, times(1)).findByProducto_IdProductoInAndStatus(any(), any());
        verify(productoCaracteristicaRepository, never()).findByProducto_IdProductoAndStatus(anyLong(), anyString());
        verify(productoImagenRepository, never()).findByProducto_IdProductoAndStatus(anyLong(), anyString());
        verify(documentoProductoRepository, never()).findByProducto_IdProductoAndStatus(anyLong(), anyString());
    }

    @Test
    @DisplayName("Sin productos visibles no se hacen más consultas")
    void sinProductos() {
        when(productoRepository.findVisiblesWebConRelaciones()).thenReturn(List.of());

        assertThat(productoService.listarVisiblesWeb()).isEmpty();

        verify(productoCaracteristicaRepository, never()).findActivasDeProductos(any(), any());
        verify(productoImagenRepository, never()).findByProducto_IdProductoInAndStatus(any(), any());
        verify(documentoProductoRepository, never()).findByProducto_IdProductoInAndStatus(any(), any());
    }
}
