# Sistema de Gestión de Biblioteca Digital – Semana 2

Continuación del proyecto de la semana 1 (Spring Boot 3.5.8, Java 21, Maven,
Spring Data Redis, Docker Compose, NGINX). Cada servicio conserva su proyecto
independiente y modelo de datos. El Gateway incorpora los prefijos /api/
solicitados, sin eliminar las rutas de la semana 1.

## 1. Arquitectura

```text
Cliente / Postman / PowerShell
              |
              v
      NGINX Gateway :8080
        |       |       |
        v       v       v
  Catalogo   Prestamos  Miembros
    :8091      :8092     :8093
     |          |          |
     +----------+----------+
                v
         Redis :6379
```

Cada servicio mantiene su propia base de datos simulada mediante un
ConcurrentHashMap. El enunciado original permite este patrón de simulación:
no requiere un motor SQL. Los servicios no se llaman entre sí.

### Estructura

- `svc-catalogo/`: Libro, CatalogoApplication y CatalogoController.
- `svc-prestamos/`: Prestamo, PrestamosApplication y PrestamosController.
- `svc-miembros/`: Miembro, MiembrosApplication y MiembrosController.
- Cada servicio incluye `pom.xml`, `Dockerfile`, `application.properties`.
- `docker-compose.yml`: despliega Redis, los tres servicios y NGINX.
- `nginx/nginx.conf`: configura las rutas del API Gateway.
- `pruebas.ps1`: prueba todos los endpoints, Redis e invalidación de caché.
- `Biblioteca_Digital.postman_collection.json`: colección importable.
- `GUIA_ENTREGA.md`: instrucciones para obtener las cinco evidencias.

## 2. Ejecutar en Windows (Docker Desktop + VS Code)

1. Descomprime el ZIP.
2. Abre en VS Code la carpeta que contiene `docker-compose.yml`.
3. Abre Docker Desktop y espera que el motor esté activo.
4. En la terminal de VS Code (PowerShell), ejecuta:

```powershell
docker compose config
docker compose up --build -d
docker compose ps
```

La compilación inicial descargará las imágenes y dependencias Maven;
puede tardar varios minutos. Debe mostrar cinco servicios: redis, svc-catalogo,
svc-prestamos, svc-miembros y gateway. Los servicios esperan la disponibilidad
de Redis, y NGINX espera a que los tres servicios respondan al healthcheck.

Si alguno no responde:

```powershell
docker compose logs --tail 80 redis svc-catalogo svc-prestamos svc-miembros gateway
```

No hace falta instalar Java, Maven, NGINX o Redis en Windows: Docker los contiene.
Redis no tiene interfaz web; se accede por redis-cli dentro del contenedor.

## 3. Especificación de endpoints

Base directa: http://localhost:8091, :8092 o :8093 según el servicio.
Base Gateway: http://localhost:8080.

| Método | Servicio | Ruta directa | Ruta Gateway |
|---|---|---|---|
| GET | Catálogo | /libros/{isbn} | /api/catalogo/libros/{isbn} |
| POST | Catálogo | /libros | /api/catalogo/libros |
| GET | Catálogo | /catalogo/health | /api/catalogo/health |
| POST | Préstamos | /prestamos | /api/prestamos |
| GET | Préstamos | /prestamos/{id} | /api/prestamos/{id} |
| PUT | Préstamos | /prestamos/{id}/devolver | /api/prestamos/{id}/devolver |
| GET | Préstamos | /prestamos/health | /api/prestamos/health |
| GET | Miembros | /miembros/{id} | /api/miembros/{id} |
| POST | Miembros | /miembros | /api/miembros |
| GET | Miembros | /miembros/health | /api/miembros/health |

NGINX conserva las rutas internas correctas al retirar o sustituir el prefijo.
También admite POST en /api/prestamos/ y /api/miembros/ (con barra final).
Las rutas antiguas siguen disponibles por compatibilidad, pero las evidencias
de semana 2 deben usar /api/.

### Datos iniciales para consultas GET

| Servicio | Identificador | TTL Redis |
|---|---|---|
| Catálogo | 978-3-16-148410-0 | 60 s |
| Préstamos | PRE-1001 | 60 s |
| Miembros | M001 | 120 s |

### Ejemplos de JSON (para POST)

Catálogo – http://localhost:8080/api/catalogo/libros

```json
{
  "isbn": "9780061120084",
  "titulo": "Matar a un ruiseñor",
  "autor": "Harper Lee",
  "genero": "Novela",
  "anioPublicacion": 1960,
  "disponible": true,
  "copiasTotales": 4,
  "copiasDisponibles": 4
}
```

Miembros – http://localhost:8080/api/miembros

```json
{
  "nombre": "Ana Pérez",
  "email": "ana@example.com",
  "tipoMiembro": "ESTUDIANTE"
}
```

Préstamos – http://localhost:8080/api/prestamos

```json
{
  "isbn": "978-3-16-148410-0",
  "miembroId": "M001"
}
```

POST devuelve HTTP 201 y el objeto creado. Los identificadores de miembros
y préstamos se generan automáticamente, junto con las fechas. La devolución
actualiza el estado y la fecha de devolución real; el plazo estimado es 14 días.
Utiliza el id devuelto por POST en PUT /api/prestamos/{id}/devolver.

Un dato inexistente devuelve HTTP 404; los datos inválidos, 400; un ISBN
duplicado, 409. Se valida disponibilidad de catálogo en función del número de copias.
El tipo de miembro debe ser ESTUDIANTE, DOCENTE o EXTERNO.

## 4. Caché (cache-aside)

1. Recibir GET con el id.
2. Buscar clave Redis por prefijo e identificador.
3. Si existe, recuperar JSON y responder `fuente: CACHE Redis`.
4. Si no existe, buscar registro en mapa, simular latencia de 80 ms,
   guardar JSON en Redis con TTL y responder `fuente: BASE DE DATOS`.
5. Al crear o devolver, invalidar la clave correspondiente para evitar
   información desactualizada.

Los tiempos se calculan con System.nanoTime, no se escriben como cifras fijas.
En un equipo típico el resultado de caché es de pocos milisegundos;
80 ms y 2 ms son valores aproximados, no exigencias de exactitud.

| Servicio | Clave de ejemplo | TTL |
|---|---|---|
| Catálogo | catalogo:libro:978-3-16-148410-0 | 60 s |
| Préstamos | prestamos:prestamo:PRE-1001 | 60 s |
| Miembros | miembros:miembro:M001 | 120 s |

Al iniciar cada servicio se limpian solo sus claves para evitar recuperar
registros que ya no existen en su mapa en memoria. La limpieza con KEYS es
apropiada únicamente para este Redis de desarrollo, no para producción.
Por diseño, al reiniciar un servicio se pierden sus registros nuevos y se
recrean los datos iniciales. No se incorporó comunicación entre servicios,
por lo que los préstamos no alteran las copias ni préstamos activos de otros servicios.

## 5. Pruebas automáticas y evidencias

Primero verifica que los cinco contenedores estén corriendo, después:

```powershell
powershell -ExecutionPolicy Bypass -File .\pruebas.ps1 -Etapa Todo -Pausas
```

El script:
- muestra docker compose ps;
- prueba los 10 endpoints en puertos directos y en Gateway;
- fuerza un miss eliminando solamente la clave de prueba y consulta dos veces;
- valida las fuentes, HTTP 200/201, datos creados y devolución;
- verifica que PUT invalida la caché y que el GET siguiente recupera el estado correcto;
- genera de nuevo las tres claves y ejecuta KEYS * y TTL;
- crea un registro de pruebas en `evidencias/` con fecha y hora.

Con `-Pausas` podrás hacer capturas de cada grupo. Para repetir una parte, usa
`-Etapa Directo`, `-Etapa Gateway`, `-Etapa Redis` o `-Etapa Estado`.
El script solo imprime éxito al final si todas las verificaciones ejecutadas pasan.
Consulta GUIA_ENTREGA.md para obtener las capturas en el orden de la rúbrica.

## 6. Repositorio y entrega

Conserva el repositorio de semana 1. Copia los archivos actualizados desde
esta carpeta a tu copia local existente sin borrar .git. Desde el repositorio:

```powershell
git status
git add .
git commit -m "Semana 2: integracion completa de biblioteca digital"
git push
```

Confirma en GitHub/GitLab que se encuentran los tres proyectos, Dockerfiles,
docker-compose.yml y nginx/nginx.conf. Entrega la URL real del repositorio.
El ZIP no sustituye ese enlace ni las capturas de ejecución.

Para detener todo:

```powershell
docker compose down
```

## 7. Nota de verificación

Se revisaron los archivos y las rutas contra el enunciado original. No se
ejecutaron los contenedores en el entorno de edición porque no dispone de Docker.
Los resultados y capturas deben obtenerse ejecutando el proyecto en Docker Desktop.