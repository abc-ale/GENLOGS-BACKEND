package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.UsuarioController;
import com.genlogs.app.dto.UsuarioRequest;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.MethodSecurityConfig;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.UsuarioService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-07 · Escalada de privilegios (prueba de seguridad).
 *
 * Objetivo: comprobar que un usuario sin el rol JEFE_ADMINISTRATIVO no puede
 * darse más permisos: ni crear usuarios, ni cambiarse (o cambiar a otro) el rol,
 * ni desbloquear, editar o desactivar cuentas, llamando directamente a la API.
 * Tampoco sirve agregar el rol en el token, en un encabezado o en la URL: el rol
 * siempre se lee de la base de datos. Además, UsuarioController tiene una segunda
 * barrera (@PreAuthorize) por si una regla de URL fallara.
 *
 * Se usan tokens JWT reales firmados por el servidor y la configuración de
 * seguridad real; el rol de cada usuario lo devuelve CustomUserDetailsService
 * (simulado), como si viniera de la tabla usuario.
 *
 * Cuenta bloqueada o inactiva (corregido en fix/be-token-usuario-bloqueado): si un
 * administrador bloquea o desactiva una cuenta DESPUÉS de que el usuario inició
 * sesión, su token deja de servir de inmediato (401) en lugar de seguir activo
 * hasta que vence (24 h).
 */
@WebMvcTest(
        controllers = UsuarioController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class, JwtAuthenticationFilter.class,
        JwtUtil.class, MethodSecurityConfig.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "jwt.secret=" + Ps07EscaladaPrivilegiosTest.CLAVE_SERVIDOR,
        "jwt.expiration=86400000"
})
class Ps07EscaladaPrivilegiosTest {

    static final String CLAVE_SERVIDOR = "clave-de-prueba-del-servidor-genlogs-ps07-0123456789";
    private static final int ID_ROL_JEFE = 1;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UsuarioController usuarioController;

    @MockitoBean private UsuarioService usuarioService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    /** Usuario como lo carga CustomUserDetailsService desde la tabla usuario. */
    private static UserDetails deLaBase(String nombre, String rol, boolean bloqueado, boolean inactivo) {
        return User.builder().username(nombre).password("$2a$10$hashDePrueba").roles(rol)
                .accountLocked(bloqueado).disabled(inactivo).build();
    }

    @BeforeEach
    void preparar() {
        when(userDetailsService.loadUserByUsername("asesor1"))
                .thenReturn(deLaBase("asesor1", Roles.ASESOR_COMERCIAL, false, false));
        when(userDetailsService.loadUserByUsername("contador1"))
                .thenReturn(deLaBase("contador1", Roles.CONTADOR_GENERAL, false, false));
        when(userDetailsService.loadUserByUsername("jefe1"))
                .thenReturn(deLaBase("jefe1", Roles.JEFE_ADMINISTRATIVO, false, false));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private String token(String usuario) {
        return jwtUtil.generarToken(userDetailsService.loadUserByUsername(usuario));
    }

    private ResultActions como(String usuario, MockHttpServletRequestBuilder peticion) throws Exception {
        return mockMvc.perform(peticion.header("Authorization", "Bearer " + token(usuario)));
    }

    /** Datos válidos de un usuario con el rol de Jefe Administrativo. */
    private static String cuerpoConRolJefe(String nombreUsuario) {
        return "{\"idRol\":" + ID_ROL_JEFE + ",\"nombreUsuario\":\"" + nombreUsuario + "\","
                + "\"nombres\":\"Nombre de Prueba\",\"correo\":\"" + nombreUsuario + "@genlogs.test\","
                + "\"password\":\"ClaveSegura2026\"}";
    }

    private void intentosDeEscalada(String usuario) throws Exception {
        // Darse el rol de Jefe a sí mismo (id 10 = su propia cuenta) o crearse una cuenta de Jefe.
        como(usuario, put("/api/usuarios/10").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoConRolJefe(usuario))).andExpect(status().isForbidden());
        como(usuario, post("/api/usuarios").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoConRolJefe("nuevo_jefe"))).andExpect(status().isForbidden());
        // Desbloquearse o bloquear a otros, desactivar cuentas, ver usuarios y roles.
        como(usuario, patch("/api/usuarios/10/bloqueo").param("bloqueado", "false")).andExpect(status().isForbidden());
        como(usuario, patch("/api/usuarios/1/bloqueo").param("bloqueado", "true")).andExpect(status().isForbidden());
        como(usuario, delete("/api/usuarios/1")).andExpect(status().isForbidden());
        como(usuario, get("/api/usuarios")).andExpect(status().isForbidden());
        como(usuario, get("/api/roles")).andExpect(status().isForbidden());

        verifyNoInteractions(usuarioService);
    }

    // ------------------------------------------------------------------
    // 1. Intentos por la API
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-07.1 El Asesor Comercial no puede darse el rol de Jefe, crear usuarios ni desbloquearse (403)")
    void asesorNoEscala() throws Exception {
        intentosDeEscalada("asesor1");
    }

    @Test
    @DisplayName("PS-07.2 El Contador General tampoco puede escalar privilegios (403)")
    void contadorNoEscala() throws Exception {
        intentosDeEscalada("contador1");
    }

    @Test
    @DisplayName("PS-07.3 Control: el Jefe Administrativo sí puede administrar usuarios y roles")
    void jefeSiAdministra() throws Exception {
        como("jefe1", get("/api/usuarios")).andExpect(status().isOk());
        como("jefe1", put("/api/usuarios/10").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoConRolJefe("asesor1"))).andExpect(status().isOk());
        como("jefe1", patch("/api/usuarios/10/bloqueo").param("bloqueado", "true")).andExpect(status().isOk());

        verify(usuarioService).listarTodos();
        verify(usuarioService).actualizar(anyLong(), any(UsuarioRequest.class));
        verify(usuarioService).cambiarBloqueo(anyLong(), anyBoolean());
    }

    // ------------------------------------------------------------------
    // 2. El rol no se puede "declarar": siempre se lee de la base de datos
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-07.4 Un token con el rol de Jefe agregado en sus datos no da más permisos")
    void rolEnElToken() throws Exception {
        // Aun firmado con la clave del servidor (el peor caso), el rol del token se ignora.
        String tokenConRol = Jwts.builder()
                .subject("asesor1")
                .claims(Map.of("rol", "JEFE_ADMINISTRATIVO",
                        "roles", List.of("ROLE_JEFE_ADMINISTRATIVO"),
                        "authorities", List.of("ROLE_JEFE_ADMINISTRATIVO")))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000L))
                .signWith(Keys.hmacShaKeyFor(CLAVE_SERVIDOR.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenConRol))
                .andExpect(status().isForbidden());
        verifyNoInteractions(usuarioService);
    }

    @Test
    @DisplayName("PS-07.5 Declarar el rol en un encabezado o en la URL no da más permisos")
    void rolEnEncabezadoOUrl() throws Exception {
        como("asesor1", get("/api/usuarios")
                .header("X-Role", "JEFE_ADMINISTRATIVO")
                .header("X-User-Role", "ROLE_JEFE_ADMINISTRATIVO")
                .param("rol", "JEFE_ADMINISTRATIVO")
                .param("role", "ROLE_JEFE_ADMINISTRATIVO"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(usuarioService);
    }

    // ------------------------------------------------------------------
    // 3. Segunda barrera: @PreAuthorize en UsuarioController
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-07.6 Aunque una regla de URL fallara, UsuarioController exige el rol de Jefe (@PreAuthorize)")
    void segundaBarrera() {
        for (String rol : new String[] {Roles.ASESOR_COMERCIAL, Roles.CONTADOR_GENERAL}) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    "usuario", null, List.of(new SimpleGrantedAuthority("ROLE_" + rol))));

            assertThatThrownBy(() -> usuarioController.listar()).as(rol).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> usuarioController.cambiarBloqueo(10L, false)).as(rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> usuarioController.desactivar(1L)).as(rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(usuarioService);

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "jefe1", null, List.of(new SimpleGrantedAuthority("ROLE_" + Roles.JEFE_ADMINISTRATIVO))));
        usuarioController.listar();
        verify(usuarioService).listarTodos();
    }

    // ------------------------------------------------------------------
    // 4. Cuenta bloqueada o desactivada (corregido en fix/be-token-usuario-bloqueado)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-07.7 Un usuario bloqueado o desactivado después de iniciar sesión pierde el acceso (401)")
    void usuarioBloqueadoPierdeElAcceso() throws Exception {
        String tokenDeAntes = token("jefe1");

        // Control: con la cuenta activa, el mismo token funciona.
        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenDeAntes))
                .andExpect(status().isOk());

        // El administrador lo bloquea: el token de antes deja de servir.
        when(userDetailsService.loadUserByUsername("jefe1"))
                .thenReturn(deLaBase("jefe1", Roles.JEFE_ADMINISTRATIVO, true, false));
        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenDeAntes))
                .andExpect(status().isUnauthorized());

        // El administrador lo desactiva: tampoco sirve.
        when(userDetailsService.loadUserByUsername("jefe1"))
                .thenReturn(deLaBase("jefe1", Roles.JEFE_ADMINISTRATIVO, false, true));
        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenDeAntes))
                .andExpect(status().isUnauthorized());

        verify(usuarioService, org.mockito.Mockito.times(1)).listarTodos();
    }

    @Test
    @DisplayName("PS-07.8 Al desbloquearlo, el usuario vuelve a tener acceso con su sesión")
    void usuarioDesbloqueadoRecuperaElAcceso() throws Exception {
        String tokenDeAntes = token("asesor1");

        when(userDetailsService.loadUserByUsername("asesor1"))
                .thenReturn(deLaBase("asesor1", Roles.ASESOR_COMERCIAL, true, false));
        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenDeAntes))
                .andExpect(status().isUnauthorized());

        when(userDetailsService.loadUserByUsername("asesor1"))
                .thenReturn(deLaBase("asesor1", Roles.ASESOR_COMERCIAL, false, false));
        // Ya autenticado de nuevo; /api/usuarios sigue siendo solo del Jefe, por eso 403 (no 401).
        mockMvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokenDeAntes))
                .andExpect(status().isForbidden());
    }
}
