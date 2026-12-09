package com.genlogs.app.service;

import com.genlogs.app.dto.ProveedorRequest;
import com.genlogs.app.dto.ProveedorResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.exception.ResourceNotFoundException;
import com.genlogs.app.model.Distrito;
import com.genlogs.app.model.Proveedor;
import com.genlogs.app.model.Tercero;
import com.genlogs.app.model.TipoDocumento;
import com.genlogs.app.repository.DistritoRepository;
import com.genlogs.app.repository.ProveedorRepository;
import com.genlogs.app.repository.TerceroRepository;
import com.genlogs.app.repository.TipoDocumentoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
 * Editar un proveedor (PUT /api/proveedores/{id}).
 *  - Se cambian razón social, distrito, dirección, teléfono y correo (en el tercero).
 *  - El tipo y número de documento no se pueden cambiar (igual que en clientes).
 *  - Queda registrado quién y cuándo lo editó.
 *  - Si el proveedor o el distrito no existen, no se guarda nada.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EditarProveedorTest {

    @Mock private ProveedorRepository proveedorRepository;
    @Mock private TerceroRepository terceroRepository;
    @Mock private TipoDocumentoRepository tipoDocumentoRepository;
    @Mock private DistritoRepository distritoRepository;

    @InjectMocks private ProveedorService proveedorService;

    private Proveedor proveedor;
    private Tercero tercero;
    private Distrito distritoNuevo;

    private static Distrito distrito(int id, String nombre) {
        Distrito d = new Distrito();
        d.setIdDistrito(id);
        d.setNombreDistrito(nombre);
        return d;
    }

    private static ProveedorRequest solicitud(int idTipoDocumento, String numeroDocumento) {
        ProveedorRequest r = new ProveedorRequest();
        r.setIdTipoDocumento(idTipoDocumento);
        r.setNumeroDocumento(numeroDocumento);
        r.setRazonSocial("Repuestos del Sur SAC");
        r.setIdDistrito(7);
        r.setDireccion("Jr. Los Andes 456");
        r.setTelefono("987654321");
        r.setCorreo("ventas@repuestosdelsur.pe");
        return r;
    }

    @BeforeEach
    void preparar() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("jefe1", null, List.of()));

        TipoDocumento ruc = new TipoDocumento();
        ruc.setIdTipoDocumento(1);
        ruc.setCodigoTipo("RUC");

        tercero = new Tercero();
        tercero.setIdTercero(30L);
        tercero.setTipoDocumento(ruc);
        tercero.setNumeroDocumento("20555666777");
        tercero.setRazonSocial("Repuestos del Sur SRL");
        tercero.setDistrito(distrito(3, "Cercado"));
        tercero.setDireccion("Av. Antigua 1");
        tercero.setTelefono("111");
        tercero.setCorreo("antiguo@sur.pe");

        proveedor = new Proveedor();
        proveedor.setIdProveedor(12L);
        proveedor.setTercero(tercero);
        proveedor.setSituacion("ACTIVO");

        distritoNuevo = distrito(7, "Yanahuara");

        when(proveedorRepository.findById(12L)).thenReturn(Optional.of(proveedor));
        when(distritoRepository.findById(7)).thenReturn(Optional.of(distritoNuevo));
        when(terceroRepository.save(any(Tercero.class))).thenAnswer(i -> i.getArgument(0));
        when(proveedorRepository.save(any(Proveedor.class))).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Actualiza razón social, distrito, dirección, teléfono y correo, y registra quién lo editó")
    void actualizaLosDatosDelProveedor() {
        ProveedorResponse r = proveedorService.actualizar(12L, solicitud(1, "20555666777"));

        assertThat(r.getIdProveedor()).isEqualTo(12L);
        assertThat(r.getRazonSocial()).isEqualTo("Repuestos del Sur SAC");
        assertThat(r.getIdDistrito()).isEqualTo(7);
        assertThat(r.getDireccion()).isEqualTo("Jr. Los Andes 456");
        assertThat(r.getTelefono()).isEqualTo("987654321");
        assertThat(r.getCorreo()).isEqualTo("ventas@repuestosdelsur.pe");
        assertThat(r.getNumeroDocumento()).isEqualTo("20555666777");

        assertThat(tercero.getDistrito()).isSameAs(distritoNuevo);
        assertThat(tercero.getUserUpdate()).isEqualTo("jefe1");
        assertThat(tercero.getProcessUpdate()).isEqualTo("EDICION_PROVEEDOR");
        assertThat(proveedor.getUserUpdate()).isEqualTo("jefe1");
        assertThat(proveedor.getDateUpdate()).isNotNull();
        verify(terceroRepository).save(tercero);
        verify(proveedorRepository).save(proveedor);
    }

    @Test
    @DisplayName("No permite cambiar el número de documento")
    void noCambiaElNumeroDeDocumento() {
        assertThatThrownBy(() -> proveedorService.actualizar(12L, solicitud(1, "20999888777")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("documento");

        assertThat(tercero.getRazonSocial()).isEqualTo("Repuestos del Sur SRL");
        verify(terceroRepository, never()).save(any());
        verify(proveedorRepository, never()).save(any());
    }

    @Test
    @DisplayName("No permite cambiar el tipo de documento")
    void noCambiaElTipoDeDocumento() {
        assertThatThrownBy(() -> proveedorService.actualizar(12L, solicitud(2, "20555666777")))
                .isInstanceOf(BusinessException.class);

        verify(terceroRepository, never()).save(any());
    }

    @Test
    @DisplayName("Si el proveedor no existe responde 'no encontrado' y no guarda nada")
    void proveedorInexistente() {
        when(proveedorRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> proveedorService.actualizar(99L, solicitud(1, "20555666777")))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(terceroRepository, never()).save(any());
        verify(proveedorRepository, never()).save(any());
    }

    @Test
    @DisplayName("Si el distrito no existe no guarda nada")
    void distritoInexistente() {
        when(distritoRepository.findById(7)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> proveedorService.actualizar(12L, solicitud(1, "20555666777")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(tercero.getRazonSocial()).isEqualTo("Repuestos del Sur SRL");
        verify(terceroRepository, never()).save(any());
    }
}
