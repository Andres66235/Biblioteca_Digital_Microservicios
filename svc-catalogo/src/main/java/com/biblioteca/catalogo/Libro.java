package com.biblioteca.catalogo;

// Modelo de datos de un libro. "record" genera automáticamente sus métodos de lectura.
public record Libro(
    String isbn,
    String titulo,
    String autor,
    String genero,
    Integer anioPublicacion,
    Boolean disponible,
    Integer copiasTotales,
    Integer copiasDisponibles
) {}
