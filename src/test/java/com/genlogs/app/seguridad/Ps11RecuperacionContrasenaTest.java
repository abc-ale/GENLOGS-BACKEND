package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.controller.AuthController;
import com.genlogs.app.model.Rol;
import com.genlogs.app.model.Usuario;
import com.genlogs.app.repository.UsuarioRepository;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.Roles;
import com.genlogs.app.service.AuthService;
import com.genlogs.app.service.MailService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-11 · Recuperación de contraseña (prueba de seguridad).
 *
 * Objetivo: comprobar que
 *  1. pedir el enlace no revela si un correo está registrado (misma respuesta siempre)
 *     y no se envía a usuarios inactivos o bloqueados;
 *  2. el enlace sirve una sola vez, vence a los 15 minutos y no se puede falsificar;
 *  3. un token de sesión no sirve como enlace de recuperación (ni al revés, ver PS-03);
 *  4. la nueva contraseña cumple la política y se guarda cifrada.
 *
 * Flujo real: AuthController + AuthService + JwtUtil reales; se simulan la base
 * de datos y el envío de correo (de donde se toma el enlace, como lo haría el usuario).
 */
@WebMvcTest(
        controllers = AuthController.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class,
        JwtAuthenticationFilter.class, JwtUtil.class, AuthService.class})
@TestPropertySource(properties = {
        "app.cors.allowed-origins=http://localhost:5173",
        "app.frontend-url=http://localhost:5173",
        "jwt.secret=" + Ps11RecuperacionContrasenaTest.CLAVE_SERVIDOR,
        "jwt.expiration=86400000"
})
class Ps11RecuperacionContrasenaTest {

    static final String CLAVE_SERVIDOR = "clave-de-prueba-del-servidor-genlogs-ps11-0123456789";
    private static final String CORREO = "asesor1@genlogs.test";
    private static final String CLAVE_ACTUAL = "ClaveActual2026";
    private static final String CLAVE_NUEVA = "ClaveNueva2026";
    private static final String MSG_GENERICO =
            "Si el correo está registrado, recibirás un enlace para cambiar tu contraseña.";
    private static final String MSG_ENLACE_INVALIDO =
            "El enlace venció o no es válido. Solicita uno nuevo desde el login.";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoBean private UsuarioRepository usuarioRepository;
    @MockitoBean private MailService mailService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private Usuario usuario;

    @BeforeEach
    void preparar() {
        Rol rol = new Rol();
        rol.setNombreRol(Roles.ASESOR_COMERCIAL);
        usuario = new Usuario();
        usuario.setNombreUsuario("asesor1");
        usuario.setNombres("Ana Torres");
        usuario.setCorreo(CORREO);
        usuario.setRol(rol);
        usuario.setPasswordHash(passwordEncoder.encode(CLAVE_ACTUAL));
        usuario.setBloqueado(false);
        usuario.setIntentosFallidos((short) 3);
        usuario.setStatus("A");

        when(usuarioRepository.findByCorreo(CORREO)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.findByCorreo("noexiste@genlogs.test")).thenReturn(Optional.empty());
        when(usuarioRepository.findByNombreUsuario("asesor1")).thenReturn(Optional.of(usuario));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ---------- utilidades ----------

    private ResultActions pedirEnlace(String correo) throws Exception {
        return mockMvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"correo\":\"" + correo + "\"}"));
    }

    private ResultActions validar(String token) throws Exception {
        return mockMvc.perform(post("/api/auth/validate-reset-token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
    }

    private ResultActions restablecer(String token, String nueva) throws Exception {
        return mockMvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"nuevaPassword\":\"" + nueva + "\"}"));
    }

    /** Pide el enlace y lo toma del correo "enviado", como haría el usuario. */
    private String tokenDelCorreo() throws Exception {
        pedirEnlace(CORREO).andExpect(status().isOk());
        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(mailService).enviarRecuperacion(any(), any(), enlace.capture());
        assertThat(enlace.getValue()).startsWith("http://localhost:5173/reset-password?token=");
        return enlace.getValue().substring(enlace.getValue().indexOf("token=") + "token=".length());
    }

    private static String huella(String passwordHash) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(passwordHash.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest).substring(0, 16);
    }

    // ------------------------------------------------------------------
    // 1. Solicitud del enlace
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-11.1 La respuesta es la misma exista o no el correo; solo se envía correo si existe")
    void noRevelaSiElCorreoExiste() throws Exception {
        String existe = pedirEnlace(CORREO).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String noExiste = pedirEnlace("noexiste@genlogs.test").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(existe).isEqualTo(noExiste).contains(MSG_GENERICO);
        verify(mailService).enviarRecuperacion(any(), any(), anyString());
    }

    @Test
    @DisplayName("PS-11.2 A un usuario bloqueado o inactivo no se le envía enlace (y la respuesta es la misma)")
    void usuarioBloqueadoOInactivo() throws Exception {
        usuario.setBloqueado(true);
        pedirEnlace(CORREO).andExpect(status().isOk()).andExpect(jsonPath("$.message").value(MSG_GENERICO));

        usuario.setBloqueado(false);
        usuario.setStatus("I");
        pedirEnlace(CORREO).andExpect(status().isOk()).andExpect(jsonPath("$.message").value(MSG_GENERICO));

        verify(mailService, never()).enviarRecuperacion(any(), any(), anyString());
    }

    // ------------------------------------------------------------------
    // 2. Uso del enlace
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-11.3 El enlace recibido es válido y vence en 15 minutos")
    void enlaceValidoPorQuinceMinutos() throws Exception {
        String token = tokenDelCorreo();

        long segundos = Long.parseLong(validar(token).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString().replaceAll("\\D", ""));
        assertThat(segundos).isBetween(14 * 60L, 15 * 60L);

        Claims claims = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(CLAVE_SERVIDOR.getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        long duracion = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        assertThat(duracion).isEqualTo(JwtUtil.RESET_EXPIRATION_MINUTES * 60_000L);
    }

    @Test
    @DisplayName("PS-11.4 Con el enlace se cambia la contraseña: se guarda cifrada y se reinician los intentos")
    void cambioDeContrasena() throws Exception {
        String token = tokenDelCorreo();

        restablecer(token, CLAVE_NUEVA).andExpect(status().isOk());

        assertThat(usuario.getPasswordHash()).isNotEqualTo(CLAVE_NUEVA);
        assertThat(passwordEncoder.matches(CLAVE_NUEVA, usuario.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches(CLAVE_ACTUAL, usuario.getPasswordHash())).isFalse();
        assertThat(usuario.getIntentosFallidos()).isEqualTo((short) 0);
    }

    @Test
    @DisplayName("PS-11.5 El enlace sirve una sola vez: después de usarlo se rechaza")
    void enlaceDeUnSoloUso() throws Exception {
        String token = tokenDelCorreo();
        restablecer(token, CLAVE_NUEVA).andExpect(status().isOk());

        validar(token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(MSG_ENLACE_INVALIDO));
        restablecer(token, "OtraClave2026").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(MSG_ENLACE_INVALIDO));
        assertThat(passwordEncoder.matches(CLAVE_NUEVA, usuario.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("PS-11.6 Un enlace vencido se rechaza aunque esté bien firmado")
    void enlaceVencido() throws Exception {
        long ahora = System.currentTimeMillis();
        String vencido = Jwts.builder()
                .subject("asesor1")
                .claim("purpose", "reset")
                .claim("ph", huella(usuario.getPasswordHash()))
                .issuedAt(new Date(ahora - 20 * 60_000L))
                .expiration(new Date(ahora - 5 * 60_000L))
                .signWith(Keys.hmacShaKeyFor(CLAVE_SERVIDOR.getBytes(StandardCharsets.UTF_8)))
                .compact();

        validar(vencido).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(MSG_ENLACE_INVALIDO));
        restablecer(vencido, CLAVE_NUEVA).andExpect(status().isBadRequest());
        assertThat(passwordEncoder.matches(CLAVE_ACTUAL, usuario.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("PS-11.7 Un enlace falsificado, alterado o de sesión no permite cambiar la contraseña")
    void enlacesFalsos() throws Exception {
        String valido = jwtUtil.generarTokenReset("asesor1", usuario.getPasswordHash());
        String deSesion = jwtUtil.generarToken(User.builder().username("asesor1")
                .password(usuario.getPasswordHash()).roles(Roles.ASESOR_COMERCIAL).build());
        String otraClave = Jwts.builder().subject("asesor1").claim("purpose", "reset")
                .claim("ph", huella(usuario.getPasswordHash()))
                .expiration(new Date(System.currentTimeMillis() + 600_000L))
                .signWith(Keys.hmacShaKeyFor("clave-del-atacante-genlogs-ps11-9876543210-abcdef"
                        .getBytes(StandardCharsets.UTF_8)))
                .compact();
        String firmaAlterada = valido.substring(0, valido.length() - 3)
                + (valido.endsWith("AAA") ? "BBB" : "AAA");

        for (String falso : new String[] {deSesion, otraClave, firmaAlterada, "abc.def.ghi", "no-es-un-token"}) {
            restablecer(falso, CLAVE_NUEVA).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(MSG_ENLACE_INVALIDO));
        }
        assertThat(passwordEncoder.matches(CLAVE_ACTUAL, usuario.getPasswordHash())).isTrue();
        verify(usuarioRepository, never()).save(any());
    }

    @Test
    @DisplayName("PS-11.8 Si el usuario fue bloqueado después de pedir el enlace, el enlace ya no sirve")
    void bloqueadoDespuesDePedirElEnlace() throws Exception {
        String token = tokenDelCorreo();
        usuario.setBloqueado(true);

        validar(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(MSG_ENLACE_INVALIDO));
    }

    // ------------------------------------------------------------------
    // 3. Política de la nueva contraseña
    // ------------------------------------------------------------------

    @Test
    @DisplayName("PS-11.9 La nueva contraseña debe tener 8 caracteres y ser distinta de la anterior")
    void politicaDeLaNuevaContrasena() throws Exception {
        String token = tokenDelCorreo();

        restablecer(token, "corta1").andExpect(status().isBadRequest());
        restablecer(token, CLAVE_ACTUAL).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("La nueva contraseña debe ser distinta a la anterior."));

        assertThat(passwordEncoder.matches(CLAVE_ACTUAL, usuario.getPasswordHash())).isTrue();
        verify(usuarioRepository, never()).save(any());
    }

    // ------------------------------------------------------------------
    // 4. El enlace no queda en los logs (fix/be-enlace-recuperacion-fuera-de-logs)
    // ------------------------------------------------------------------

    /** Ejecuta el envío con el MailService real (sin Brevo configurado) y devuelve lo que se escribió en los logs. */
    private static List<String> logsDelEnvio(boolean mostrarEnlaceEnLogs, String enlace) {
        MailService real = new MailService();
        ReflectionTestUtils.setField(real, "apiKey", "");
        ReflectionTestUtils.setField(real, "fromEmail", "");
        ReflectionTestUtils.setField(real, "fromName", "GenLogs");
        ReflectionTestUtils.setField(real, "mostrarEnlaceEnLogs", mostrarEnlaceEnLogs);

        Logger logger = (Logger) LoggerFactory.getLogger(MailService.class);
        ListAppender<ILoggingEvent> capturados = new ListAppender<>();
        capturados.start();
        logger.addAppender(capturados);
        try {
            real.enviarRecuperacion(CORREO, "Ana Torres", enlace);
        } finally {
            logger.detachAppender(capturados);
        }
        return capturados.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    @DisplayName("PS-11.10 Si el correo no está configurado, el enlace de recuperación NO se escribe en los logs")
    void enlaceFueraDeLosLogs() {
        String token = jwtUtil.generarTokenReset("asesor1", usuario.getPasswordHash());
        String enlace = "http://localhost:5173/reset-password?token=" + token;

        List<String> logs = logsDelEnvio(false, enlace);

        assertThat(logs).isNotEmpty().anyMatch(l -> l.contains("no se envió el correo de recuperación"));
        assertThat(logs).noneMatch(l -> l.contains(token) || l.contains("reset-password") || l.contains(CORREO));
    }

    @Test
    @DisplayName("PS-11.11 Control: solo con MOSTRAR_ENLACE_EN_LOGS=true (pruebas locales) se escribe el enlace")
    void enlaceEnLogsSoloEnPruebasLocales() {
        String enlace = "http://localhost:5173/reset-password?token=abc.def.ghi";

        assertThat(logsDelEnvio(true, enlace)).anyMatch(l -> l.contains("SOLO PRUEBAS LOCALES") && l.contains(enlace));
    }

    @Test
    @DisplayName("PS-11.12 Por defecto (y en Render) MOSTRAR_ENLACE_EN_LOGS está desactivado")
    void desactivadoPorDefecto() throws Exception {
        List<String> props = java.nio.file.Files.readAllLines(
                java.nio.file.Path.of("src/main/resources/application.properties"), StandardCharsets.UTF_8);
        assertThat(props).contains("app.mail.mostrar-enlace-en-logs=${MOSTRAR_ENLACE_EN_LOGS:false}");
    }
}
