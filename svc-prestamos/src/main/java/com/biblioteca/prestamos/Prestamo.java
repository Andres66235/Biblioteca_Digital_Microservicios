package com.biblioteca.prestamos;

public record Prestamo(
    String id,
    String isbn,
    String miembroId,
    String fechaPrestamo,
    String fechaDevolucionEstimada,
    String fechaDevolucionReal,
    String estado
) {}
