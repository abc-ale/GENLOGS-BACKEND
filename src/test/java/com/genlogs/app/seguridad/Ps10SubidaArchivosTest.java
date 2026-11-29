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
import org.junit.jupiter.api.Disabled;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-10 · Subida de archivos maliciosos (prueba de seguridad).
 *
 * Objetivo: comprobar que un archivo subido no puede salir de la carpeta uploads/,
 * no conserva un nombre elegido por el atacante, no puede borrar archivos fuera
 * de esa carpeta, que solo los roles autorizados pueden subir archivos y que hay
 * un límite de tamaño. Se usa el AlmacenamientoArchivoService real sobre una
 * carpeta temporal.
 *
 * Hallazgos (pruebas marcadas con @Disabled): hoy el backend NO valida el tipo de
 * archivo, por lo que acepta un ejecutable con extensión .pdf y archivos .html/.svg
 * que luego se sirven públicamente en /uploads/**; además un archivo que supera el
 * límite responde 500 en lugar de 413. Esas pruebas describen el comportamiento
 * esperado y se activan cuando se aplique la corrección (rama fix/be-validar-tipo-archivo).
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
    @DisplayName("PS-10.3 El nombre original nunca se usa: se guarda con un nombre aleatorio y una extensión limpia")
    void nombreAleatorioYExtensionLimpia() {
        Map<String, String> casos = Map.of(
                "factura.pdf", ".pdf",
                "foto.JPG", ".jpg",
                "archivo.php%00.jpg", ".jpg",
                "sin_extension", "",
                "doble.tar.gz", ".gz",
                "raro.p<h>p", "");
        casos.forEach((nombre, extension) -> {
            String url = almacenamiento.subirDocumento(pdf(nombre), "genlogs/archivos");
            String guardado = rutaDe(url).getFileName().toString();
            assertThat(guardado).as(nombre).matches(NOMBRE_GENERADO).endsWith(extension);
            assertThat(url).as(nombre).doesNotContain(nombre.replaceFirst("\\.[^.]*$", ""));
        });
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
    @DisplayName("PS-10.7 Sin sesión no se puede subir archivos (403)")
    void sinSesionNoSube() throws Exception {
        mockMvc.perform(multipart("/api/archivos/upload").file(new MockMultipartFile("file", "doc.pdf",
                        "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isForbidden());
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
    // Hallazgos: comportamiento esperado que hoy NO se cumple
    // ------------------------------------------------------------------

    @Test
    @Disabled("HALLAZGO PS-10: no se valida el contenido; un ejecutable con extensión .pdf se acepta. "
            + "Corregir en fix/be-validar-tipo-archivo y quitar @Disabled.")
    @DisplayName("PS-10.8 Un ejecutable disfrazado de PDF se rechaza")
    void ejecutableDisfrazado() {
        byte[] ejecutable = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        assertThatThrownBy(() -> almacenamiento.subirDocumento(
                archivo("manual.pdf", "application/pdf", ejecutable), "genlogs/archivos"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @Disabled("HALLAZGO PS-10: se aceptan .exe, .html, .svg y .js, y luego se sirven públicamente en /uploads/**. "
            + "Corregir en fix/be-validar-tipo-archivo (lista de extensiones permitidas) y quitar @Disabled.")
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
    @Disabled("HALLAZGO PS-10: un archivo mayor a 20 MB responde 500 'error inesperado' en lugar de 413. "
            + "Corregir en GlobalExceptionHandler y quitar @Disabled.")
    @DisplayName("PS-10.10 Un archivo que supera el límite responde 413 con un mensaje claro")
    void archivoDemasiadoGrande() throws Exception {
        // MockMvc no aplica el límite del servidor: se simula la excepción que lanza Spring
        // y se comprueba cómo la responde el GlobalExceptionHandler real.
        MockMvcBuilders.standaloneSetup(new SubidaQueExcedeElLimite())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build()
                .perform(post("/subida-grande"))
                .andExpect(status().isPayloadTooLarge());
    }

    @RestController
    static class SubidaQueExcedeElLimite {
        @PostMapping("/subida-grande")
        ResponseEntity<Void> subir() {
            throw new MaxUploadSizeExceededException(20L * 1024 * 1024);
        }
    }
}
