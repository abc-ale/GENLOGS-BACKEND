package com.genlogs.app.controller;

import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.genlogs.app.dto.AdjuntoCotizacionResponse;
import com.genlogs.app.dto.CambiarEstadoCotizacionRequest;
import com.genlogs.app.dto.CotizacionDetalleResponse;
import com.genlogs.app.dto.CotizacionRequest;
import com.genlogs.app.dto.CotizacionResponse;
import com.genlogs.app.dto.EnviarCotizacionRequest;
import com.genlogs.app.dto.EnvioCotizacionResponse;
import com.genlogs.app.dto.PaginaResponse;
import com.genlogs.app.dto.SeguimientoCotizacionResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.service.CotizacionDocumentoService;
import com.genlogs.app.service.CotizacionService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/cotizaciones")
@RequiredArgsConstructor
public class CotizacionController {

    private final CotizacionService cotizacionService;
    private final CotizacionDocumentoService cotizacionDocumentoService;

    /**
     * Listado paginado con filtros, consumido por CotizacionesListPage.tsx
     * (cotizacionesApi.listarCotizaciones). Los nombres de parámetros
     * (estadoCotizacion, clienteId, moneda, page, size, sortBy, sortDir)
     * coinciden con CotizacionesFilterParams del frontend.
     */
    @GetMapping
    public ResponseEntity<PaginaResponse<CotizacionResponse>> listar(
            @RequestParam(required = false) String estadoCotizacion,
            @RequestParam(required = false) Long clienteId,
            @RequestParam(required = false) String moneda,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "fechaCotizacion") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {
        // Se validan antes de consultar: un valor inválido responde 400 y no llega a la base.
        Sort.Direction direccion = Sort.Direction.fromOptionalString(sortDir)
                .orElseThrow(() -> new BusinessException("El orden debe ser ASC o DESC."));
        if (!sortBy.matches("[A-Za-z][A-Za-z0-9]*(\\.[A-Za-z][A-Za-z0-9]*)*")) {
            throw new BusinessException("El campo de ordenamiento no es válido.");
        }
        Sort sort = Sort.by(direccion, sortBy);
        Pageable pageable = PageRequest.of(page, size, sort);
        return ResponseEntity.ok(cotizacionService.listar(estadoCotizacion, clienteId, moneda, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CotizacionResponse> buscarPorId(@PathVariable Long id) {
        return ResponseEntity.ok(cotizacionService.buscarPorId(id));
    }

    @GetMapping("/codigo/{codigo}")
    public ResponseEntity<CotizacionResponse> buscarPorCodigo(@PathVariable String codigo) {
        return ResponseEntity.ok(cotizacionService.buscarPorCodigo(codigo));
    }

    @GetMapping("/cliente/{idCliente}")
    public ResponseEntity<List<CotizacionResponse>> listarPorCliente(@PathVariable Long idCliente) {
        return ResponseEntity.ok(cotizacionService.listarPorCliente(idCliente));
    }

    @GetMapping("/{id}/lineas")
    public ResponseEntity<List<CotizacionDetalleResponse>> listarLineas(@PathVariable Long id) {
        return ResponseEntity.ok(cotizacionService.listarLineas(id));
    }

    @GetMapping("/{id}/seguimiento")
    public ResponseEntity<List<SeguimientoCotizacionResponse>> listarSeguimiento(@PathVariable Long id) {
        return ResponseEntity.ok(cotizacionService.listarSeguimiento(id));
    }

    @GetMapping("/{id}/adjuntos")
    public ResponseEntity<List<AdjuntoCotizacionResponse>> listarAdjuntos(@PathVariable Long id) {
        return ResponseEntity.ok(cotizacionService.listarAdjuntos(id));
    }

    @PostMapping
    public ResponseEntity<CotizacionResponse> crear(@Valid @RequestBody CotizacionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cotizacionService.crear(request));
    }

    /**
     * Edita una cotización en Borrador (cliente, contacto, moneda, condición, sector,
     * observaciones y líneas). Solo el Asesor Comercial (SecurityConfig: escritura de
     * /api/cotizaciones/**). Una cotización ya enviada responde 400.
     */
    @PutMapping("/{id}")
    public ResponseEntity<CotizacionResponse> editar(
            @PathVariable Long id, @Valid @RequestBody CotizacionRequest request) {
        return ResponseEntity.ok(cotizacionService.editar(id, request));
    }

    @PatchMapping("/{id}/estado")
    public ResponseEntity<CotizacionResponse> cambiarEstado(
            @PathVariable Long id, @Valid @RequestBody CambiarEstadoCotizacionRequest request) {
        return ResponseEntity.ok(cotizacionService.cambiarEstado(id, request));
    }

    @GetMapping("/{id}/descargar-pdf")
    public ResponseEntity<byte[]> descargarPdf(@PathVariable Long id) {
        byte[] contenido = cotizacionDocumentoService.generarPdf(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(cotizacionDocumentoService.nombreArchivo(id)).build());
        return ResponseEntity.ok().headers(headers).body(contenido);
    }

    @PostMapping("/{id}/enviar")
    public ResponseEntity<EnvioCotizacionResponse> enviar(
            @PathVariable Long id, @Valid @RequestBody EnviarCotizacionRequest request) {
        return ResponseEntity.ok(cotizacionDocumentoService.enviar(id, request));
    }

    @PostMapping(value = "/{id}/adjuntos", consumes = "multipart/form-data")
    public ResponseEntity<AdjuntoCotizacionResponse> agregarAdjunto(
            @PathVariable Long id, @RequestParam("archivo") MultipartFile archivo) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cotizacionService.agregarAdjunto(id, archivo));
    }

    @DeleteMapping("/{idCotizacion}/adjuntos/{idAdjunto}")
    public ResponseEntity<Void> eliminarAdjunto(@PathVariable Long idCotizacion, @PathVariable Long idAdjunto) {
        cotizacionService.eliminarAdjunto(idAdjunto);
        return ResponseEntity.noContent().build();
    }
}