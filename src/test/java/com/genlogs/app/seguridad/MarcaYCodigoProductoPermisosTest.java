package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.CatalogoProductoController;
import com.genlogs.app.controller.ProductoController;
import com.genlogs.app.dto.MarcaResponse;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.MethodSecurityConfig;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.CatalogoProductoService;
import com.genlogs.app.service.ProductoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Registrar una marca (POST /api/catalogo-productos/marcas) es solo del Jefe
 * Administrativo, igual que crear productos. El código siguiente
 * (GET /api/productos/siguiente-codigo) es una consulta: la ven los 3 roles.
 */
@WebMvcTest(
        controllers = {CatalogoProductoController.class, ProductoController.class},
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class, JwtAuthenticationFilter.class,
        JwtUtil.class, MethodSecurityConfig.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "jwt.secret=" + MarcaYCodigoProductoPermisosTest.CLAVE_SERVIDOR,
        "jwt.expiration=86400000"
})
class MarcaYCodigoProductoPermisosTest {

    static final String CLAVE_SERVIDOR = "clave-de-prueba-del-servidor-genlogs-marcas-0123456789";
    private static final String MARCA = "{\"nombreMarca\":\"Timken\",\"idPais\":1}";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;

    @MockitoBean private CatalogoProductoService catalogoProductoService;
    @MockitoBean private ProductoService productoService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private static UserDetails deLaBase(String nombre, String rol) {
        return User.builder().username(nombre).password("$2a$10$hashDePrueba").roles(rol).build();
    }

    @BeforeEach
    void preparar() {
        when(userDetailsService.loadUserByUsername("jefe1")).thenReturn(deLaBase("jefe1", Roles.JEFE_ADMINISTRATIVO));
        when(userDetailsService.loadUserByUsername("asesor1")).thenReturn(deLaBase("asesor1", Roles.ASESOR_COMERCIAL));
        when(userDetailsService.loadUserByUsername("contador1")).thenReturn(deLaBase("contador1", Roles.CONTADOR_GENERAL));
        when(catalogoProductoService.registrarMarca(any())).thenReturn(
                MarcaResponse.builder().idMarca(77).nombreMarca("Timken").pais("Perú").build());
        when(productoService.siguienteCodigo()).thenReturn("PRD-00431");
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private ResultActions como(String usuario, MockHttpServletRequestBuilder peticion) throws Exception {
        String token = jwtUtil.generarToken(userDetailsService.loadUserByUsername(usuario));
        return mockMvc.perform(peticion.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder nuevaMarca(String cuerpo) {
        return post("/api/catalogo-productos/marcas").contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    @Test
    @DisplayName("El Jefe Administrativo registra una marca (201)")
    void jefeRegistraMarca() throws Exception {
        como("jefe1", nuevaMarca(MARCA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.idMarca").value(77))
                .andExpect(jsonPath("$.nombreMarca").value("Timken"));
    }

    @Test
    @DisplayName("El Asesor y el Contador no pueden registrar marcas (403)")
    void otrosRolesNoRegistran() throws Exception {
        como("asesor1", nuevaMarca(MARCA)).andExpect(status().isForbidden());
        como("contador1", nuevaMarca(MARCA)).andExpect(status().isForbidden());
        verifyNoInteractions(catalogoProductoService);
    }

    @Test
    @DisplayName("Sin nombre o sin país responde 400 sin guardar")
    void datosInvalidos() throws Exception {
        como("jefe1", nuevaMarca("{\"nombreMarca\":\"\",\"idPais\":1}")).andExpect(status().isBadRequest());
        como("jefe1", nuevaMarca("{\"nombreMarca\":\"Timken\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(catalogoProductoService);
    }

    @Test
    @DisplayName("Sin token responde 401")
    void sinToken() throws Exception {
        mockMvc.perform(nuevaMarca(MARCA)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/productos/siguiente-codigo")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("El siguiente código se consulta con sesión y responde PRD-00431")
    void siguienteCodigo() throws Exception {
        como("jefe1", get("/api/productos/siguiente-codigo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigoProducto").value("PRD-00431"));
    }
}
