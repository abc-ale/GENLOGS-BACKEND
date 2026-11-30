package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.ArchivoController;
import com.genlogs.app.exception.BusinessException;
import com.genlogs.app.exception.GlobalExceptionHandler;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.AlmacenamientoArchivoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

/**
 * PS-10 · Subida de archivos maliciosos (prueba de seguridad).
 *
 * Objetivo: comprobar que un archivo subido no puede salir de la carpeta uploads/,
 * no conserva un nombre elegido por el atacante, no puede borrar archivos fuera
 * de esa carpeta, que solo los roles autorizados pueden subir archivos y que hay
 * un límite de tamaño. Se usa el AlmacenamientoArchivoService real sobre una
 * carpeta temporal.
 *
 * Tipo de archivo (corregido en fix/be-validar-tipo-archivo): solo se aceptan imágenes
 * (jpg, jpeg, png, webp), PDF, Word y Excel, y el contenido real debe coincidir con la
 * extensión, así un ejecutable renombrado a .pdf o un .html/.svg se rechazan.
 *
 * Tamaño (corregido en fix/be-archivo-grande-413): un archivo que supera el límite
 * responde 413 con un mensaje claro, en lugar de 500 "error inesperado".
 */
@WebMvcTest(
        controllers = ArchivoController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class,
        JwtAuthenticationFilter.class, AlmacenamientoArchivoService.class})
class Ps10SubidaArchivosTest {

    /** Nombre que genera el sistema: 32 caracteres hexadecimales + extensión opcional. */
    private static final String NOMBRE_GENERADO = "^[0-9a-f]{32}(\\.[a-z0-9]{1,8})?$";

    @TempDir
    static Path base;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.cors.allowed-origins", () -> "http://localhost:5173");
        registro.add("app.storage.dir", () -> base.resolve("uploads").toString());
        registro.add("app.storage.public-base-url", () -> "http://localhost:8080");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private AlmacenamientoArchivoService almacenamiento;

    @MockitoBean private JwtUtil jwtUtil;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private Path uploads;

    @BeforeEach
    void preparar() throws IOException {
        uploads = almacenamiento.getRaiz();
        Files.createDirectories(uploads);
    }

    private static MockMultipartFile archivo(String nombre, String tipo, byte[] contenido) {
        return new MockMultipartFile("archivo", nombre, tipo, contenido);
    }

    // Primeros bytes ("firma") de cada formato permitido.
    private static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P'};
    private static final byte[] ZIP = {'P', 'K', 0x03, 0x04, 0x14, 0, 0x06, 0};
    private static final byte[] OLE = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0};

    private static MockMultipartFile pdf(String nombre) {
        return archivo(nombre, "application/pdf", "%PDF-1.4 contenido de prueba".getBytes(StandardCharsets.UTF_8));
    }

    /** Archivos que quedaron fuera de uploads/ dentro de la carpeta temporal. */
    private List<Path> archivosFueraDeUploads() throws IOException {
        try (Stream<Path> todos = Files.walk(base)) {
            return todos.filter(Files::isRegularFile).filter(p -> !p.startsWith(uploads)).toList();
        }
    }

    private Path rutaDe(String url) {
        return uploads.resolve(url.substring(url.indexOf("/uploads/") + "/uploads/".length())).normalize();
    }

    // ------------------------------------------------------------------
    // Lo que el backend ya protege
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-10.1 Un nombre con '../' no saca el archivo de uploads/ y se reemplaza por uno aleatorio")
    void nombreConRecorridoDeRuta() throws IOException {
        for (String nombre : new String[] {"../../secreto.pdf", "..\\..\\windows\\system.pdf", "/etc/passwd.pdf"}) {
            String url = almacenamiento.subirDocumento(pdf(nombre), "genlogs/archivos");
            Path guardado = rutaDe(url);

            assertThat(guardado).as(nombre).startsWith(uploads).exists();
            assertThat(guardado.getFileName().toString()).as(nombre).matches(NOMBRE_GENERADO);
        }
        assertThat(archivosFueraDeUploads()).isEmpty();
    }

    @Test
    @DisplayName("PS-10.2 Una carpeta de destino con '../' no permite escribir fuera de uploads/")
    void carpetaConRecorridoDeRuta() throws IOException {
        for (String carpeta : new String[] {"../../fuera", "..\\..\\fuera", "genlogs/../../fuera"}) {
            try {
                String url = almacenamiento.subirDocumento(pdf("documento.pdf"), carpeta);
                assertThat(rutaDe(url)).as(carpeta).startsWith(uploads);
            } catch (RuntimeException rechazado) {
                // También es válido que el sistema rechace la carpeta.
            }
        }
        assertThat(archivosFueraDeUploads()).isEmpty();
    }

    @Test
    @DisplayName("PS-10.3 El nombre original nunca se usa: se guarda con un nombre aleatorio y la extensión en minúsculas")
    void nombreAleatorioYExtensionLimpia() {
        Map<String, MockMultipartFile> casos = Map.of(
                "factura.pdf", pdf("factura.pdf"),
                "foto.JPG", archivo("foto.JPG", "image/jpeg", JPG),
                "archivo.php%00.jpg", archivo("archivo.php%00.jpg", "image/jpeg", JPG));
        casos.forEach((nombre, file) -> {
            String url = almacenamiento.subirDocumento(file, "genlogs/archivos");
            String guardado = rutaDe(url).getFileName().toString();
            assertThat(guardado).as(nombre).matches(NOMBRE_GENERADO)
                    .endsWith(nombre.substring(nombre.lastIndexOf('.')).toLowerCase());
            assertThat(url).as(nombre).doesNotContain(nombre.replaceFirst("\\.[^.]*$", ""));
        });
    }

    @Test
    @DisplayName("PS-10.3b Se rechazan archivos sin extensión o con una extensión no permitida")
    void sinExtensionOExtensionRara() {
        for (String nombre : new String[] {"sin_extension", "doble.tar.gz", "raro.p<h>p", "datos.csv", "nota.txt"}) {
            assertThatThrownBy(() -> almacenamiento.subirDocumento(pdf(nombre), "genlogs/archivos"))
                    .as(nombre)
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("no permitido");
        }
    }

    @Test
    @DisplayName("PS-10.3c Control: se aceptan imágenes, PDF, Word y Excel con su contenido real")
    void tiposPermitidos() {
        Map<String, byte[]> validos = Map.of(
                "foto.jpg", JPG,
                "foto.jpeg", JPG,
                "logo.png", PNG,
                "imagen.webp", WEBP,
                "ficha.pdf", "%PDF-1.7".getBytes(StandardCharsets.US_ASCII),
                "oferta.docx", ZIP,
                "precios.xlsx", ZIP,
                "antiguo.doc", OLE,
                "antiguo.xls", OLE);
        validos.forEach((nombre, contenido) -> assertThat(rutaDe(almacenamiento.subirDocumento(
                archivo(nombre, "application/octet-stream", contenido), "genlogs/archivos")))
                .as(nombre).exists());
    }

    @Test
    @DisplayName("PS-10.3d subirImagen solo acepta imágenes: un PDF real se rechaza como imagen de producto")
    void subirImagenSoloImagenes() {
        assertThat(rutaDe(almacenamiento.subirImagen(archivo("foto.png", "image/png", PNG), "genlogs/productos")))
                .exists();
        assertThatThrownBy(() -> almacenamiento.subirImagen(pdf("ficha.pdf"), "genlogs/productos"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("PS-10.4 Un archivo vacío se rechaza")
    void archivoVacio() {
        assertThatThrownBy(() -> almacenamiento.subirDocumento(archivo("vacio.pdf", "application/pdf", new byte[0]), "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("vacío");
    }

    @Test
    @DisplayName("PS-10.5 Borrar por URL con '../' no elimina archivos fuera de uploads/")
    void borradoFueraDeUploads() throws IOException {
        Path secreto = Files.writeString(base.resolve("secreto.txt"), "no borrar");

        almacenamiento.eliminarPorUrl("http://localhost:8080/uploads/../secreto.txt", "raw");
        almacenamiento.eliminarPorUrl("http://localhost:8080/uploads/genlogs/../../secreto.txt", "raw");

        assertThat(secreto).exists();
    }

    @Test
    @DisplayName("PS-10.6 Hay un límite de tamaño configurado (20 MB por archivo, 25 MB por petición)")
    void limiteDeTamano() throws IOException {
        List<String> props = Files.readAllLines(Path.of("src/main/resources/application.properties"),
                StandardCharsets.UTF_8);
        assertThat(props).contains("spring.servlet.multipart.max-file-size=20MB",
                "spring.servlet.multipart.max-request-size=25MB");
    }

    @Test
    @DisplayName("PS-10.7 Sin sesión no se puede subir archivos (401)")
    void sinSesionNoSube() throws Exception {
        mockMvc.perform(multipart("/api/archivos/upload").file(new MockMultipartFile("file", "doc.pdf",
                        "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = Roles.CONTADOR_GENERAL)
    @DisplayName("PS-10.7b El Contador General no puede subir archivos (403)")
    void contadorNoSube() throws Exception {
        mockMvc.perform(multipart("/api/archivos/upload").file(new MockMultipartFile("file", "doc.pdf",
                        "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = Roles.ASESOR_COMERCIAL)
    @DisplayName("PS-10.7c Control: el Asesor Comercial sí puede subir un PDF (200)")
    void asesorSube() throws Exception {
        mockMvc.perform(multipart("/api/archivos/upload").file(new MockMultipartFile("file", "doc.pdf",
                        "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------
    // Tipo de archivo (corregido en fix/be-validar-tipo-archivo)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-10.8 Un ejecutable disfrazado de PDF (o de imagen, Word o Excel) se rechaza")
    void ejecutableDisfrazado() {
        byte[] ejecutable = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        for (String nombre : new String[] {"manual.pdf", "foto.jpg", "logo.png", "oferta.docx", "precios.xls"}) {
            assertThatThrownBy(() -> almacenamiento.subirDocumento(
                    archivo(nombre, "application/pdf", ejecutable), "genlogs/archivos"))
                    .as(nombre)
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("no corresponde");
        }
    }

    @Test
    @WithMockUser(roles = Roles.ASESOR_COMERCIAL)
    @DisplayName("PS-10.8b Por la API, el ejecutable disfrazado responde 400 y no se guarda")
    void ejecutableDisfrazadoPorLaApi() throws Exception {
        mockMvc.perform(multipart("/api/archivos/upload").file(new MockMultipartFile("file", "manual.pdf",
                        "application/pdf", new byte[] {'M', 'Z', (byte) 0x90, 0})))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PS-10.9 Solo se aceptan tipos permitidos (imágenes, PDF, Office); .exe/.html/.svg/.js se rechazan")
    void tiposNoPermitidos() {
        Map<String, String> peligrosos = Map.of(
                "virus.exe", "application/octet-stream",
                "pagina.html", "text/html",
                "imagen.svg", "image/svg+xml",
                "script.js", "text/javascript");
        peligrosos.forEach((nombre, tipo) -> assertThatThrownBy(() -> almacenamiento.subirDocumento(
                        archivo(nombre, tipo, "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)), "x"))
                .as(nombre)
                .isInstanceOf(BusinessException.class));
    }

    @Test
    @DisplayName("PS-10.10 Un archivo que supera el límite responde 413 con un mensaje claro")
    void archivoDemasiadoGrande() throws Exception {
        // MockMvc no aplica el límite del servidor: se simula la excepción que lanza Spring
        // y se comprueba cómo la responde el GlobalExceptionHandler real.
        MockMvcBuilders.standaloneSetup(new SubidaQueExcedeElLimite())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build()
                .perform(post("/subida-grande"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value(
                        "El archivo supera el tamaño máximo permitido de 20 MB. Sube un archivo más liviano."))
                .andExpect(jsonPath("$.message").value(not(containsString("inesperado"))));
    }

    @RestController
    static class SubidaQueExcedeElLimite {
        @PostMapping("/subida-grande")
        ResponseEntity<Void> subir() {
            throw new MaxUploadSizeExceededException(20L * 1024 * 1024);
        }
    }
}
