package com.genlogs.app.service;

import com.genlogs.app.dto.CotizacionDetalleRequest;
import com.genlogs.app.dto.CotizacionRequest;
import com.genlogs.app.dto.CotizacionResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.model.Cliente;
import com.genlogs.app.model.CondicionPago;
import com.genlogs.app.model.ContactoTercero;
import com.genlogs.app.model.Cotizacion;
import com.genlogs.app.model.CotizacionDetalle;
import com.genlogs.app.model.EstadoCotizacion;
import com.genlogs.app.model.Moneda;
import com.genlogs.app.model.Producto;
import com.genlogs.app.model.SeguimientoCotizacion;
import com.genlogs.app.model.Tercero;
import com.genlogs.app.model.UnidadMedida;
import com.genlogs.app.model.Usuario;
import com.genlogs.app.repository.ClienteRepository;
import com.genlogs.app.repository.CondicionPagoRepository;
import com.genlogs.app.repository.ContactoTerceroRepository;
import com.genlogs.app.repository.CotizacionDetalleRepository;
import com.genlogs.app.repository.CotizacionRepository;
import com.genlogs.app.repository.MonedaRepository;
import com.genlogs.app.repository.ProductoRepository;
import com.genlogs.app.repository.SeguimientoCotizacionRepository;
import com.genlogs.app.repository.UnidadMedidaRepository;
import com.genlogs.app.repository.UsuarioRepository;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Editar una cotización (PUT /api/cotizaciones/{id}).
 *  - Solo en Borrador: una cotización enviada, aprobada, etc. no se puede editar.
 *  - Se cambian cliente, contacto, moneda, condición, observaciones y líneas; las
 *    líneas anteriores se reemplazan por las nuevas.
 *  - La fecha, la validez y la tasa de IGV/IPM se conservan.
 *  - Queda el registro "Cotización editada" en el seguimiento.
 *  - Si algo es inválido (línea mal armada, contacto de otro cliente), no se toca nada.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EditarCotizacionTest {

    @Mock private CotizacionRepository cotizacionRepository;
    @Mock private CotizacionDetalleRepository cotizacionDetalleRepository;
    @Mock private SeguimientoCotizacionRepository seguimientoCotizacionRepository;
    @Mock private ClienteRepository clienteRepository;
    @Mock private ContactoTerceroRepository contactoTerceroRepository;
    @Mock private UsuarioRepository usuarioRepository;
    @Mock private MonedaRepository monedaRepository;
    @Mock private CondicionPagoRepository condicionPagoRepository;
    @Mock private ProductoRepository productoRepository;
    @Mock private UnidadMedidaRepository unidadMedidaRepository;

    @InjectMocks private CotizacionService cotizacionService;

    private static final LocalDate FECHA = LocalDate.of(2026, 11, 20);

    private Cotizacion cotizacion;
    private Cliente clienteNuevo;
    private Moneda usd;

    private static EstadoCotizacion estado(String codigo, String nombre) {
        EstadoCotizacion e = new EstadoCotizacion();
        e.setCodigoEstado(codigo);
        e.setNombreEstado(nombre);
        e.setEsFinal(false);
        return e;
    }

    private static Cliente cliente(long idCliente, long idTercero, String razonSocial) {
        Tercero t = new Tercero();
        t.setIdTercero(idTercero);
        t.setRazonSocial(razonSocial);
        Cliente c = new Cliente();
        c.setIdCliente(idCliente);
        c.setTercero(t);
        return c;
    }

    private static Moneda moneda(int id, String codigo, String simbolo) {
        Moneda m = new Moneda();
        m.setIdMoneda(id);
        m.setCodigoMoneda(codigo);
        m.setSimbolo(simbolo);
        return m;
    }

    private static CondicionPago condicion(int id, String nombre) {
        CondicionPago c = new CondicionPago();
        c.setIdCondicionPago(id);
        c.setNombreCondicion(nombre);
        return c;
    }

    private static CotizacionDetalleRequest linea(Long idProducto, Long idServicio, String cantidad, String precio) {
        CotizacionDetalleRequest l = new CotizacionDetalleRequest();
        l.setIdProducto(idProducto);
        l.setIdServicio(idServicio);
        l.setIdUnidadMedida(1);
        l.setCantidad(new BigDecimal(cantidad));
        l.setPrecioUnitario(new BigDecimal(precio));
        return l;
    }

    private static CotizacionRequest solicitud(Long idContacto, List<CotizacionDetalleRequest> lineas) {
        CotizacionRequest r = new CotizacionRequest();
        r.setIdCliente(20L);
        r.setIdContacto(idContacto);
        r.setIdMoneda(2);
        r.setIdCondicionPago(3);
        r.setObservaciones("Precios actualizados");
        r.setLineas(lineas);
        return r;
    }

    @BeforeEach
    void preparar() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("asesor1", null, List.of()));
        Usuario asesor = new Usuario();
        asesor.setNombreUsuario("asesor1");
        when(usuarioRepository.findByNombreUsuario("asesor1")).thenReturn(Optional.of(asesor));

        cotizacion = new Cotizacion();
        cotizacion.setIdCotizacion(7L);
        cotizacion.setCliente(cliente(10L, 100L, "Cliente Anterior S.A.C."));
        cotizacion.setEstadoCotizacion(estado("BORRADOR", "Borrador"));
        cotizacion.setMoneda(moneda(1, "PEN", "S/"));
        cotizacion.setCondicionPago(condicion(1, "Contado"));
        cotizacion.setFechaCotizacion(FECHA);
        cotizacion.setFechaValidez(FECHA.plusDays(15));
        cotizacion.setPorcentajeIgv(new BigDecimal("15.50"));
        cotizacion.setPorcentajeIpm(new BigDecimal("2.50"));
        when(cotizacionRepository.findById(7L)).thenReturn(Optional.of(cotizacion));
        when(cotizacionRepository.save(any(Cotizacion.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cotizacionRepository.findTotalesByCotizacion(7L)).thenReturn(Optional.empty());

        clienteNuevo = cliente(20L, 200L, "Minera Nueva S.A.");
        usd = moneda(2, "USD", "$");
        when(clienteRepository.findById(20L)).thenReturn(Optional.of(clienteNuevo));
        when(monedaRepository.findById(2)).thenReturn(Optional.of(usd));
        when(condicionPagoRepository.findById(3)).thenReturn(Optional.of(condicion(3, "Crédito 30 días")));
        UnidadMedida und = new UnidadMedida();
        und.setIdUnidadMedida(1);
        when(unidadMedidaRepository.findById(1)).thenReturn(Optional.of(und));
        Producto producto = new Producto();
        producto.setIdProducto(5L);
        when(productoRepository.findById(5L)).thenReturn(Optional.of(producto));

        when(cotizacionDetalleRepository.findByCotizacion(7L))
                .thenReturn(List.of(new CotizacionDetalle(), new CotizacionDetalle()));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("La respuesta trae los ids que la pantalla de edición necesita (cliente, moneda, condición)")
    void respuestaConIds() {
        CotizacionResponse respuesta = cotizacionService.buscarPorId(7L);

        assertThat(respuesta.getIdCliente()).isEqualTo(10L);
        assertThat(respuesta.getIdMoneda()).isEqualTo(1);
        assertThat(respuesta.getIdCondicionPago()).isEqualTo(1);
        assertThat(respuesta.getIdContacto()).isNull();
        assertThat(respuesta.getIdSectorEconomico()).isNull();
    }

    @Test
    @DisplayName("Cada línea trae el id de su unidad de medida")
    void lineasConUnidad() {
        UnidadMedida und = new UnidadMedida();
        und.setIdUnidadMedida(4);
        und.setNombreUnidad("Unidad");
        CotizacionDetalle linea = new CotizacionDetalle();
        linea.setUnidadMedida(und);
        linea.setCantidad(BigDecimal.ONE);
        when(cotizacionDetalleRepository.findByCotizacion(7L)).thenReturn(List.of(linea));

        assertThat(cotizacionService.listarLineas(7L))
                .singleElement()
                .satisfies(l -> {
                    assertThat(l.getIdUnidadMedida()).isEqualTo(4);
                    assertThat(l.getUnidadMedida()).isEqualTo("Unidad");
                });
    }

    @Test
    @DisplayName("En Borrador se edita: cambian cliente, moneda, condición, observaciones y líneas")
    @SuppressWarnings("unchecked")
    void editaEnBorrador() {
        CotizacionResponse respuesta = cotizacionService.editar(7L, solicitud(null, List.of(
                linea(5L, null, "2", "150.00"), linea(5L, null, "1", "80.00"))));

        assertThat(respuesta.getClienteRazonSocial()).isEqualTo("Minera Nueva S.A.");
        assertThat(respuesta.getIdCliente()).isEqualTo(20L);
        assertThat(respuesta.getIdMoneda()).isEqualTo(2);
        assertThat(respuesta.getIdCondicionPago()).isEqualTo(3);
        assertThat(cotizacion.getCliente()).isSameAs(clienteNuevo);
        assertThat(cotizacion.getMoneda()).isSameAs(usd);
        assertThat(cotizacion.getCondicionPago().getNombreCondicion()).isEqualTo("Crédito 30 días");
        assertThat(cotizacion.getObservaciones()).isEqualTo("Precios actualizados");
        assertThat(cotizacion.getProcessUpdate()).isEqualTo("EDICION_COTIZACION");
        assertThat(cotizacion.getUserUpdate()).isEqualTo("asesor1");

        // Las 2 líneas anteriores se borran y se guardan las 2 nuevas.
        ArgumentCaptor<Iterable<CotizacionDetalle>> borradas = ArgumentCaptor.forClass(Iterable.class);
        verify(cotizacionDetalleRepository).deleteAll(borradas.capture());
        assertThat(borradas.getValue()).hasSize(2);
        ArgumentCaptor<Iterable<CotizacionDetalle>> nuevas = ArgumentCaptor.forClass(Iterable.class);
        verify(cotizacionDetalleRepository).saveAll(nuevas.capture());
        assertThat(nuevas.getValue()).hasSize(2)
                .allSatisfy(l -> assertThat(l.getCotizacion()).isSameAs(cotizacion));
    }

    @Test
    @DisplayName("Se conservan la fecha, la validez y la tasa de IGV/IPM con que se creó")
    void conservaFechaValidezYTasa() {
        cotizacionService.editar(7L, solicitud(null, List.of(linea(5L, null, "1", "10.00"))));

        assertThat(cotizacion.getFechaCotizacion()).isEqualTo(FECHA);
        assertThat(cotizacion.getFechaValidez()).isEqualTo(FECHA.plusDays(15));
        assertThat(cotizacion.getPorcentajeIgv()).isEqualByComparingTo("15.50");
        assertThat(cotizacion.getPorcentajeIpm()).isEqualByComparingTo("2.50");
        assertThat(cotizacion.getEstadoCotizacion().getCodigoEstado()).isEqualTo("BORRADOR");
    }

    @Test
    @DisplayName("Queda el registro \"Cotización editada\" en el seguimiento")
    void registraSeguimiento() {
        cotizacionService.editar(7L, solicitud(null, List.of(linea(5L, null, "1", "10.00"))));

        ArgumentCaptor<SeguimientoCotizacion> seguimiento = ArgumentCaptor.forClass(SeguimientoCotizacion.class);
        verify(seguimientoCotizacionRepository).save(seguimiento.capture());
        assertThat(seguimiento.getValue().getComentario()).isEqualTo("Cotización editada");
        assertThat(seguimiento.getValue().getUsuario().getNombreUsuario()).isEqualTo("asesor1");
    }

    @Test
    @DisplayName("Una cotización que ya no está en Borrador no se puede editar (y no se toca nada)")
    void soloEnBorrador() {
        for (String[] e : new String[][] {{"ENVIADA", "Enviada"}, {"EN_NEGOCIACION", "En negociación"},
                {"APROBADA", "Aprobada"}, {"ANULADA", "Anulada"}}) {
            cotizacion.setEstadoCotizacion(estado(e[0], e[1]));

            assertThatThrownBy(() -> cotizacionService.editar(7L,
                    solicitud(null, List.of(linea(5L, null, "1", "10.00")))))
                    .as(e[0])
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Solo se puede editar una cotización en Borrador")
                    .hasMessageContaining(e[1]);
        }
        verify(cotizacionRepository, never()).save(any());
        verify(cotizacionDetalleRepository, never()).deleteAll(anyIterable());
    }

    @Test
    @DisplayName("Un contacto de otro cliente se rechaza")
    void contactoDeOtroCliente() {
        Tercero otro = new Tercero();
        otro.setIdTercero(999L);
        ContactoTercero contacto = new ContactoTercero();
        contacto.setTercero(otro);
        when(contactoTerceroRepository.findById(30L)).thenReturn(Optional.of(contacto));

        assertThatThrownBy(() -> cotizacionService.editar(7L,
                solicitud(30L, List.of(linea(5L, null, "1", "10.00")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("El contacto no pertenece a este cliente");
        verify(cotizacionDetalleRepository, never()).deleteAll(anyIterable());
    }

    @Test
    @DisplayName("Si una línea es inválida, no se borran las líneas anteriores ni se guarda nada")
    void lineaInvalidaNoTocaNada() {
        assertThatThrownBy(() -> cotizacionService.editar(7L, solicitud(null, List.of(
                linea(5L, null, "1", "10.00"),
                linea(5L, 6L, "1", "10.00")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("producto O servicio");

        verify(cotizacionRepository, never()).save(any());
        verify(cotizacionDetalleRepository, never()).deleteAll(anyIterable());
        verify(cotizacionDetalleRepository, never()).saveAll(anyIterable());
        assertThat(cotizacion.getCliente().getTercero().getRazonSocial()).isEqualTo("Cliente Anterior S.A.C.");
    }
}
