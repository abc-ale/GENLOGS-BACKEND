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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * PS-06 · Permisos del Contador General (prueba de seguridad, RF-31).
 *
 * Objetivo: comprobar que un usuario con el rol CONTADOR_GENERAL puede hacer
 * su trabajo (registrar y consultar la facturación, su estado y su pago, generar
 * reportes, ver el dashboard y consultar los datos que necesita para facturar) y
 * que el backend le responde 403 en lo que no le corresponde: usuarios y roles,
 * clientes, contactos, empresas mineras, servicios, cotizaciones, subida de
 * archivos, productos, proveedores, órdenes de compra y catálogos maestros.
 *
 * Igual que PS-05: se usa la configuración de seguridad real con un controlador
 * de prueba que responde 200 en cualquier ruta /api/**; 200 = la seguridad dejó
 * pasar la petición, 403 = la bloqueó.
 */
@WebMvcTest(
        controllers = Ps06PermisosContadorGeneralTest.CualquierRuta.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = WebStorageConfig.class))
@Import({SecurityConfig.class, CorsConfig.class, PasswordEncoderConfig.class, JwtAuthenticationFilter.class,
        Ps06PermisosContadorGeneralTest.CualquierRuta.class})
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:5173")
@WithMockUser(username = "contador1", roles = Roles.CONTADOR_GENERAL)
class Ps06PermisosContadorGeneralTest {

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
            GET    | /api/facturacion                          | CU-25 consultar facturación
            GET    | /api/facturacion/1                        | CU-25 ver una factura
            GET    | /api/facturacion/1/detalle                | CU-25 detalle de la factura
            GET    | /api/facturacion/1/pdf                    | CU-25 descargar el PDF de la factura
            GET    | /api/facturacion/comprobante/F001/123     | CU-25 buscar por comprobante
            POST   | /api/facturacion                          | CU-23 registrar factura
            PATCH  | /api/facturacion/1/estado                 | CU-23 cambiar estado de la factura
            PATCH  | /api/facturacion/1/pago                   | CU-24 registrar el pago
            POST   | /api/reportes/generar                     | CU-26 generar reportes
            POST   | /api/reportes/vista-previa                | CU-26 vista previa del reporte
            GET    | /api/dashboard/indicadores                | CU-27 indicadores del tablero
            GET    | /api/dashboard/graficos/facturacion       | CU-27 gráfico de facturación
            GET    | /api/ordenes-compra                       | consultar la orden de compra a facturar
            GET    | /api/clientes                             | consultar el cliente a facturar
            GET    | /api/cotizaciones/1                       | consultar la cotización de origen
            GET    | /api/catalogos/monedas                    | catálogos de los formularios
            GET    | /api/tipos-comprobante                    | catálogos de los formularios
            """)
    @DisplayName("PS-06.1 El Contador General puede hacer su trabajo")
    void permitido(String metodo, String ruta, String motivo) throws Exception {
        assertThat(estado(metodo, ruta)).as(motivo).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0} {1} → 403  ({2})")
    @CsvSource(delimiter = '|', textBlock = """
            GET    | /api/usuarios                             | CU-03 usuarios: solo Jefe Administrativo
            POST   | /api/usuarios                             | CU-03 crear usuario
            GET    | /api/roles                                | CU-03 lista de roles
            POST   | /api/clientes                             | CU-04 registrar cliente: Asesor y Jefe
            PUT    | /api/clientes/1                           | CU-04 editar cliente
            POST   | /api/terceros                             | CU-05 registrar contacto
            POST   | /api/empresas-mineras                     | CU-06 registrar empresa minera: Asesor
            POST   | /api/servicios                            | CU-13 registrar servicio: Asesor
            POST   | /api/cotizaciones                         | CU-15 registrar cotización: Asesor
            PUT    | /api/cotizaciones/1                       | CU-15 editar cotización: Asesor
            PATCH  | /api/cotizaciones/1/estado                | CU-16 cambiar estado de la cotización
            POST   | /api/cotizaciones/1/enviar                | CU-18 enviar cotización
            POST   | /api/cotizaciones/1/adjuntos              | CU-19 adjuntar archivo a la cotización
            POST   | /api/archivos/upload                      | CU-19 subir archivos: Asesor y Jefe
            POST   | /api/productos                            | CU-09 registrar producto: Jefe
            POST   | /api/proveedores                          | CU-08 registrar proveedor: Jefe
            POST   | /api/ordenes-compra                       | CU-20 registrar orden de compra: Jefe
            PATCH  | /api/ordenes-compra/1/estado              | CU-21 cambiar estado de la orden
            POST   | /api/catalogos/tasas-igv                  | CU-14 modificar catálogos maestros: Jefe
            POST   | /api/ruta-no-prevista                     | operación no prevista: solo Jefe
            """)
    @DisplayName("PS-06.2 El Contador General recibe 403 en lo que no le corresponde")
    void prohibido(String metodo, String ruta, String motivo) throws Exception {
        assertThat(estado(metodo, ruta)).as(motivo).isEqualTo(403);
    }
}
