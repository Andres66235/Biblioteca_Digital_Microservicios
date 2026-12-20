package com.biblioteca.miembros;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
public class MiembrosController {
    private final Map<String, Miembro> baseDatos = new ConcurrentHashMap<>();
    private final AtomicInteger secuencia = new AtomicInteger(1);
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private static final DateTimeFormatter FECHA =
        DateTimeFormatter.ofPattern("EEE MMM dd yyyy", Locale.ENGLISH);

    public MiembrosController(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
        baseDatos.put("M001", new Miembro(
            "M001", "Carla Mendoza", "carla.mendoza@uisrael.edu.ec",
            "ESTUDIANTE", LocalDate.now().format(FECHA), 0));
    }

    // La base de datos simulada se reinicia junto con el servicio.
    // Borra solamente las claves propias de esta practica (Redis de desarrollo).
    @PostConstruct
    public void limpiarCacheAnterior() {
        Set<String> claves = redis.keys("miembros:miembro:*");
        if (claves != null && !claves.isEmpty()) {
            redis.delete(claves);
        }
    }

    @GetMapping("/miembros/{id}")
    public Map<String, Object> obtener(@PathVariable String id)
            throws JsonProcessingException, InterruptedException {
        long inicio = System.nanoTime();
        String clave = "miembros:miembro:" + id;
        String cache = redis.opsForValue().get(clave);
        if (cache != null) {
            return resultado("CACHE Redis", inicio, json.readValue(cache, Miembro.class));
        }
        Miembro miembro = baseDatos.get(id);
        if (miembro == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Miembro no encontrado");
        }
        Thread.sleep(80);
        redis.opsForValue().set(clave, json.writeValueAsString(miembro), Duration.ofSeconds(120));
        return resultado("BASE DE DATOS", inicio, miembro);
    }

    // El ID y la fecha se generan en el servidor.
    @PostMapping("/miembros")
    public ResponseEntity<Miembro> crear(@RequestBody Map<String, String> datos) {
        String nombre = datos.get("nombre");
        String email = datos.get("email");
        String tipo = datos.get("tipoMiembro");
        if (nombre == null || nombre.isBlank() || email == null || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
                || tipo == null || !Set.of("ESTUDIANTE", "DOCENTE", "EXTERNO").contains(tipo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre, email y tipoMiembro válidos son obligatorios");
        }
        String id = String.format("M%03d", secuencia.incrementAndGet());
        Miembro miembro = new Miembro(id, nombre, email, tipo,
            LocalDate.now().format(FECHA), 0);
        baseDatos.put(id, miembro);
        redis.delete("miembros:miembro:" + id);
        return ResponseEntity.status(HttpStatus.CREATED).body(miembro);
    }

    @GetMapping("/miembros/health")
    public Map<String, String> salud() {
        return Map.of("servicio", "svc-miembros", "estado", "OK");
    }

    private Map<String, Object> resultado(String fuente, long inicio, Miembro miembro) {
        double tiempo = Math.round((System.nanoTime() - inicio) / 10_000.0) / 100.0;
        return Map.of("fuente", fuente, "tiempoMs", tiempo, "datos", miembro);
    }
}