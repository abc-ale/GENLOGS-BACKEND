package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.ProveedorController;
import com.genlogs.app.dto.ProveedorResponse;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.MethodSecurityConfig;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.ProveedorService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PUT /api/proveedores/{id}: solo el Jefe Administrativo edita proveedores (CU-08).
 * El Asesor Comercial y el Contador General reciben 403, sin token 401, y los
 * datos inválidos 400. Se usa la configuración de seguridad real con tokens JWT.
 */
@WebMvcTest(
        controllers = ProveedorController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class, JwtAuthenticationFilter.class,
        JwtUtil.class, MethodSecurityConfig.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "jwt.secret=" + EditarProveedorPermisosTest.CLAVE_SERVIDOR,
        "jwt.expiration=86400000"
})
class EditarProveedorPermisosTest {

    static final String CLAVE_SERVIDOR = "clave-de-prueba-del-servidor-genlogs-proveedor-0123456789";

    private static final String CUERPO_VALIDO = "{\"idTipoDocumento\":1,\"numeroDocumento\":\"20555666777\","
            + "\"razonSocial\":\"Repuestos del Sur SAC\",\"idDistrito\":7,\"direccion\":\"Jr. Los Andes 456\","
            + "\"telefono\":\"987654321\",\"correo\":\"ventas@repuestosdelsur.pe\"}";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;

    @MockitoBean private ProveedorService proveedorService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private static UserDetails deLaBase(String nombre, String rol) {
        return User.builder().username(nombre).password("$2a$10$hashDePrueba").roles(rol).build();
    }

    @BeforeEach
    void preparar() {
        when(userDetailsService.loadUserByUsername("jefe1")).thenReturn(deLaBase("jefe1", Roles.JEFE_ADMINISTRATIVO));
        when(userDetailsService.loadUserByUsername("asesor1")).thenReturn(deLaBase("asesor1", Roles.ASESOR_COMERCIAL));
        when(userDetailsService.loadUserByUsername("contador1")).thenReturn(deLaBase("contador1", Roles.CONTADOR_GENERAL));
        when(proveedorService.actualizar(eq(12L), any())).thenReturn(ProveedorResponse.builder()
                .idProveedor(12L).numeroDocumento("20555666777").razonSocial("Repuestos del Sur SAC").build());
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private ResultActions como(String usuario, MockHttpServletRequestBuilder peticion) throws Exception {
        String token = jwtUtil.generarToken(userDetailsService.loadUserByUsername(usuario));
        return mockMvc.perform(peticion.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder editar(String cuerpo) {
        return put("/api/proveedores/12").contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    @Test
    @DisplayName("El Jefe Administrativo edita el proveedor (200 con los datos actualizados)")
    void jefeEdita() throws Exception {
        como("jefe1", editar(CUERPO_VALIDO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idProveedor").value(12))
                .andExpect(jsonPath("$.razonSocial").value("Repuestos del Sur SAC"));

        verify(proveedorService).actualizar(eq(12L), any());
    }

    @Test
    @DisplayName("El Asesor Comercial no puede editar proveedores (403)")
    void asesorNoEdita() throws Exception {
        como("asesor1", editar(CUERPO_VALIDO)).andExpect(status().isForbidden());
        verifyNoInteractions(proveedorService);
    }

    @Test
    @DisplayName("El Contador General no puede editar proveedores (403)")
    void contadorNoEdita() throws Exception {
        como("contador1", editar(CUERPO_VALIDO)).andExpect(status().isForbidden());
        verifyNoInteractions(proveedorService);
    }

    @Test
    @DisplayName("Sin token responde 401")
    void sinToken() throws Exception {
        mockMvc.perform(editar(CUERPO_VALIDO)).andExpect(status().isUnauthorized());
        verifyNoInteractions(proveedorService);
    }

    @Test
    @DisplayName("Datos inválidos (sin razón social, correo mal escrito) responden 400 sin guardar")
    void datosInvalidos() throws Exception {
        String invalido = "{\"idTipoDocumento\":1,\"numeroDocumento\":\"20555666777\",\"razonSocial\":\"\","
                + "\"idDistrito\":7,\"correo\":\"no-es-correo\"}";
        como("jefe1", editar(invalido)).andExpect(status().isBadRequest());
        verifyNoInteractions(proveedorService);
    }
}
