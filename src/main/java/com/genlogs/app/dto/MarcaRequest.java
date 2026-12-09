package com.genlogs.app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** DTO de entrada para registrar una marca nueva desde el formulario de producto. */
@Getter
@Setter
public class MarcaRequest {

    @NotBlank(message = "El nombre de la marca es obligatorio")
    @Size(max = 100, message = "El nombre de la marca admite hasta 100 caracteres")
    private String nombreMarca;

    @NotNull(message = "Debe indicar el país de la marca")
    private Integer idPais;

    @Size(max = 255)
    @Pattern(regexp = "^$|^https?://.+", message = "El sitio web debe empezar con http:// o https://")
    private String sitioWeb;
}
