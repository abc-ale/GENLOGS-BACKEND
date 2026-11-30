package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.UsuarioController;
import com.genlogs.app.dto.LoginResponse;
import com.genlogs.app.dto.UsuarioResponse;
import com.genlogs.app.model.Rol;
import com.genlogs.app.model.Usuario;
import com.genlogs.app.repository.RolRepository;
import com.genlogs.app.repository.UsuarioRepository;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.UsuarioService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.genlogs.app.exception.GlobalExceptionHandler;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-12 · Contraseñas y datos sensibles (prueba de seguridad).
 *
 * Objetivo: comprobar que
 *  1. las contraseñas se guardan cifradas con BCrypt (con sal), nunca en texto plano;
 *  2. la API nunca devuelve la contraseña ni su hash (ni al crear, ni al listar, ni en el login);
 *  3. se exige una contraseña de al menos 8 caracteres;
 *  4. las claves (JWT, base de datos, correo, Decolecta) no están escritas en el código:
 *     se leen de variables de entorno, y el archivo .env no se sube al repositorio.
 *
 * Se usa el UsuarioService y el cifrado reales; solo se simula la base de datos.
 */
@WebMvcTest(
        controllers = UsuarioController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class,
        JwtAuthenticationFilter.class, UsuarioService.class})
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:5173")
class Ps12DatosSensiblesTest {

    private static final String CLAVE = "ClaveSegura2026";
    private static final String PATRON_BCRYPT = "^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$";

    @Autowired private MockMvc mockMvc;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoBean private UsuarioRepository usuarioRepository;
    @MockitoBean private RolRepository rolRepository;
    @MockitoBean private JwtUtil jwtUtil;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private static Rol rolAsesor() {
        Rol rol = new Rol();
        rol.setIdRol(1);
        rol.setNombreRol(Roles.ASESOR_COMERCIAL);
        return rol;
    }

    private Usuario usuarioGuardado(long id, String nombre) {
        Usuario u = new Usuario();
        u.setIdUsuario(id);
        u.setNombreUsuario(nombre);
        u.setNombres("Usuario de Prueba");
        u.setCorreo(nombre + "@genlogs.test");
        u.setRol(rolAsesor());
        u.setPasswordHash(passwordEncoder.encode(CLAVE));
        u.setBloqueado(false);
        u.setIntentosFallidos((short) 0);
        return u;
    }

    private static String cuerpoAlta(String password) {
        return "{\"idRol\":1,\"nombreUsuario\":\"asesor2\",\"nombres\":\"Ana Torres\","
                + "\"correo\":\"asesor2@genlogs.test\",\"password\":\"" + password + "\"}";
    }

    // ------------------------------------------------------------------
    // 1. Cifrado de contraseñas
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-12.1 Las contraseñas se cifran con BCrypt, con sal distinta en cada cifrado")
    void cifradoBcrypt() {
        assertThat(passwordEncoder).isInstanceOf(BCryptPasswordEncoder.class);

        String hash1 = passwordEncoder.encode(CLAVE);
        String hash2 = passwordEncoder.encode(CLAVE);

        assertThat(hash1).matches(PATRON_BCRYPT).doesNotContain(CLAVE);
        assertThat(hash1).as("misma clave, distinto hash (sal aleatoria)").isNotEqualTo(hash2);
        assertThat(passwordEncoder.matches(CLAVE, hash1)).isTrue();
        assertThat(passwordEncoder.matches("otraClave2026", hash1)).isFalse();
    }

    @Test
    @WithMockUser(username = "jefe", roles = Roles.JEFE_ADMINISTRATIVO)
    @DisplayName("PS-12.2 Al crear un usuario se guarda el hash BCrypt, no la contraseña, y la respuesta no la incluye")
    void altaGuardaHashYNoLoDevuelve() throws Exception {
        when(usuarioRepository.findByNombreUsuario("asesor2")).thenReturn(Optional.empty());
        when(usuarioRepository.findByCorreo("asesor2@genlogs.test")).thenReturn(Optional.empty());
        when(rolRepository.findById(1)).thenReturn(Optional.of(rolAsesor()));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> {
            Usuario u = inv.getArgument(0);
            u.setIdUsuario(10L);
            return u;
        });

        String json = mockMvc.perform(post("/api/usuarios").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoAlta(CLAVE)))
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        ArgumentCaptor<Usuario> guardado = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarioRepository).save(guardado.capture());
        String hash = guardado.getValue().getPasswordHash();

        assertThat(hash).isNotEqualTo(CLAVE).matches(PATRON_BCRYPT);
        assertThat(passwordEncoder.matches(CLAVE, hash)).isTrue();

        assertThat(json).contains("asesor2")
                .doesNotContain(CLAVE)
                .doesNotContain(hash)
                .doesNotContainIgnoringCase("password");
    }

    // ------------------------------------------------------------------
    // 2. La API no expone contraseñas ni hashes
    // ------------------------------------------------------------------

    @Test
    @WithMockUser(username = "jefe", roles = Roles.JEFE_ADMINISTRATIVO)
    @DisplayName("PS-12.3 La lista de usuarios y la consulta por id no devuelven el hash de la contraseña")
    void consultasSinHash() throws Exception {
        Usuario a = usuarioGuardado(1L, "asesor1");
        Usuario b = usuarioGuardado(2L, "contador1");
        when(usuarioRepository.findByStatus("A")).thenReturn(List.of(a, b));
        when(usuarioRepository.findById(1L)).thenReturn(Optional.of(a));

        String lista = mockMvc.perform(get("/api/usuarios")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String uno = mockMvc.perform(get("/api/usuarios/1")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        for (String json : List.of(lista, uno)) {
            assertThat(json).contains("asesor1")
                    .doesNotContain(a.getPasswordHash())
                    .doesNotContain("$2a$")
                    .doesNotContainIgnoringCase("password")
                    .doesNotContainIgnoringCase("hash");
        }
        assertThat(lista).doesNotContain(b.getPasswordHash());
    }

    @Test
    @DisplayName("PS-12.4 Las respuestas de usuario y de login no tienen ningún campo de contraseña")
    void dtosSinCamposDeContrasena() {
        for (Class<?> dto : List.of(UsuarioResponse.class, LoginResponse.class)) {
            List<String> campos = Arrays.stream(dto.getDeclaredFields()).map(Field::getName).toList();
            assertThat(campos).as(dto.getSimpleName())
                    .noneMatch(c -> c.toLowerCase().contains("password") || c.toLowerCase().contains("hash"));
        }
        assertThat(Arrays.stream(LoginResponse.class.getDeclaredFields()).map(Field::getName))
                .containsExactlyInAnyOrder("token", "nombreUsuario", "nombreRol");
    }

    // ------------------------------------------------------------------
    // 3. Política de contraseña
    // ------------------------------------------------------------------

    @Test
    @WithMockUser(username = "jefe", roles = Roles.JEFE_ADMINISTRATIVO)
    @DisplayName("PS-12.5 Una contraseña de menos de 8 caracteres se rechaza (400) y no se guarda nada")
    void contrasenaCorta() throws Exception {
        mockMvc.perform(post("/api/usuarios").contentType(MediaType.APPLICATION_JSON).content(cuerpoAlta("abc123")))
                .andExpect(status().isBadRequest());

        verify(usuarioRepository, never()).save(any());
    }

    // ------------------------------------------------------------------
    // 4. Claves fuera del código
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-12.6 Las claves de application.properties vienen de variables de entorno, sin valor escrito")
    void clavesDesdeVariablesDeEntorno() throws IOException {
        List<String> lineas = Files.readAllLines(Path.of("src/main/resources/application.properties"),
                StandardCharsets.UTF_8);
        String[] secretas = {"jwt.secret", "spring.datasource.url", "spring.datasource.username",
                "spring.datasource.password", "app.mail.brevo-api-key", "decolecta.api-key"};

        for (String clave : secretas) {
            String valor = lineas.stream()
                    .filter(l -> l.startsWith(clave + "="))
                    .map(l -> l.substring(clave.length() + 1).trim())
                    .findFirst().orElseThrow(() -> new AssertionError("Falta " + clave));
            // ${VARIABLE} o ${VARIABLE:} (sin valor por defecto)
            assertThat(valor).as(clave).matches("^\\$\\{[A-Z_]+:?}$");
        }
    }

    @Test
    @DisplayName("PS-12.7 No hay claves ni cadenas de conexión escritas en el código y .env no se sube a Git")
    void sinClavesEnElCodigo() throws IOException {
        String[] patrones = {"eyJhbGci", "BEGIN PRIVATE KEY", "postgresql://", "jdbc:postgresql://",
                "xkeysib-", "sk_live_", "pooler.supabase.com"};
        List<String> hallazgos = new ArrayList<>();
        try (Stream<Path> archivos = Files.walk(Path.of("src/main"))) {
            for (Path archivo : archivos.filter(Files::isRegularFile)
                    .filter(p -> p.toString().matches(".*\\.(java|properties|yml|yaml|sql)$")).toList()) {
                String contenido = Files.readString(archivo, StandardCharsets.ISO_8859_1);
                for (String patron : patrones) {
                    if (contenido.contains(patron)) {
                        hallazgos.add(archivo.getFileName() + " contiene " + patron);
                    }
                }
            }
        }
        assertThat(hallazgos).as("Claves escritas en el código").isEmpty();

        List<String> gitignore = Files.readAllLines(Path.of(".gitignore"), StandardCharsets.UTF_8);
        assertThat(gitignore).as(".gitignore").anyMatch(l -> l.trim().equals(".env"));
    }

    // ------------------------------------------------------------------
    // 5. Los errores no muestran detalles internos (fix/be-errores-sin-detalle-interno)
    // ------------------------------------------------------------------

    /** Controlador de prueba que provoca errores como los que podría dar el sistema real. */
    @RestController
    static class ErroresDePrueba {
        @GetMapping("/falla-interna")
        String fallaInterna() {
            throw new IllegalStateException("org.postgresql.util.PSQLException: ERROR: column \"password_hash\" "
                    + "of relation \"usuario\" does not exist at /app/BOOT-INF/classes/UsuarioService.java:57");
        }

        @GetMapping("/item/{id}")
        String item(@PathVariable Long id) {
            return "ok " + id;
        }

        @PostMapping("/datos")
        String datos(@RequestBody Map<String, Object> cuerpo) {
            return "ok";
        }
    }

    private MockMvc mvcConManejadorDeErrores() {
        return MockMvcBuilders.standaloneSetup(new ErroresDePrueba())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("PS-12.8 Un error 500 no muestra el mensaje interno: solo un aviso y un código de referencia")
    void error500SinDetalleInterno() throws Exception {
        String json = mvcConManejadorDeErrores().perform(get("/falla-interna"))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(json).contains("Ocurrió un error inesperado")
                .containsPattern("código [0-9A-F]{8}")
                .doesNotContain("PSQLException", "password_hash", "relation", "/app/", "BOOT-INF",
                        "IllegalStateException", ".java");
    }

    @Test
    @DisplayName("PS-12.9 Errores de la solicitud responden 4xx con un mensaje genérico, no 500")
    void erroresDeLaSolicitudSon4xx() throws Exception {
        MockMvc mvc = mvcConManejadorDeErrores();

        mvc.perform(get("/item/abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El valor del parámetro 'id' no es válido."));
        mvc.perform(post("/datos").contentType(MediaType.APPLICATION_JSON).content("{ esto no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Los datos enviados no tienen un formato válido."));
        mvc.perform(get("/ruta-que-no-existe")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("El recurso solicitado no existe."));
        mvc.perform(delete("/item/1")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.message").value("La operación no está permitida en esta ruta."));
    }
}
