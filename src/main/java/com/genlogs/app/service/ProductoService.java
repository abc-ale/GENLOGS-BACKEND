package com.genlogs.app.service;

import com.genlogs.app.dto.DocumentoAdjuntoRequest;
import com.genlogs.app.dto.ImagenAdjuntaRequest;
import com.genlogs.app.dto.PageResponseDto;
import com.genlogs.app.dto.ProductoCaracteristicaRequest;
import com.genlogs.app.dto.ProductoProveedorRequest;
import com.genlogs.app.dto.ProductoRequest;
import com.genlogs.app.dto.ProductoResponse;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.exception.ResourceNotFoundException;
import com.genlogs.app.model.CategoriaProducto;
import com.genlogs.app.model.CaracteristicaTecnica;
import com.genlogs.app.model.DocumentoProducto;
import com.genlogs.app.model.Marca;
import com.genlogs.app.model.Moneda; // [PENDIENTE] catálogo general, aún sin asignar en el equipo
import com.genlogs.app.model.Producto;
import com.genlogs.app.model.ProductoCaracteristica;
import com.genlogs.app.model.ProductoCaracteristicaId;
import com.genlogs.app.model.ProductoImagen;
import com.genlogs.app.model.ProductoProveedor;
import com.genlogs.app.model.ProductoProveedorId;
import com.genlogs.app.model.ProductoSector;
import com.genlogs.app.model.ProductoSectorId;
import com.genlogs.app.model.Proveedor;
import com.genlogs.app.model.SectorEconomico; // la crea Mell
import com.genlogs.app.model.TipoDocumentoProducto;
import com.genlogs.app.model.UnidadMedida; // [PENDIENTE] catálogo general, aún sin asignar en el equipo
import com.genlogs.app.repository.CaracteristicaTecnicaRepository;
import com.genlogs.app.repository.CategoriaProductoRepository;
import com.genlogs.app.repository.DocumentoProductoRepository;
import com.genlogs.app.repository.MarcaRepository;
import com.genlogs.app.repository.MonedaRepository; // [PENDIENTE], igual que Moneda
import com.genlogs.app.repository.ProductoCaracteristicaRepository;
import com.genlogs.app.repository.ProductoImagenRepository;
import com.genlogs.app.repository.ProductoProveedorRepository;
import com.genlogs.app.repository.ProductoRepository;
import com.genlogs.app.repository.ProductoSectorRepository;
import com.genlogs.app.repository.ProveedorRepository;
import com.genlogs.app.repository.SectorEconomicoRepository; // la crea Mell
import com.genlogs.app.repository.UnidadMedidaRepository; // [PENDIENTE], igual que UnidadMedida
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductoService {

    private static final String CARPETA_IMAGENES   = "genlogs/productos/imagenes";
    private static final String CARPETA_DOCUMENTOS = "genlogs/productos/documentos";

    /**
     * Los productos se listan por código de menor a mayor: PRD-00001, PRD-00002…
     * Se ordena por el código y no por el id interno, porque el id no sigue el orden
     * de los códigos (por ejemplo, PRD-00023 tiene el id 449). Como los códigos tienen
     * ceros a la izquierda, el orden de texto coincide con el numérico.
     */
    static final Sort ORDEN_MENOR_A_MAYOR = Sort.by(Sort.Order.asc("codigoProducto"), Sort.Order.asc("idProducto"));

    /** Valores del parámetro "orden" del listado de Repuestos (selector "Ordenar por"). */
    public static final String ORDEN_POR_DEFECTO = "codigo-asc";

    /**
     * Traduce el valor del selector a un orden. Un valor desconocido usa el orden por
     * defecto (de menor a mayor); así nunca llega a la consulta un campo elegido por el usuario.
     */
    static Sort ordenDe(String orden) {
        String valor = orden == null ? "" : orden.trim().toLowerCase();
        return switch (valor) {
            case "codigo-desc" -> Sort.by(Sort.Order.desc("codigoProducto"), Sort.Order.desc("idProducto"));
            case "nombre-asc" -> Sort.by(Sort.Order.asc("nombreProducto"), Sort.Order.asc("codigoProducto"));
            case "stock-desc" -> Sort.by(Sort.Order.desc("stock"), Sort.Order.asc("codigoProducto"));
            default -> ORDEN_MENOR_A_MAYOR;
        };
    }

    private final ProductoRepository productoRepository;
    private final CategoriaProductoRepository categoriaProductoRepository;
    private final MarcaRepository marcaRepository;
    private final UnidadMedidaRepository unidadMedidaRepository;
    private final CaracteristicaTecnicaRepository caracteristicaTecnicaRepository;
    private final ProductoCaracteristicaRepository productoCaracteristicaRepository;
    private final ProductoImagenRepository productoImagenRepository;
    private final DocumentoProductoRepository documentoProductoRepository;
    private final ProductoSectorRepository productoSectorRepository;
    private final SectorEconomicoRepository sectorEconomicoRepository;
    private final ProductoProveedorRepository productoProveedorRepository;
    private final ProveedorRepository proveedorRepository;
    private final MonedaRepository monedaRepository;
    private final AlmacenamientoArchivoService almacenamientoService;

    // ------------------------------------------------------------------
    // CRUD de Producto
    // ------------------------------------------------------------------

    @Transactional
    public ProductoResponse registrar(ProductoRequest request) {
        // Sin código: se asigna el siguiente automáticamente (PRD-00431).
        request.setCodigoProducto(esVacio(request.getCodigoProducto())
                ? siguienteCodigo() : request.getCodigoProducto().trim());
        if (productoRepository.findByCodigoProducto(request.getCodigoProducto()).isPresent()) {
            throw new BusinessException("Ya existe un producto con el código " + request.getCodigoProducto());
        }

        Producto producto = Producto.builder()
                .categoriaProducto(buscarCategoria(request.getIdCategoriaProducto()))
                .marca(request.getIdMarca() != null ? buscarMarca(request.getIdMarca()) : null)
                .unidadMedida(buscarUnidadMedida(request.getIdUnidadMedida()))
                .codigoProducto(request.getCodigoProducto())
                .nombreProducto(request.getNombreProducto())
                .procedencia(request.getProcedencia())
                .stock(request.getStock() != null ? request.getStock() : 0)
                .visibleWeb(request.getVisibleWeb())
                .descripcion(request.getDescripcion())
                .build();
        producto.setUserCreate(usuarioActual());
        producto.setProcessCreate("ALTA_PRODUCTO");

        producto = productoRepository.save(producto);
        return toResponse(producto);
    }

    @Transactional
    public ProductoResponse actualizar(Long idProducto, ProductoRequest request) {
        Producto producto = buscarProductoActivo(idProducto);
        // Vacío = conservar el código actual.
        request.setCodigoProducto(esVacio(request.getCodigoProducto())
                ? producto.getCodigoProducto() : request.getCodigoProducto().trim());

        productoRepository.findByCodigoProducto(request.getCodigoProducto())
                .filter(otro -> !otro.getIdProducto().equals(idProducto))
                .ifPresent(otro -> {
                    throw new BusinessException("Ya existe otro producto con el código " + request.getCodigoProducto());
                });

        producto.setCategoriaProducto(buscarCategoria(request.getIdCategoriaProducto()));
        producto.setMarca(request.getIdMarca() != null ? buscarMarca(request.getIdMarca()) : null);
        producto.setUnidadMedida(buscarUnidadMedida(request.getIdUnidadMedida()));
        producto.setCodigoProducto(request.getCodigoProducto());
        producto.setNombreProducto(request.getNombreProducto());
        producto.setProcedencia(request.getProcedencia());
        producto.setStock(request.getStock() != null ? request.getStock() : producto.getStock());
        producto.setVisibleWeb(request.getVisibleWeb());
        producto.setDescripcion(request.getDescripcion());
        producto.setUserUpdate(usuarioActual());
        producto.setProcessUpdate("ACTUALIZA_PRODUCTO");

        return toResponse(productoRepository.save(producto));
    }

    /** Prefijo de los códigos automáticos: PRD-00001. */
    static final String PREFIJO_CODIGO = "PRD-";
    private static final Pattern CODIGO_AUTOMATICO = Pattern.compile("^PRD-(\\d{1,15})$");

    /**
     * Siguiente código libre: el número más alto de los códigos PRD-##### más uno,
     * con 5 dígitos (PRD-00431). Los códigos con otro formato no se tienen en cuenta.
     */
    @Transactional(readOnly = true)
    public String siguienteCodigo() {
        long mayor = 0;
        for (String codigo : productoRepository.findCodigosAutomaticos()) {
            Matcher m = CODIGO_AUTOMATICO.matcher(codigo == null ? "" : codigo.trim());
            if (m.matches()) {
                mayor = Math.max(mayor, Long.parseLong(m.group(1)));
            }
        }
        return String.format("%s%05d", PREFIJO_CODIGO, mayor + 1);
    }

    private static boolean esVacio(String texto) {
        return texto == null || texto.isBlank();
    }

    @Transactional(readOnly = true)
    public ProductoResponse buscarPorId(Long idProducto) {
        return toResponse(buscarProductoActivo(idProducto));
    }

    @Transactional(readOnly = true)
    public ProductoResponse buscarPorCodigo(String codigoProducto) {
        Producto producto = productoRepository.findByCodigoProducto(codigoProducto)
                .filter(p -> !"I".equals(p.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado"));
        return toResponse(producto);
    }

    /**
     * Catálogo web público. Antes hacía 3 consultas por producto (características,
     * imágenes y documentos) y con cientos de productos tardaba más de 40 s; ahora
     * son 4 consultas en total, sin importar cuántos productos haya.
     */
    @Transactional(readOnly = true)
    public List<ProductoResponse> listarVisiblesWeb() {
        List<Producto> productos = productoRepository.findVisiblesWebConRelaciones();
        if (productos.isEmpty()) {
            return List.of();
        }
        List<Long> ids = productos.stream().map(Producto::getIdProducto).toList();

        Map<Long, List<ProductoCaracteristica>> caracteristicas =
                productoCaracteristicaRepository.findActivasDeProductos(ids, "A").stream()
                        .collect(Collectors.groupingBy(pc -> pc.getProducto().getIdProducto()));
        Map<Long, List<ProductoImagen>> imagenes =
                productoImagenRepository.findByProducto_IdProductoInAndStatus(ids, "A").stream()
                        .collect(Collectors.groupingBy(i -> i.getProducto().getIdProducto()));
        Map<Long, List<DocumentoProducto>> documentos =
                documentoProductoRepository.findByProducto_IdProductoInAndStatus(ids, "A").stream()
                        .collect(Collectors.groupingBy(d -> d.getProducto().getIdProducto()));

        return productos.stream()
                .map(p -> armarResponse(p,
                        caracteristicas.getOrDefault(p.getIdProducto(), List.of()),
                        imagenes.getOrDefault(p.getIdProducto(), List.of()),
                        documentos.getOrDefault(p.getIdProducto(), List.of())))
                .collect(Collectors.toList());
    }

    /** Listado del panel interno: productos activos, con filtros opcionales y paginación (page base 0). */
    @Transactional(readOnly = true)
    public PageResponseDto<ProductoResponse> listarPaginado(String nombre, String codigo,
                                                            Integer idCategoria, Integer idMarca,
                                                            int page, int size) {
        return listarPaginado(nombre, codigo, idCategoria, idMarca, page, size, ORDEN_POR_DEFECTO);
    }

    @Transactional(readOnly = true)
    public PageResponseDto<ProductoResponse> listarPaginado(String nombre, String codigo,
                                                            Integer idCategoria, Integer idMarca,
                                                            int page, int size, String orden) {
        Specification<Producto> spec = (root, query, cb) -> cb.equal(root.get("status"), "A");

        if (nombre != null && !nombre.isBlank()) {
            String patron = "%" + nombre.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("nombreProducto")), patron));
        }
        if (codigo != null && !codigo.isBlank()) {
            String patron = "%" + codigo.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("codigoProducto")), patron));
        }
        if (idCategoria != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("categoriaProducto").get("idCategoriaProducto"), idCategoria));
        }
        if (idMarca != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("marca").get("idMarca"), idMarca));
        }

        int paginaSegura = Math.max(page, 0);
        int tamanioSeguro = Math.min(Math.max(size, 1), 100);

        Page<Producto> resultado = productoRepository.findAll(
                spec, PageRequest.of(paginaSegura, tamanioSeguro, ordenDe(orden)));

        List<ProductoResponse> contenido = resultado.getContent().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());

        return new PageResponseDto<>(contenido, resultado.getTotalElements(),
                resultado.getTotalPages(), paginaSegura, tamanioSeguro);
    }

    @Transactional(readOnly = true)
    public List<ProductoResponse> buscarPorNombre(String texto) {
        return productoRepository.buscarPorNombre(texto).stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public void desactivar(Long idProducto) {
        Producto producto = buscarProductoActivo(idProducto);
        producto.setStatus("I");
        producto.setUserUpdate(usuarioActual());
        producto.setProcessUpdate("BAJA_PRODUCTO");
        productoRepository.save(producto);
    }

    // ------------------------------------------------------------------
    // Ficha técnica (producto_caracteristica)
    // ------------------------------------------------------------------

    @Transactional
    public void agregarCaracteristica(Long idProducto, ProductoCaracteristicaRequest request) {
        Producto producto = buscarProductoActivo(idProducto);
        CaracteristicaTecnica caracteristica = caracteristicaTecnicaRepository
                .findById(request.getIdCaracteristica())
                .orElseThrow(() -> new ResourceNotFoundException("Característica técnica no existe"));

        ProductoCaracteristicaId id = new ProductoCaracteristicaId(idProducto, request.getIdCaracteristica());
        ProductoCaracteristica pc = productoCaracteristicaRepository.findById(id)
                .orElseGet(() -> ProductoCaracteristica.builder()
                        .id(id)
                        .producto(producto)
                        .caracteristica(caracteristica)
                        .build());
        pc.setValorCaracteristica(request.getValorCaracteristica());
        pc.setStatus("A"); // reactiva la fila si la característica se había quitado antes
        if (pc.getUserCreate() == null) {
            pc.setUserCreate(usuarioActual());
            pc.setProcessCreate("FICHA_TECNICA");
        } else {
            pc.setUserUpdate(usuarioActual());
            pc.setProcessUpdate("FICHA_TECNICA");
        }

        productoCaracteristicaRepository.save(pc);
    }

    @Transactional
    public void quitarCaracteristica(Long idProducto, Integer idCaracteristica) {
        ProductoCaracteristicaId id = new ProductoCaracteristicaId(idProducto, idCaracteristica);
        ProductoCaracteristica pc = productoCaracteristicaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("El producto no tiene esa característica"));
        pc.setStatus("I");
        productoCaracteristicaRepository.save(pc);
    }

    // ------------------------------------------------------------------
    // Imágenes (almacenamiento propio)
    // ------------------------------------------------------------------

    @Transactional
    public void subirImagen(Long idProducto, MultipartFile archivo, boolean esPrincipal) {
        Producto producto = buscarProductoActivo(idProducto);
        String url = almacenamientoService.subirImagen(archivo, CARPETA_IMAGENES);
        guardarImagen(producto, url, esPrincipal, "SUBIR_IMAGEN_PRODUCTO");
    }

    /** El archivo ya está almacenado (lo subió /api/archivos/upload): solo se guarda la URL. */
    @Transactional
    public void agregarImagenPorUrl(Long idProducto, ImagenAdjuntaRequest request) {
        Producto producto = buscarProductoActivo(idProducto);
        guardarImagen(producto, request.getUrlImagen(), Boolean.TRUE.equals(request.getEsPrincipal()),
                "ASOCIAR_IMAGEN_PRODUCTO");
    }

    private void guardarImagen(Producto producto, String url, boolean esPrincipal, String proceso) {
        Long idProducto = producto.getIdProducto();

        if (esPrincipal) {
            productoImagenRepository
                    .findByProducto_IdProductoAndEsPrincipalTrueAndStatus(idProducto, "A")
                    .ifPresent(actual -> {
                        actual.setEsPrincipal(false);
                        productoImagenRepository.save(actual);
                    });
        }

        ProductoImagen imagen = ProductoImagen.builder()
                .producto(producto)
                .urlImagen(url)
                .esPrincipal(esPrincipal)
                .build();
        imagen.setUserCreate(usuarioActual());
        imagen.setProcessCreate(proceso);
        productoImagenRepository.save(imagen);
    }

    @Transactional
    public void eliminarImagen(Long idProductoImagen) {
        ProductoImagen imagen = productoImagenRepository.findById(idProductoImagen)
                .orElseThrow(() -> new ResourceNotFoundException("Imagen no encontrada"));
        almacenamientoService.eliminarPorUrl(imagen.getUrlImagen(), AlmacenamientoArchivoService.TIPO_IMAGEN);
        imagen.setStatus("I");
        productoImagenRepository.save(imagen);
    }

    // ------------------------------------------------------------------
    // Documentos (almacenamiento propio)
    // ------------------------------------------------------------------

    @Transactional
    public void subirDocumento(Long idProducto, MultipartFile archivo, TipoDocumentoProducto tipo, String nombreDocumento) {
        Producto producto = buscarProductoActivo(idProducto);
        String url = almacenamientoService.subirDocumento(archivo, CARPETA_DOCUMENTOS);

        DocumentoProducto documento = DocumentoProducto.builder()
                .producto(producto)
                .tipoDocumento(tipo)
                .nombreDocumento(nombreDocumento)
                .urlDocumento(url)
                .build();
        documento.setUserCreate(usuarioActual());
        documento.setProcessCreate("SUBIR_DOCUMENTO_PRODUCTO");
        documentoProductoRepository.save(documento);
    }

    /** El archivo ya está almacenado (lo subió /api/archivos/upload): solo se guarda la URL. */
    @Transactional
    public void agregarDocumentoPorUrl(Long idProducto, DocumentoAdjuntoRequest request) {
        Producto producto = buscarProductoActivo(idProducto);

        DocumentoProducto documento = DocumentoProducto.builder()
                .producto(producto)
                .tipoDocumento(request.getTipoDocumento())
                .nombreDocumento(request.getNombreDocumento())
                .urlDocumento(request.getUrlDocumento())
                .build();
        documento.setUserCreate(usuarioActual());
        documento.setProcessCreate("ASOCIAR_DOCUMENTO_PRODUCTO");
        documentoProductoRepository.save(documento);
    }

    @Transactional
    public void eliminarDocumento(Long idDocumento) {
        DocumentoProducto documento = documentoProductoRepository.findById(idDocumento)
                .orElseThrow(() -> new ResourceNotFoundException("Documento no encontrado"));
        almacenamientoService.eliminarPorUrl(documento.getUrlDocumento(), AlmacenamientoArchivoService.TIPO_DOCUMENTO);
        documento.setStatus("I");
        documentoProductoRepository.save(documento);
    }

    // ------------------------------------------------------------------
    // Sectores económicos (filtros del catálogo web)
    // ------------------------------------------------------------------

    @Transactional
    public void asociarSector(Long idProducto, Integer idSectorEconomico) {
        Producto producto = buscarProductoActivo(idProducto);
        SectorEconomico sector = sectorEconomicoRepository.findById(idSectorEconomico)
                .orElseThrow(() -> new ResourceNotFoundException("Sector económico no existe"));

        ProductoSectorId id = new ProductoSectorId(idProducto, idSectorEconomico);
        ProductoSector ps = productoSectorRepository.findById(id).orElse(null);
        if (ps == null) {
            ps = ProductoSector.builder()
                    .id(id)
                    .producto(producto)
                    .sectorEconomico(sector)
                    .build();
            ps.setUserCreate(usuarioActual());
            ps.setProcessCreate("ASOCIAR_SECTOR_PRODUCTO");
        } else if ("I".equals(ps.getStatus())) {
            ps.setStatus("A"); // reactiva la asociación que se había quitado antes
            ps.setUserUpdate(usuarioActual());
            ps.setProcessUpdate("ASOCIAR_SECTOR_PRODUCTO");
        } else {
            return; // ya estaba asociado
        }
        productoSectorRepository.save(ps);
    }

    @Transactional
    public void desasociarSector(Long idProducto, Integer idSectorEconomico) {
        ProductoSectorId id = new ProductoSectorId(idProducto, idSectorEconomico);
        ProductoSector ps = productoSectorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("El producto no tiene ese sector asociado"));
        ps.setStatus("I");
        productoSectorRepository.save(ps);
    }

    // ------------------------------------------------------------------
    // Proveedores del producto
    // ------------------------------------------------------------------

    @Transactional
    public void asociarProveedor(Long idProducto, ProductoProveedorRequest request) {
        Producto producto = buscarProductoActivo(idProducto);
        Proveedor proveedor = proveedorRepository.findById(request.getIdProveedor())
                .orElseThrow(() -> new ResourceNotFoundException("Proveedor no existe"));

        // Misma regla que ck_producto_proveedor_moneda en la BD
        if (request.getPrecioReferencial() != null && request.getIdMoneda() == null) {
            throw new BusinessException("Debe indicar la moneda si informa un precio referencial");
        }
        Moneda moneda = request.getIdMoneda() != null
                ? monedaRepository.findById(request.getIdMoneda())
                        .orElseThrow(() -> new ResourceNotFoundException("Moneda no existe"))
                : null;

        if (Boolean.TRUE.equals(request.getProveedorPreferido())) {
            productoProveedorRepository.findByProducto_IdProductoAndStatus(idProducto, "A").forEach(actual -> {
                if (Boolean.TRUE.equals(actual.getProveedorPreferido())) {
                    actual.setProveedorPreferido(false);
                    productoProveedorRepository.save(actual);
                }
            });
        }

        ProductoProveedorId id = new ProductoProveedorId(idProducto, request.getIdProveedor());
        ProductoProveedor pp = productoProveedorRepository.findById(id)
                .orElseGet(() -> ProductoProveedor.builder().id(id).producto(producto).proveedor(proveedor).build());
        pp.setPrecioReferencial(request.getPrecioReferencial());
        pp.setMoneda(moneda);
        pp.setTiempoEntregaDias(request.getTiempoEntregaDias());
        pp.setProveedorPreferido(Boolean.TRUE.equals(request.getProveedorPreferido()));
        pp.setStatus("A");
        if (pp.getUserCreate() == null) {
            pp.setUserCreate(usuarioActual());
            pp.setProcessCreate("ASOCIAR_PROVEEDOR_PRODUCTO");
        } else {
            pp.setUserUpdate(usuarioActual());
            pp.setProcessUpdate("ASOCIAR_PROVEEDOR_PRODUCTO");
        }

        productoProveedorRepository.save(pp);
    }

    // ------------------------------------------------------------------
    // Helpers privados
    // ------------------------------------------------------------------

    private Producto buscarProductoActivo(Long idProducto) {
        Producto producto = productoRepository.findById(idProducto)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado"));
        if ("I".equals(producto.getStatus())) {
            throw new ResourceNotFoundException("Producto no encontrado");
        }
        return producto;
    }

    private CategoriaProducto buscarCategoria(Integer idCategoriaProducto) {
        return categoriaProductoRepository.findById(idCategoriaProducto)
                .orElseThrow(() -> new ResourceNotFoundException("Categoría de producto no existe"));
    }

    private Marca buscarMarca(Integer idMarca) {
        return marcaRepository.findById(idMarca)
                .orElseThrow(() -> new ResourceNotFoundException("Marca no existe"));
    }

    private UnidadMedida buscarUnidadMedida(Integer idUnidadMedida) {
        return unidadMedidaRepository.findById(idUnidadMedida)
                .orElseThrow(() -> new ResourceNotFoundException("Unidad de medida no existe"));
    }

    private ProductoResponse toResponse(Producto producto) {
        Long idProducto = producto.getIdProducto();
        return armarResponse(producto,
                productoCaracteristicaRepository.findByProducto_IdProductoAndStatus(idProducto, "A"),
                productoImagenRepository.findByProducto_IdProductoAndStatus(idProducto, "A"),
                documentoProductoRepository.findByProducto_IdProductoAndStatus(idProducto, "A"));
    }

    /** Arma la respuesta con las características, imágenes y documentos ya cargados. */
    private ProductoResponse armarResponse(Producto producto,
                                           List<ProductoCaracteristica> caracteristicasActivas,
                                           List<ProductoImagen> imagenesActivas,
                                           List<DocumentoProducto> documentosActivos) {
        Long idProducto = producto.getIdProducto();

        List<ProductoResponse.CaracteristicaValorResponse> caracteristicas =
                caracteristicasActivas
                        .stream()
                        .map(pc -> ProductoResponse.CaracteristicaValorResponse.builder()
                                .idCaracteristica(pc.getCaracteristica().getIdCaracteristica())
                                .nombreCaracteristica(pc.getCaracteristica().getNombreCaracteristica())
                                .unidadCaracteristica(pc.getCaracteristica().getUnidadCaracteristica())
                                .valor(pc.getValorCaracteristica())
                                .valorCaracteristica(pc.getValorCaracteristica())
                                .build())
                        .collect(Collectors.toList());

        List<ProductoResponse.ImagenResponse> imagenes = imagenesActivas.stream()
                .map(i -> ProductoResponse.ImagenResponse.builder()
                        .idProductoImagen(i.getIdProductoImagen())
                        .urlImagen(i.getUrlImagen())
                        .esPrincipal(i.getEsPrincipal())
                        .build())
                .collect(Collectors.toList());

        String imagenPrincipal = imagenesActivas.stream()
                .filter(i -> Boolean.TRUE.equals(i.getEsPrincipal()))
                .map(ProductoImagen::getUrlImagen)
                .findFirst()
                .orElse(null);

        List<ProductoResponse.DocumentoResponse> documentos =
                documentosActivos
                        .stream()
                        .map(d -> ProductoResponse.DocumentoResponse.builder()
                                .idDocumento(d.getIdDocumento())
                                .tipoDocumento(d.getTipoDocumento().name())
                                .nombreDocumento(d.getNombreDocumento())
                                .urlDocumento(d.getUrlDocumento())
                                .build())
                        .collect(Collectors.toList());

        return ProductoResponse.builder()
                .idProducto(idProducto)
                .codigoProducto(producto.getCodigoProducto())
                .nombreProducto(producto.getNombreProducto())
                .procedencia(producto.getProcedencia())
                .stock(producto.getStock())
                .descripcion(producto.getDescripcion())
                .visibleWeb(producto.getVisibleWeb())
                .status(producto.getStatus())
                .categoria(producto.getCategoriaProducto().getNombreCategoria())
                .marca(producto.getMarca() != null ? producto.getMarca().getNombreMarca() : null)
                .unidadMedida(producto.getUnidadMedida().getCodigoUnidad())
                .imagenPrincipal(imagenPrincipal)
                .idCategoriaProducto(producto.getCategoriaProducto().getIdCategoriaProducto())
                .categoriaNombre(producto.getCategoriaProducto().getNombreCategoria())
                .idMarca(producto.getMarca() != null ? producto.getMarca().getIdMarca() : null)
                .marcaNombre(producto.getMarca() != null ? producto.getMarca().getNombreMarca() : null)
                .idUnidadMedida(producto.getUnidadMedida().getIdUnidadMedida())
                .caracteristicas(caracteristicas)
                .imagenes(imagenes)
                .documentos(documentos)
                .build();
    }

    private String usuarioActual() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }
}