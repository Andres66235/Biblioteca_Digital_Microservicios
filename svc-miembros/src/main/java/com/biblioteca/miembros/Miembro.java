package com.biblioteca.miembros;

public record Miembro(
    String id,
    String nombre,
    String email,
    String tipoMiembro,
    String fechaRegistro,
    Integer prestamosActivos
) {}
