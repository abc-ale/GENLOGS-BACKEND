package com.genlogs.app.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.genlogs.app.exception.BusinessException;

/**
 * Guarda y elimina archivos (imagenes y documentos) en el disco del servidor.
 * Reemplaza al antiguo servicio externo: ya no se depende de ningun tercero.
 * Los archivos se sirven publicamente bajo /uploads/** (ver WebStorageConfig).
 */
@Service
public class AlmacenamientoArchivoService {

    public static final String TIPO_IMAGEN = "image";
    public static final String TIPO_DOCUMENTO = "raw";

    private static final String PREFIJO_URL = "/uploads/";

    private final Path raiz;
    private final String urlPublicaBase;

    public AlmacenamientoArchivoService(
            @Value("${app.storage.dir:uploads}") String directorio,
            @Value("${app.storage.public-base-url:}") String urlPublicaBase) {
        this.raiz = Paths.get(directorio).toAbsolutePath().normalize();
        this.urlPublicaBase = urlPublicaBase == null ? "" : urlPublicaBase.trim().replaceAll("/+$", "");
    }

    public Path getRaiz() {
        return raiz;
    }

    /** Solo imágenes: jpg, jpeg, png o webp. */
    public String subirImagen(MultipartFile archivo, String carpeta) {
        validarTipo(archivo, EXTENSIONES_IMAGEN);
        return guardar(archivo, carpeta);
    }

    /** Imágenes, PDF, Word (doc, docx) o Excel (xls, xlsx). */
    public String subirDocumento(MultipartFile archivo, String carpeta) {
        validarTipo(archivo, EXTENSIONES_DOCUMENTO);
        return guardar(archivo, carpeta);
    }

    // ----- Validación del tipo de archivo (PS-10) -----

    private static final Set<String> EXTENSIONES_IMAGEN = Set.of("jpg", "jpeg", "png", "webp");
    private static final Set<String> EXTENSIONES_DOCUMENTO =
            Set.of("jpg", "jpeg", "png", "webp", "pdf", "doc", "docx", "xls", "xlsx");

    private static final byte[] FIRMA_JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] FIRMA_PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] FIRMA_PDF = {'%', 'P', 'D', 'F', '-'};
    /** docx y xlsx son archivos ZIP. */
    private static final byte[] FIRMA_ZIP = {'P', 'K', 0x03, 0x04};
    /** doc y xls antiguos (formato OLE de Office). */
    private static final byte[] FIRMA_OLE = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    /**
     * Acepta el archivo solo si su extensión está permitida y su contenido real
     * corresponde a esa extensión (así un .exe renombrado a .pdf no pasa).
     */
    private void validarTipo(MultipartFile archivo, Set<String> permitidas) {
        if (archivo == null || archivo.isEmpty()) {
            throw new BusinessException("El archivo está vacío");
        }
        String ext = extension(archivo.getOriginalFilename()).replace(".", "");
        if (!permitidas.contains(ext)) {
            throw new BusinessException("Tipo de archivo no permitido. Solo se aceptan: "
                    + String.join(", ", permitidas.stream().sorted().toList()) + ".");
        }
        byte[] inicio = leerInicio(archivo);
        boolean coincide = switch (ext) {
            case "jpg", "jpeg" -> empiezaCon(inicio, FIRMA_JPG);
            case "png" -> empiezaCon(inicio, FIRMA_PNG);
            case "webp" -> inicio.length >= 12
                    && new String(inicio, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                    && new String(inicio, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
            case "pdf" -> empiezaCon(inicio, FIRMA_PDF);
            case "docx", "xlsx" -> empiezaCon(inicio, FIRMA_ZIP);
            case "doc", "xls" -> empiezaCon(inicio, FIRMA_OLE);
            default -> false;
        };
        if (!coincide) {
            throw new BusinessException("El contenido del archivo no corresponde a un ." + ext + " válido.");
        }
    }

    private static byte[] leerInicio(MultipartFile archivo) {
        try (InputStream in = archivo.getInputStream()) {
            return in.readNBytes(12);
        } catch (IOException e) {
            throw new BusinessException("No se pudo leer el archivo");
        }
    }

    private static boolean empiezaCon(byte[] datos, byte[] firma) {
        if (datos.length < firma.length) return false;
        for (int i = 0; i < firma.length; i++) {
            if (datos[i] != firma[i]) return false;
        }
        return true;
    }

    /** Elimina el archivo al que apunta la URL guardada en la BD (si existe). */
    public void eliminarPorUrl(String url, String tipo) {
        if (url == null) return;
        int idx = url.indexOf(PREFIJO_URL);
        if (idx < 0) return; // URL antigua u externa: no hay nada local que borrar
        String relativa = url.substring(idx + PREFIJO_URL.length());
        Path destino = raiz.resolve(relativa).normalize();
        if (!destino.startsWith(raiz)) return; // evita salir de la carpeta de subidas
        try {
            Files.deleteIfExists(destino);
        } catch (IOException e) {
            throw new RuntimeException("No se pudo eliminar el archivo: " + relativa, e);
        }
    }

    private String guardar(MultipartFile archivo, String carpeta) {
        if (archivo == null || archivo.isEmpty()) {
            throw new BusinessException("El archivo está vacío");
        }
        String carpetaLimpia = carpeta == null ? "" : carpeta.replace("\\", "/").replaceAll("[^a-zA-Z0-9/_-]", "");
        String nombre = UUID.randomUUID().toString().replace("-", "") + extension(archivo.getOriginalFilename());
        try {
            Path dir = raiz.resolve(carpetaLimpia).normalize();
            if (!dir.startsWith(raiz)) {
                throw new BusinessException("Carpeta de destino no válida");
            }
            Files.createDirectories(dir);
            try (InputStream in = archivo.getInputStream()) {
                Files.copy(in, dir.resolve(nombre), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new RuntimeException("No se pudo guardar el archivo", e);
        }
        String relativa = (carpetaLimpia.isEmpty() ? "" : carpetaLimpia + "/") + nombre;
        return baseUrl() + PREFIJO_URL + relativa;
    }

    private String baseUrl() {
        if (!urlPublicaBase.isEmpty()) return urlPublicaBase;
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private String extension(String nombreOriginal) {
        if (nombreOriginal == null) return "";
        int punto = nombreOriginal.lastIndexOf('.');
        if (punto < 0 || punto == nombreOriginal.length() - 1) return "";
        String ext = nombreOriginal.substring(punto).toLowerCase();
        return ext.matches("\\.[a-z0-9]{1,8}") ? ext : "";
    }
}