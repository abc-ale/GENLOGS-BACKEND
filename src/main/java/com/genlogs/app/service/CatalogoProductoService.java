package com.genlogs.app.service;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.genlogs.app.dto.CaracteristicaTecnicaResponse;
import com.genlogs.app.dto.CategoriaProductoResponse;
import com.genlogs.app.dto.MarcaRequest;
import com.genlogs.app.dto.MarcaResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.exception.ResourceNotFoundException;
import com.genlogs.app.model.Marca;
import com.genlogs.app.model.Pais;
import com.genlogs.app.repository.CaracteristicaTecnicaRepository;
import com.genlogs.app.repository.CategoriaProductoRepository;
import com.genlogs.app.repository.MarcaRepository;
import com.genlogs.app.repository.PaisRepository;

import lombok.RequiredArgsConstructor;

/**
 * Consulta de los catálogos que alimentan los combos del formulario de
 * producto (categorías, marcas y características técnicas). Devuelve DTOs
 * para no exponer las entidades JPA (relaciones LAZY y campos de auditoría).
 */
@Service
@RequiredArgsConstructor
public class CatalogoProductoService {

    private final CategoriaProductoRepository categoriaProductoRepository;
    private final MarcaRepository marcaRepository;
    private final CaracteristicaTecnicaRepository caracteristicaTecnicaRepository;
    private final PaisRepository paisRepository;

    /**
     * Registra una marca nueva desde el formulario de producto (CU-09). El nombre
     * no se puede repetir (sin importar mayúsculas) y el país debe existir.
     */
    @Transactional
    public MarcaResponse registrarMarca(MarcaRequest request) {
        String nombre = request.getNombreMarca().trim().replaceAll("\\s+", " ");
        if (marcaRepository.existsByNombreMarcaIgnoreCase(nombre)) {
            throw new BusinessException("Ya existe la marca " + nombre);
        }
        Pais pais = paisRepository.findById(request.getIdPais())
                .orElseThrow(() -> new ResourceNotFoundException("País no existe"));
        String sitioWeb = request.getSitioWeb() == null || request.getSitioWeb().isBlank()
                ? null : request.getSitioWeb().trim();

        Marca marca = Marca.builder().pais(pais).nombreMarca(nombre).sitioWeb(sitioWeb).build();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        marca.setUserCreate(auth != null ? auth.getName() : "sistema");
        marca.setProcessCreate("ALTA_MARCA");
        marca = marcaRepository.save(marca);

        return MarcaResponse.builder()
                .idMarca(marca.getIdMarca())
                .nombreMarca(marca.getNombreMarca())
                .pais(pais.getNombrePais())
                .sitioWeb(marca.getSitioWeb())
                .build();
    }

    @Transactional(readOnly = true)
    public List<CategoriaProductoResponse> listarCategorias() {
        return categoriaProductoRepository.findByStatus("A").stream()
                .map(c -> CategoriaProductoResponse.builder()
                        .idCategoriaProducto(c.getIdCategoriaProducto())
                        .idCategoriaPadre(c.getCategoriaPadre() != null
                                ? c.getCategoriaPadre().getIdCategoriaProducto() : null)
                        .nombreCategoria(c.getNombreCategoria())
                        .slugWeb(c.getSlugWeb())
                        .nivel(c.getNivel())
                        .build())
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<MarcaResponse> listarMarcas() {
        return marcaRepository.findByStatus("A").stream()
                .map(m -> MarcaResponse.builder()
                        .idMarca(m.getIdMarca())
                        .nombreMarca(m.getNombreMarca())
                        .pais(m.getPais().getNombrePais())
                        .sitioWeb(m.getSitioWeb())
                        .build())
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<CaracteristicaTecnicaResponse> listarCaracteristicas() {
        return caracteristicaTecnicaRepository.findByStatus("A").stream()
                .map(c -> CaracteristicaTecnicaResponse.builder()
                        .idCaracteristica(c.getIdCaracteristica())
                        .nombreCaracteristica(c.getNombreCaracteristica())
                        .unidadCaracteristica(c.getUnidadCaracteristica())
                        .build())
                .collect(Collectors.toList());
    }
}
