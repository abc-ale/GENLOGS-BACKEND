package com.genlogs.app.controller;

import com.genlogs.app.dto.CaracteristicaTecnicaResponse;
import com.genlogs.app.dto.CategoriaProductoResponse;
import com.genlogs.app.dto.MarcaRequest;
import com.genlogs.app.dto.MarcaResponse;
import com.genlogs.app.service.CatalogoProductoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Endpoints para poblar los combos del formulario de producto en el frontend
 * (categorías, marcas, características) y registrar una marca nueva desde ahí.
 * Las escrituras son solo del Jefe Administrativo (regla de /api/catalogo-productos/**).
 */
@RestController
@RequestMapping("/api/catalogo-productos")
@RequiredArgsConstructor
public class CatalogoProductoController {

    private final CatalogoProductoService catalogoProductoService;

    @GetMapping("/categorias")
    public ResponseEntity<List<CategoriaProductoResponse>> listarCategorias() {
        return ResponseEntity.ok(catalogoProductoService.listarCategorias());
    }

    @GetMapping("/marcas")
    public ResponseEntity<List<MarcaResponse>> listarMarcas() {
        return ResponseEntity.ok(catalogoProductoService.listarMarcas());
    }

    @PostMapping("/marcas")
    public ResponseEntity<MarcaResponse> registrarMarca(@Valid @RequestBody MarcaRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogoProductoService.registrarMarca(request));
    }

    @GetMapping("/caracteristicas")
    public ResponseEntity<List<CaracteristicaTecnicaResponse>> listarCaracteristicas() {
        return ResponseEntity.ok(catalogoProductoService.listarCaracteristicas());
    }
}
