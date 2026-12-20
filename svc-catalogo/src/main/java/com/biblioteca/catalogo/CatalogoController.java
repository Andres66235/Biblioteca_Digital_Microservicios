package com.biblioteca.catalogo;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.annotation.PostConstruct;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@RestController
public class CatalogoController {
    // Simula la BASE DE DATOS de esta práctica; no se usa SQL.
    private final Map<String, Libro> baseDatos = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public CatalogoController(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
        baseDatos.put("978-3-16-148410-0", new Libro(
            "978-3-16-148410-0", "Cien Años de Soledad", "Gabriel García Márquez",
            "Realismo mágico", 1967, true, 5, 3));
    }

    // La base de datos simulada se reinicia junto con el servicio.
    // Borra solamente las claves propias de esta practica (Redis de desarrollo).
    @PostConstruct
    public void limpiarCacheAnterior() {
        Set<String> claves = redis.keys("catalogo:libro:*");
        if (claves != null && !claves.isEmpty()) {
            redis.delete(claves);
        }
    }

    // Primera petición: base de datos (retardo simulado ~80 ms).
    // Segunda petición: Redis (~2 ms típicamente, varía según el equipo).
    @GetMapping("/libros/{isbn}")
    public Map<String, Object> obtener(@PathVariable String isbn)
            throws JsonProcessingException, InterruptedException {
        long inicio = System.nanoTime();
        String clave = "catalogo:libro:" + isbn;
        String cache = redis.opsForValue().get(clave);
        if (cache != null) {
            Libro libro = json.readValue(cache, Libro.class);
            return resultado("CACHE Redis", inicio, libro);
        }

        Libro libro = baseDatos.get(isbn);
        if (libro == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Libro no encontrado");
        }
        Thread.sleep(80); // Simula la consulta a base de datos de la práctica guiada.
        redis.opsForValue().set(clave, json.writeValueAsString(libro), Duration.ofSeconds(60));
        return resultado("BASE DE DATOS", inicio, libro);
    }

    @PostMapping("/libros")
    public ResponseEntity<Libro> crear(@RequestBody Libro libro) {
        if (libro.isbn() == null || libro.isbn().isBlank()
                || libro.titulo() == null || libro.titulo().isBlank()
                || libro.autor() == null || libro.autor().isBlank()
                || libro.genero() == null || libro.genero().isBlank()
                || libro.anioPublicacion() == null || libro.anioPublicacion() <= 0
                || libro.disponible() == null
                || libro.copiasTotales() == null || libro.copiasTotales() < 0
                || libro.copiasDisponibles() == null || libro.copiasDisponibles() < 0
                || libro.copiasDisponibles() > libro.copiasTotales()
                || libro.disponible() != (libro.copiasDisponibles() > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Datos del libro incompletos o inválidos");
        }
        if (baseDatos.putIfAbsent(libro.isbn(), libro) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese ISBN ya existe");
        }
        redis.delete("catalogo:libro:" + libro.isbn());
        return ResponseEntity.status(HttpStatus.CREATED).body(libro);
    }

    @GetMapping("/catalogo/health")
    public Map<String, String> salud() {
        return Map.of("servicio", "svc-catalogo", "estado", "OK");
    }

    private Map<String, Object> resultado(String fuente, long inicio, Libro libro) {
        double tiempo = Math.round((System.nanoTime() - inicio) / 10_000.0) / 100.0;
        return Map.of("fuente", fuente, "tiempoMs", tiempo, "datos", libro);
    }
}