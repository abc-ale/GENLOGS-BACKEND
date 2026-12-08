package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.AuthController;
import com.genlogs.app.controller.ClienteController;
import com.genlogs.app.controller.CotizacionController;
import com.genlogs.app.controller.ProductoController;
import com.genlogs.app.repository.CotizacionRepository;
import com.genlogs.app.repository.UsuarioRepository;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.service.AuthService;
import com.genlogs.app.service.ClienteService;
import com.genlogs.app.service.CotizacionDocumentoService;
import com.genlogs.app.service.CotizacionService;
import com.genlogs.app.service.MailService;
import com.genlogs.app.service.ProductoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-08 · Inyección SQL (prueba de seguridad).
 *
 * Objetivo: comprobar que el texto que escribe el usuario nunca se vuelve parte
 * del SQL. Se revisa en tres niveles:
 *  1. El código: ninguna consulta se arma concatenando texto; todas las @Query
 *     usan parámetros (:nombre) y no hay JDBC ni consultas dinámicas a mano.
 *  2. La API: los ataques típicos ("' OR '1'='1", "'; DROP TABLE ...;--") enviados
 *     al login, a los buscadores y a las rutas llegan a la capa de datos como texto
 *     literal, sin alterar la consulta ni provocar un error 500.
 *  3. El ordenamiento (sortBy): Spring Data rechaza un "ORDER BY" con SQL inyectado.
 *
 * La base de datos se simula; Hibernate envía los parámetros por separado al
 * driver de PostgreSQL (PreparedStatement), por eso un texto malicioso no se ejecuta.
 */
@WebMvcTest(
        controllers = {AuthController.class, ProductoController.class, CotizacionController.class, ClienteController.class},
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class,
        JwtAuthenticationFilter.class, AuthService.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "app.frontend-url=http://localhost:5173",
        "app.security.max-intentos-fallidos=5"
})
class Ps08InyeccionSqlTest {

    /** Ataques clásicos de inyección SQL. */
    private static final String[] ATAQUES = {
            "' OR '1'='1",
            "' OR 1=1--",
            "admin'--",
            "'; DROP TABLE usuario;--",
            "1' UNION SELECT nombre_usuario, password_hash FROM usuario--"
    };

    @Autowired private MockMvc mockMvc;

    @MockitoBean private JwtUtil jwtUtil;
    @MockitoBean private CustomUserDetailsService userDetailsService;
    @MockitoBean private UsuarioRepository usuarioRepository;
    @MockitoBean private MailService mailService;
    @MockitoBean private ProductoService productoService;
    @MockitoBean private CotizacionService cotizacionService;
    @MockitoBean private CotizacionDocumentoService cotizacionDocumentoService;
    @MockitoBean private ClienteService clienteService;

    @BeforeEach
    void preparar() {
        // Ningún usuario se llama como un ataque: la autenticación real lo rechaza.
        when(userDetailsService.loadUserByUsername(anyString()))
                .thenThrow(new UsernameNotFoundException("no existe"));
    }

    // ------------------------------------------------------------------
    // 1. Revisión del código
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-08.1 Ninguna clase arma SQL a mano (sin JDBC, Statement ni createQuery/createNativeQuery)")
    void sinSqlArmadoAMano() throws IOException {
        List<String> hallazgos = new ArrayList<>();
        try (Stream<Path> archivos = Files.walk(Path.of("src/main/java"))) {
            for (Path archivo : archivos.filter(p -> p.toString().endsWith(".java")).toList()) {
                String codigo = Files.readString(archivo, StandardCharsets.UTF_8);
                for (String riesgo : new String[] {"JdbcTemplate", "java.sql.Statement", "createStatement(",
                        "executeQuery(", "createQuery(", "createNativeQuery("}) {
                    if (codigo.contains(riesgo)) {
                        hallazgos.add(archivo.getFileName() + " usa " + riesgo);
                    }
                }
            }
        }
        assertThat(hallazgos).as("Consultas armadas a mano").isEmpty();
    }

    @Test
    @DisplayName("PS-08.2 Todas las @Query de los repositorios usan parámetros, sin SpEL ni parámetros entre comillas")
    void consultasParametrizadas() throws IOException, ClassNotFoundException {
        List<String> hallazgos = new ArrayList<>();
        int revisadas = 0;
        try (Stream<Path> archivos = Files.walk(Path.of("src/main/java/com/genlogs/app/repository"))) {
            for (Path archivo : archivos.filter(p -> p.toString().endsWith(".java")).toList()) {
                String nombre = archivo.getFileName().toString().replace(".java", "");
                Class<?> repositorio = Class.forName("com.genlogs.app.repository." + nombre);
                for (Method metodo : repositorio.getDeclaredMethods()) {
                    Query query = metodo.getAnnotation(Query.class);
                    if (query == null) {
                        continue;
                    }
                    revisadas++;
                    String sql = query.value();
                    String donde = nombre + "." + metodo.getName();
                    if (sql.contains("#{")) {
                        hallazgos.add(donde + ": usa una expresión SpEL");
                    }
                    if (parametroDentroDeComillas(sql)) {
                        hallazgos.add(donde + ": tiene un parámetro dentro de comillas");
                    }
                }
            }
        }
        assertThat(revisadas).as("@Query revisadas").isGreaterThan(0);
        assertThat(hallazgos).isEmpty();
    }

    /** True si algún texto entre comillas simples ('...') contiene un parámetro como :nombre. */
    private static boolean parametroDentroDeComillas(String sql) {
        String[] tramos = sql.split("'", -1);
        for (int i = 1; i < tramos.length; i += 2) {
            if (tramos[i].matches("(?s).*(?<!:):[A-Za-z_]\\w*.*")) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("PS-08.2b Control: la revisión detecta un parámetro metido entre comillas")
    void detectorDeComillas() {
        assertThat(parametroDentroDeComillas("SELECT u FROM Usuario u WHERE u.nombre = ':nombre'")).isTrue();
        assertThat(parametroDentroDeComillas("SELECT u FROM Usuario u WHERE u.status = 'A' AND u.nombre = :nombre"))
                .isFalse();
    }

    // ------------------------------------------------------------------
    // 2. Ataques a través de la API
    // ------------------------------------------------------------------

    @ParameterizedTest(name = "Login con usuario \"{0}\"")
    @ValueSource(strings = {
            "' OR '1'='1",
            "' OR 1=1--",
            "admin'--",
            "'; DROP TABLE usuario;--",
            "1' UNION SELECT nombre_usuario, password_hash FROM usuario--"
    })
    @DisplayName("PS-08.3 Login: el ataque en el usuario no da acceso y llega a la base como texto literal")
    void loginConInyeccion(String ataque) throws Exception {
        String json = "{\"nombreUsuario\":\"" + ataque.replace("\"", "\\\"") + "\",\"password\":\"' OR '1'='1\"}";

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Usuario o contraseña incorrectos"))
                .andExpect(jsonPath("$.token").doesNotExist());

        verify(usuarioRepository).findByNombreUsuario(ataque);
        verify(jwtUtil, never()).generarToken(any());
    }

    @Test
    @WithMockUser(roles = "ASESOR_COMERCIAL")
    @DisplayName("PS-08.4 Buscadores de productos: el ataque se trata como texto de búsqueda")
    void buscadoresDeProductos() throws Exception {
        for (String ataque : ATAQUES) {
            mockMvc.perform(get("/api/productos/buscar").param("nombre", ataque))
                    .andExpect(status().isOk());
            verify(productoService).buscarPorNombre(ataque);

            mockMvc.perform(get("/api/productos").param("nombre", ataque).param("codigo", ataque))
                    .andExpect(status().isOk());
            verify(productoService).listarPaginado(eq(ataque), eq(ataque), any(), any(), eq(0), eq(12),
                    eq("codigo-asc"));
        }
    }

    @Test
    @DisplayName("PS-08.4b El selector de orden de productos no deja meter SQL: un valor desconocido usa el orden por defecto")
    void ordenDeProductosConInyeccion() throws Exception {
        for (String ataque : ATAQUES) {
            org.springframework.data.domain.Sort orden =
                    org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                            com.genlogs.app.service.ProductoService.class, "ordenDe", ataque);
            assertThat(orden.toString()).as(ataque).isEqualTo("codigoProducto: ASC,idProducto: ASC");
        }
    }

    @Test
    @WithMockUser(roles = "ASESOR_COMERCIAL")
    @DisplayName("PS-08.5 Rutas con código o documento: el ataque llega como texto literal")
    void rutasConTexto() throws Exception {
        for (String ataque : ATAQUES) {
            int cotizacion = mockMvc.perform(get("/api/cotizaciones/codigo/{codigo}", ataque))
                    .andReturn().getResponse().getStatus();
            int cliente = mockMvc.perform(get("/api/clientes/documento/{doc}", ataque))
                    .andReturn().getResponse().getStatus();

            if (ataque.contains(";")) {
                // El firewall de Spring Security rechaza el ";" en la URL antes del controlador.
                assertThat(cotizacion).as("cotización con %s", ataque).isEqualTo(400);
                assertThat(cliente).as("cliente con %s", ataque).isEqualTo(400);
                verify(cotizacionService, never()).buscarPorCodigo(ataque);
                verify(clienteService, never()).buscarPorDocumento(ataque);
            } else {
                assertThat(cotizacion).as("cotización con %s", ataque).isEqualTo(200);
                assertThat(cliente).as("cliente con %s", ataque).isEqualTo(200);
                verify(cotizacionService).buscarPorCodigo(ataque);
                verify(clienteService).buscarPorDocumento(ataque);
            }
        }
    }

    // ------------------------------------------------------------------
    // 3. Ordenamiento (ORDER BY)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-08.6 Un ORDER BY con SQL inyectado en sortBy se rechaza antes de llegar a la base")
    void ordenamientoConInyeccion() throws NoSuchMethodException {
        String jpql = CotizacionRepository.class
                .getMethod("buscarPaginado", String.class, Long.class, String.class, Pageable.class)
                .getAnnotation(Query.class).value();

        // Control: una propiedad normal sí se acepta.
        assertThat(QueryUtils.applySorting(jpql, Sort.by("fechaCotizacion"), "c"))
                .contains("order by c.fechaCotizacion");

        for (String ataque : new String[] {
                "fechaCotizacion; DROP TABLE cotizacion",
                "(SELECT password_hash FROM usuario LIMIT 1)",
                "fechaCotizacion--"}) {
            assertThatThrownBy(() -> QueryUtils.applySorting(jpql, Sort.by(ataque), "c"))
                    .as("sortBy = %s", ataque)
                    .isInstanceOf(InvalidDataAccessApiUsageException.class);
        }
    }

    @Test
    @WithMockUser(roles = "ASESOR_COMERCIAL")
    @DisplayName("PS-08.7 Un sortDir con SQL inyectado responde 400 y no llega a consultar la base")
    void direccionDeOrdenConInyeccion() throws Exception {
        mockMvc.perform(get("/api/cotizaciones").param("sortDir", "DESC; DROP TABLE cotizacion"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El orden debe ser ASC o DESC."));

        verify(cotizacionService, never()).listar(any(), any(), any(), any(Pageable.class));
    }

    @Test
    @WithMockUser(roles = "ASESOR_COMERCIAL")
    @DisplayName("PS-08.8 Un sortBy con SQL inyectado responde 400 y no llega a consultar la base")
    void campoDeOrdenConInyeccion() throws Exception {
        for (String ataque : new String[] {"fechaCotizacion, (SELECT 1)", "fechaCotizacion--", "1=1",
                "(SELECT password_hash FROM usuario)"}) {
            mockMvc.perform(get("/api/cotizaciones").param("sortBy", ataque))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("El campo de ordenamiento no es válido."));
        }
        verify(cotizacionService, never()).listar(any(), any(), any(), any(Pageable.class));
    }

    @Test
    @WithMockUser(roles = "ASESOR_COMERCIAL")
    @DisplayName("PS-08.9 Control: un ordenamiento válido sí consulta (asc y desc, en minúsculas o mayúsculas)")
    void ordenamientoValido() throws Exception {
        for (String dir : new String[] {"ASC", "desc"}) {
            mockMvc.perform(get("/api/cotizaciones").param("sortBy", "fechaCotizacion").param("sortDir", dir))
                    .andExpect(status().isOk());
        }
        verify(cotizacionService, org.mockito.Mockito.times(2)).listar(any(), any(), any(), any(Pageable.class));
    }
}
