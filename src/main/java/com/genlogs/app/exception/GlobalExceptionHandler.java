package com.genlogs.app.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ResourceNotFoundException ex) {
        return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errores = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errores.put(error.getField(), error.getDefaultMessage());
        }

        String primerMensaje = errores.values().stream().findFirst().orElse("Error de validación");

        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("error", "Error de validación");
        body.put("message", primerMensaje);
        body.put("detalles", errores);

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /**
     * Archivo o petición más grande que spring.servlet.multipart.max-file-size /
     * max-request-size (20 MB / 25 MB): 413 con un mensaje claro en lugar de 500 (PS-10.10).
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleArchivoGrande(MaxUploadSizeExceededException ex) {
        long maximo = ex.getMaxUploadSize();
        String limite = maximo > 0 ? " de " + (maximo / (1024 * 1024)) + " MB" : "";
        log.warn("Archivo rechazado por superar el tamaño máximo{}", limite);
        return buildResponse(HttpStatus.PAYLOAD_TOO_LARGE,
                "El archivo supera el tamaño máximo permitido" + limite + ". Sube un archivo más liviano.");
    }

    // ----- Errores de la solicitud (4xx): mensaje claro, sin detalles internos -----

    /** Cuerpo JSON mal formado o con un tipo de dato incorrecto. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleCuerpoInvalido(HttpMessageNotReadableException ex) {
        log.warn("Cuerpo de la solicitud no válido: {}", ex.getMessage());
        return buildResponse(HttpStatus.BAD_REQUEST, "Los datos enviados no tienen un formato válido.");
    }

    /** Un parámetro con un tipo incorrecto, por ejemplo /api/cotizaciones/abc. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTipoDeParametro(MethodArgumentTypeMismatchException ex) {
        return buildResponse(HttpStatus.BAD_REQUEST, "El valor del parámetro '" + ex.getName() + "' no es válido.");
    }

    /** Ordenamiento por un campo que no existe (sortBy). */
    @ExceptionHandler({PropertyReferenceException.class, InvalidDataAccessApiUsageException.class})
    public ResponseEntity<Map<String, Object>> handleOrdenamientoInvalido(Exception ex) {
        log.warn("Consulta rechazada: {}", ex.getMessage());
        return buildResponse(HttpStatus.BAD_REQUEST, "El campo de ordenamiento o filtro no es válido.");
    }

    /** Acceso denegado por @PreAuthorize: 403, no 500. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccesoDenegado(AccessDeniedException ex) {
        return buildResponse(HttpStatus.FORBIDDEN, "No tienes permiso para realizar esta acción.");
    }

    /**
     * Errores estándar de Spring MVC que ya traen su código HTTP (ruta inexistente 404,
     * método no permitido 405, parámetro obligatorio faltante 400, tipo de contenido 415…):
     * se respeta ese código con un mensaje genérico.
     */
    private ResponseEntity<Map<String, Object>> respuestaEstandar(int estado) {
        HttpStatus resuelto = HttpStatus.resolve(estado);
        HttpStatus status = resuelto != null ? resuelto : HttpStatus.BAD_REQUEST;
        String mensaje = switch (status) {
            case NOT_FOUND -> "El recurso solicitado no existe.";
            case METHOD_NOT_ALLOWED -> "La operación no está permitida en esta ruta.";
            case UNSUPPORTED_MEDIA_TYPE -> "El tipo de contenido enviado no es compatible.";
            default -> "La solicitud no es válida.";
        };
        return buildResponse(status, mensaje);
    }

    // ----- Errores del servidor (500) -----

    /**
     * Cualquier otro error. El detalle completo (mensaje y traza) queda solo en los logs
     * de Render con un código de referencia; al usuario no se le muestra ningún detalle
     * interno (clases, SQL, rutas, mensajes de librerías) (PS-12).
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneric(Exception ex) {
        if (ex instanceof ErrorResponse estandar && !estandar.getStatusCode().is5xxServerError()) {
            return respuestaEstandar(estandar.getStatusCode().value());
        }
        String referencia = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        log.error("Error inesperado [ref {}]", referencia, ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR,
                "Ocurrió un error inesperado. Si el problema continúa, comunícate con el administrador "
                        + "e indica el código " + referencia + ".");
    }

    private ResponseEntity<Map<String, Object>> buildResponse(HttpStatus status, String mensaje) {
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", status.value());
        body.put("error", mensaje);
        // El frontend lee "message"; se mantiene "error" por compatibilidad.
        body.put("message", mensaje);
        return ResponseEntity.status(status).body(body);
    }
}