package com.genlogs.app.service;

import com.genlogs.app.dto.MarcaRequest;
import com.genlogs.app.dto.MarcaResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.exception.ResourceNotFoundException;
import com.genlogs.app.model.Marca;
import com.genlogs.app.model.Pais;
import com.genlogs.app.repository.MarcaRepository;
import com.genlogs.app.repository.PaisRepository;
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
 * Registrar una marca nueva desde el formulario de producto
 * (POST /api/catalogo-productos/marcas).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RegistrarMarcaTest {

    @Mock private MarcaRepository marcaRepository;
    @Mock private PaisRepository paisRepository;

    @InjectMocks private CatalogoProductoService catalogoProductoService;

    private Pais peru;

    @BeforeEach
    void preparar() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("jefe1", null, List.of()));
        peru = new Pais();
        peru.setIdPais(1);
        peru.setCodigoIso("PE");
        peru.setNombrePais("Perú");
        when(paisRepository.findById(1)).thenReturn(Optional.of(peru));
        when(marcaRepository.save(any(Marca.class))).thenAnswer(i -> {
            Marca m = i.getArgument(0);
            m.setIdMarca(77);
            return m;
        });
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private static MarcaRequest solicitud(String nombre, Integer idPais) {
        MarcaRequest r = new MarcaRequest();
        r.setNombreMarca(nombre);
        r.setIdPais(idPais);
        return r;
    }

    @Test
    @DisplayName("Registra la marca con su país y devuelve el id para seleccionarla")
    void registraMarca() {
        MarcaResponse r = catalogoProductoService.registrarMarca(solicitud("  Timken   Industrial ", 1));

        assertThat(r.getIdMarca()).isEqualTo(77);
        assertThat(r.getNombreMarca()).isEqualTo("Timken Industrial");
        assertThat(r.getPais()).isEqualTo("Perú");

        ArgumentCaptor<Marca> captor = ArgumentCaptor.forClass(Marca.class);
        verify(marcaRepository).save(captor.capture());
        assertThat(captor.getValue().getPais()).isSameAs(peru);
        assertThat(captor.getValue().getUserCreate()).isEqualTo("jefe1");
        assertThat(captor.getValue().getProcessCreate()).isEqualTo("ALTA_MARCA");
    }

    @Test
    @DisplayName("No permite repetir el nombre de una marca (sin importar mayúsculas)")
    void marcaRepetida() {
        when(marcaRepository.existsByNombreMarcaIgnoreCase("SKF")).thenReturn(true);

        assertThatThrownBy(() -> catalogoProductoService.registrarMarca(solicitud("SKF", 1)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("SKF");
        verify(marcaRepository, never()).save(any());
    }

    @Test
    @DisplayName("Si el país no existe no guarda la marca")
    void paisInexistente() {
        when(paisRepository.findById(99)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> catalogoProductoService.registrarMarca(solicitud("Nueva", 99)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(marcaRepository, never()).save(any());
    }
}
