package com.genlogs.app.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter @Builder @NoArgsConstructor @AllArgsConstructor
public class CotizacionResponse {
    private Long idCotizacion;
    private String codigoCotizacion;
    private String clienteRazonSocial;
    private LocalDate fechaCotizacion;
    private LocalDate fechaValidez;
    private Integer plazoEntregaEstimadoDias;
    private String estado;          // descripción legible del estado
    private String estadoCodigo;    // código del estado, usado por CotizacionDocumentoService
    // Subtotal desde vw_cotizacion_totales; tributos con la tasa guardada en la cotización (RF-21, RF-37).
    private BigDecimal subtotal;
    /** Total de tributos (IGV + IPM). Se mantiene el nombre por compatibilidad con el frontend. */
    private BigDecimal igv;
    private BigDecimal total;
    // Desglose de tributos.
    private BigDecimal porcentajeIgv;
    private BigDecimal porcentajeIpm;
    private BigDecimal tasaTotal;
    private BigDecimal montoIgv;
    private BigDecimal montoIpm;
    private String moneda;        // símbolo en BD (S/, $, €)
    private String monedaCodigo;   // código ISO (PEN, USD, EUR)
    private String condicionPago;
    private String observaciones;
    // Ids para que el frontend pueda cargar la cotización en la pantalla de edición.
    private Long idCliente;
    private Long idContacto;
    private Integer idMoneda;
    private Integer idCondicionPago;
    private Integer idSectorEconomico;
}