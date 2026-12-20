package com.biblioteca.prestamos;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.annotation.PostConstruct;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
public class PrestamosController {
    private final Map<String, Prestamo> baseDatos = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private static final DateTimeFormatter FECHA =
        DateTimeFormatter.ofPattern("EEE MMM dd yyyy", Locale.ENGLISH);

    public PrestamosController(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
        LocalDate hoy = LocalDate.now();
        baseDatos.put("PRE-1001", new Prestamo(
            "PRE-1001", "978-3-16-148410-0", "M001",
            hoy.format(FECHA), hoy.plusDays(14).format(FECHA), null, "ACTIVO"));
    }

    // La base de datos simulada se reinicia junto con el servicio.
    // Borra solamente las claves propias de esta practica (Redis de desarrollo).
    @PostConstruct
    public void limpiarCacheAnterior() {
        Set<String> claves = redis.keys("prestamos:prestamo:*");
        if (claves != null && !claves.isEmpty()) {
            redis.delete(claves);
        }
    }

    @PostMapping("/prestamos")
    public ResponseEntity<Prestamo> crear(@RequestBody Map<String, String> datos) {
        String isbn = datos.get("isbn");
        String miembroId = datos.get("miembroId");
        if (isbn == null || isbn.isBlank() || miembroId == null || miembroId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "isbn y miembroId son obligatorios");
        }
        // No consulta los otros servicios porque deben ser independientes.
        String id = "PRE-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 4);
        LocalDate hoy = LocalDate.now();
        Prestamo prestamo = new Prestamo(id, isbn, miembroId,
            hoy.format(FECHA), hoy.plusDays(14).format(FECHA), null, "ACTIVO");
        baseDatos.put(id, prestamo);
        redis.delete("prestamos:prestamo:" + id);
        return ResponseEntity.status(HttpStatus.CREATED).body(prestamo);
    }

    @GetMapping("/prestamos/{id}")
    public synchronized Map<String, Object> obtener(@PathVariable String id)
            throws JsonProcessingException, InterruptedException {
        long inicio = System.nanoTime();
        String clave = "prestamos:prestamo:" + id;
        String cache = redis.opsForValue().get(clave);
        if (cache != null) {
            return resultado("CACHE Redis", inicio, json.readValue(cache, Prestamo.class));
        }
        Prestamo prestamo = baseDatos.get(id);
        if (prestamo == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Préstamo no encontrado");
        }
        Thread.sleep(80);
        // El estado ATRASADO se calcula cuando vence el plazo de un prestamo activo.
        if ("ACTIVO".equals(prestamo.estado())
                && LocalDate.parse(prestamo.fechaDevolucionEstimada(), FECHA).isBefore(LocalDate.now())) {
            prestamo = new Prestamo(prestamo.id(), prestamo.isbn(), prestamo.miembroId(),
                prestamo.fechaPrestamo(), prestamo.fechaDevolucionEstimada(),
                null, "ATRASADO");
            baseDatos.put(id, prestamo);
        }
        redis.opsForValue().set(clave, json.writeValueAsString(prestamo), Duration.ofSeconds(60));
        return resultado("BASE DE DATOS", inicio, prestamo);
    }

    @PutMapping("/prestamos/{id}/devolver")
    public synchronized Prestamo devolver(@PathVariable String id) {
        Prestamo anterior = baseDatos.get(id);
        if (anterior == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Préstamo no encontrado");
        }
        if ("DEVUELTO".equals(anterior.estado())) {
            return anterior;
        }
        Prestamo actualizado = new Prestamo(
            anterior.id(), anterior.isbn(), anterior.miembroId(),
            anterior.fechaPrestamo(), anterior.fechaDevolucionEstimada(),
            LocalDate.now().format(FECHA), "DEVUELTO");
        baseDatos.put(id, actualizado);
        redis.delete("prestamos:prestamo:" + id); // Evita devolver datos antiguos.
        return actualizado;
    }

    @GetMapping("/prestamos/health")
    public Map<String, String> salud() {
        return Map.of("servicio", "svc-prestamos", "estado", "OK");
    }

    private Map<String, Object> resultado(String fuente, long inicio, Prestamo prestamo) {
        double tiempo = Math.round((System.nanoTime() - inicio) / 10_000.0) / 100.0;
        return Map.of("fuente", fuente, "tiempoMs", tiempo, "datos", prestamo);
    }
}