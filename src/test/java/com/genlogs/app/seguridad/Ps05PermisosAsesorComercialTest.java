package com.genlogs.app.seguridad;

import com.genlogs.app.config.CorsConfig;
import com.genlogs.app.config.PasswordEncoderConfig;
import com.genlogs.app.config.SecurityConfig;
import com.genlogs.app.config.WebStorageConfig;
import com.genlogs.app.security.CustomUserDetailsService;
import com.genlogs.app.security.JwtAuthenticationFilter;
import com.genlogs.app.security.JwtUtil;
import com.genlogs.app.security.Roles;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PS-05 · Permisos del Asesor Comercial (prueba de seguridad, RF-31).
 *
 * Objetivo: comprobar que un usuario con el rol ASESOR_COMERCIAL puede hacer
 * su trabajo (clientes, contactos, empresas mineras, servicios, cotizaciones y
 * sus adjuntos, y consultar catálogos) y que el backend le responde 403 en lo
 * que no le corresponde: usuarios y roles, catálogos maestros, productos y
 * proveedores, órdenes de compra, facturación, reportes y dashboard.
 *
 * Los permisos se definen por ruta y método en SecurityConfig y se aplican antes
 * de llegar al controlador. Por eso se usa la configuración de seguridad real con
 * un controlador de prueba que responde 200 en cualquier ruta /api/**: si la
 * respuesta es 200, la seguridad dejó pasar la petición; si es 403, la bloqueó.
 */
@WebMvcTest(
        controllers = Ps05PermisosAsesorComercialTest.CualquierRuta.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class, JwtAuthenticationFilter.class,
        Ps05PermisosAsesorComercialTest.CualquierRuta.class})
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:5173")
@WithMockUser(username = "asesor1", roles = Roles.ASESOR_COMERCIAL)
class Ps05PermisosAsesorComercialTest {

    /** Responde 200 a cualquier método y ruta: solo se mide lo que decide la seguridad. */
    @RestController
    public static class CualquierRuta {
        @RequestMapping("/api/**")
        public String responder() {
            return "ok";
        }
    }

    @Autowired private MockMvc mockMvc;

    @MockitoBean private JwtUtil jwtUtil;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private int estado(String metodo, String ruta) throws Exception {
        return mockMvc.perform(request(HttpMethod.valueOf(metodo), ruta)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getStatus();
    }

    @ParameterizedTest(name = "{0} {1} → 200  ({2})")
    @CsvSource(delimiter = '|', textBlock = """
            GET    | /api/clientes                             | CU-04 consultar clientes
            POST   | /api/clientes                             | CU-04 registrar cliente
            PUT    | /api/clientes/1                           | CU-04 editar cliente
            POST   | /api/terceros                             | CU-05 registrar contacto / tercero
            PUT    | /api/terceros/1                           | CU-05 editar contacto / tercero
            POST   | /api/empresas-mineras                     | CU-06 registrar empresa minera
            PUT    | /api/empresas-mineras/1                   | CU-06 editar empresa minera
            GET    | /api/servicios                            | CU-13 consultar servicios
            POST   | /api/servicios                            | CU-13 registrar servicio
            PUT    | /api/servicios/1                          | CU-13 editar servicio
            GET    | /api/cotizaciones                         | CU-15 consultar cotizaciones
            POST   | /api/cotizaciones                         | CU-15 registrar cotización
            PUT    | /api/cotizaciones/1                       | CU-15 editar cotización en Borrador
            PATCH  | /api/cotizaciones/1/estado                | CU-16 cambiar estado de la cotización
            POST   | /api/cotizaciones/1/enviar                | CU-18 enviar cotización
            POST   | /api/cotizaciones/1/adjuntos              | CU-19 adjuntar archivo
            DELETE | /api/cotizaciones/1/adjuntos/2            | CU-19 quitar adjunto
            POST   | /api/archivos/upload                      | CU-19 subir archivo
            GET    | /api/productos                            | consultar productos para cotizar
            GET    | /api/catalogos/monedas                    | catálogos de los formularios
            GET    | /api/estados-cotizacion                   | catálogos de los formularios
            """)
    @DisplayName("PS-05.1 El Asesor Comercial puede hacer su trabajo")
    void permitido(String metodo, String ruta, String motivo) throws Exception {
        org.assertj.core.api.Assertions.assertThat(estado(metodo, ruta)).as(motivo).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0} {1} → 403  ({2})")
    @CsvSource(delimiter = '|', textBlock = """
            GET    | /api/usuarios                             | CU-03 usuarios: solo Jefe Administrativo
            POST   | /api/usuarios                             | CU-03 crear usuario
            DELETE | /api/usuarios/1                           | CU-03 eliminar usuario
            GET    | /api/roles                                | CU-03 lista de roles
            POST   | /api/catalogos/monedas                    | CU-14 modificar catálogos maestros
            PUT    | /api/estados-cotizacion/1                 | CU-14 modificar catálogos maestros
            POST   | /api/productos                            | CU-09 registrar producto: Jefe
            PUT    | /api/productos/1                          | CU-09 editar producto
            DELETE | /api/productos/1                          | CU-09 desactivar producto
            POST   | /api/productos/carga-masiva               | CU-10 carga masiva de productos
            POST   | /api/proveedores                          | CU-08 registrar proveedor
            POST   | /api/ordenes-compra                       | CU-20 registrar orden de compra: Jefe
            PATCH  | /api/ordenes-compra/1/estado              | CU-21 cambiar estado de la orden
            GET    | /api/facturacion                          | CU-25 consultar facturación: Jefe y Contador
            POST   | /api/facturacion                          | CU-23 registrar factura: Contador
            POST   | /api/reportes/generar                     | CU-26 generar reportes: Jefe y Contador
            GET    | /api/dashboard/indicadores                | CU-27 indicadores: Jefe y Contador
            POST   | /api/ruta-no-prevista                     | operación no prevista: solo Jefe
            """)
    @DisplayName("PS-05.2 El Asesor Comercial recibe 403 en lo que no le corresponde")
    void prohibido(String metodo, String ruta, String motivo) throws Exception {
        org.assertj.core.api.Assertions.assertThat(estado(metodo, ruta)).as(motivo).isEqualTo(403);
    }
}
