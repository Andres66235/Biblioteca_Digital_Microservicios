# Sistema de Gestión de Biblioteca Digital (microservicios)

Actividad de Microservicios: **Spring Boot + Java 21 + Maven + NGINX + Redis + Docker Compose**.
Hay tres microservicios independientes. No existe comunicación entre ellos; solo comparten Redis para caché y pasan por NGINX como punto de entrada.

## 1. Estructura del proyecto

```text
Biblioteca_Digital_Microservicios/
|-- docker-compose.yml          # inicia los 5 contenedores
|-- nginx/nginx.conf            # rutas del API Gateway
|-- svc-catalogo/              # servicio de libros, puerto 8091
|   |-- pom.xml                 # dependencias Maven
|   |-- Dockerfile              # crea su contenedor
|   `-- src/main/               # código Java y configuración
|-- svc-prestamos/             # servicio de préstamos, puerto 8092
|-- svc-miembros/              # servicio de miembros, puerto 8093
|-- pruebas.ps1                # pruebas desde Windows PowerShell
`-- README.md                  # esta guía
```

Dentro de cada servicio encontrarás:
- `*Application.java`: inicia Spring Boot.
- `*.java` (Libro / Prestamo / Miembro): campos del modelo de datos.
- `*Controller.java`: endpoints, mapa en memoria ("base de datos" simulada), consultas y caché Redis.
- `application.properties`: puerto del servicio y host de Redis.
- `pom.xml`: dependencias Java, web y Redis.
- `Dockerfile`: compila con Maven y ejecuta el servicio en Java.

## 2. Requisitos para ejecutarlo

- Instala **Docker Desktop** y asegúrate de que diga *Engine running*.
- Instala **Visual Studio Code** si quieres visualizar y explicar el código (extensión recomendada: Extension Pack for Java).
- Para levantar el sistema con Docker **no necesitas instalar Maven ni Java en Windows**, porque están incluidos en el proceso de construcción dentro de Docker.

## 3. Encender el sistema

1. Descomprime el ZIP.
2. Abre la carpeta `Biblioteca_Digital_Microservicios` en VS Code.
3. Abre **Terminal > Nueva terminal** y ejecuta:

```powershell
docker compose up --build -d
```

El primer inicio descarga imágenes y compila los tres JAR; puede tardar varios minutos según el computador y la conexión. Verifica:

```powershell
docker compose ps
```

Debes ver **5 servicios**: `gateway`, `redis`, `svc-catalogo`, `svc-prestamos`, `svc-miembros`.

Si los servicios todavía no responden tras aparecer como levantados, comprueba los logs:

```powershell
docker compose logs -f svc-catalogo
```

Presiona **Ctrl+C** para salir del seguimiento de logs (los contenedores continúan ejecutándose).

## 4. Pruebas REST a través del API Gateway (puerto 8080)

Consulta cada URL **DOS VECES**, sin esperar más que el TTL:

| Servicio | URL (GET) | TTL |
|---|---|---|
| Catálogo | http://localhost:8080/libros/978-3-16-148410-0 | 60 segundos |
| Préstamos | http://localhost:8080/prestamos/PRE-1001 | 60 segundos |
| Miembros | http://localhost:8080/miembros/M001 | 120 segundos |

La primera respuesta tiene `"fuente": "BASE DE DATOS"` y normalmente tarda algo más de 80 ms por el retardo simulado; la segunda tiene `"fuente": "CACHE Redis"` y suele ser mucho más rápida. El tiempo exacto depende del equipo y del entorno; NO se garantiza un valor exacto de 2 ms.

Respuesta de ejemplo:

```json
{
  "fuente": "BASE DE DATOS",
  "tiempoMs": 83.42,
  "datos": {
    "isbn": "978-3-16-148410-0",
    "titulo": "Cien Años de Soledad",
    "autor": "Gabriel García Márquez",
    "genero": "Realismo mágico",
    "anioPublicacion": 1967,
    "disponible": true,
    "copiasTotales": 5,
    "copiasDisponibles": 3
  }
}
```

**Importante:** es solo un ejemplo de formato: `tiempoMs` se mide durante cada llamada y puede cambiar.

Otros endpoints a través de NGINX:

| Método | URL | Función |
|---|---|---|
| POST | `http://localhost:8080/libros` | Registrar libro |
| GET | `http://localhost:8080/catalogo/health` | Salud de catálogo |
| POST | `http://localhost:8080/prestamos` | Registrar préstamo |
| PUT | `http://localhost:8080/prestamos/{id}/devolver` | Marcar DEVUELTO |
| GET | `http://localhost:8080/prestamos/health` | Salud de préstamos |
| POST | `http://localhost:8080/miembros` | Registrar miembro |
| GET | `http://localhost:8080/miembros/health` | Salud de miembros |

### Ejemplos de cuerpos JSON para Postman

**POST /libros** (elegir ISBN que no exista):

```json
{
  "isbn": "978-0-06-112008-4",
  "titulo": "Matar a un ruiseñor",
  "autor": "Harper Lee",
  "genero": "Novela",
  "anioPublicacion": 1960,
  "disponible": true,
  "copiasTotales": 4,
  "copiasDisponibles": 4
}
```

**POST /miembros** (id, fecha y préstamos activos son autogenerados):

```json
{
  "nombre": "Ana Perez",
  "email": "ana@example.com",
  "tipoMiembro": "ESTUDIANTE"
}
```

**POST /prestamos** (id, fechas y estado son autogenerados):

```json
{ "isbn": "978-3-16-148410-0", "miembroId": "M001" }
```

Para devolver un préstamo, utiliza el `id` devuelto por POST:

```text
PUT http://localhost:8080/prestamos/PRE-1001/devolver
```

## 5. Ejecutar todas las pruebas automáticamente

En PowerShell, dentro de la carpeta del proyecto, ejecuta:

```powershell
powershell -ExecutionPolicy Bypass -File .\pruebas.ps1
```

Demostrará las tres parejas de consultas BD/caché, creación de entidades, devolución de un préstamo e inspección de los tres endpoints `health`.

### Validación del TTL de Redis (opcional)

```powershell
docker compose exec redis redis-cli TTL catalogo:libro:978-3-16-148410-0
docker compose exec redis redis-cli TTL prestamos:prestamo:PRE-1001
docker compose exec redis redis-cli TTL miembros:miembro:M001
```

Tras una consulta de primera vez, los valores empiezan cerca de **60, 60 y 120 segundos**, respectivamente. Si ya expiraron, Redis devuelve `-2` (clave inexistente).

## 6. ¿Qué significa "BASE DE DATOS" en este ejercicio?

Este proyecto reproduce el patrón de la clase con un **almacén en memoria** (`ConcurrentHashMap`) en cada microservicio, simulando una base de datos y una lectura que toma alrededor de 80 ms. **No instala una base de datos PostgreSQL, MySQL ni similar**: el enunciado pone «base de datos» entre comillas y no especifica motor, esquema ni repositorio persistente.

- Primer GET: buscar en Redis. Si no existe la clave, buscar en el mapa en memoria, simular 80 ms, guardar JSON en Redis con TTL y responder `BASE DE DATOS`.
- Segundo GET: recuperar JSON de Redis y responder `CACHE Redis`.
- Al crear o devolver un registro, se elimina la clave correspondiente para no dejar información desactualizada.
- Al reiniciar el servicio se pierden registros añadidos en memoria. Hay un ejemplo inicial de cada entidad para que puedas mostrar la caché inmediatamente.

Cada servicio maneja **solo su propia información**: crear un préstamo NO disminuye las copias del catálogo ni aumenta `prestamosActivos` del miembro, porque el enunciado prohíbe comunicación entre servicios para esta actividad. Esto puede implementarse después cuando se estudie comunicación entre microservicios.

## 7. Capturas solicitadas por la docente

1. **Docker Compose**: captura del terminal con `docker compose ps`, donde aparecen los cinco servicios levantados.
2. **BASE DE DATOS**: primera solicitud GET de alguno de los servicios con `"fuente": "BASE DE DATOS"`.
3. **CACHE Redis de los 3 servicios**: segunda solicitud GET de `libros`, `prestamos` y `miembros`, cada una con `"fuente": "CACHE Redis"`.
4. **API Gateway**: capturas de solicitudes usando `http://localhost:8080/...` y de los endpoints `health`; puede ser Postman o PowerShell.
5. **Repositorio**: sube la carpeta completa a un repositorio de GitHub o GitLab. Comparte la URL (no basta con subir el ZIP).

Comandos para GitHub (después de crear tu repositorio vacío):

```powershell
git init
git add .
git commit -m "Actividad Biblioteca Digital - microservicios"
git branch -M main
git remote add origin https://github.com/TU-USUARIO/TU-REPOSITORIO.git
git push -u origin main
```

Cambia la URL ficticia por la URL REAL de tu repositorio.

Para detener los servicios:

```powershell
docker compose down
```

## 8. Explicación corta para la defensa

**NGINX** es la puerta de entrada en el puerto 8080 y distribuye solicitudes a los servicios 8091, 8092 y 8093. **Spring Boot** implementa los endpoints REST y los modelos Libro, Préstamo y Miembro. **Redis** almacena temporalmente respuestas de consultas repetidas para evitar consultar nuevamente el mapa en memoria. **Docker Compose** levanta cinco contenedores con una única instrucción. Los tres microservicios NO se llaman entre sí, pero usan el mismo Redis con prefijos de claves distintos.

## 9. Nota de ejecución

El código está preparado para Docker, pero antes de entregar las capturas debes ejecutarlo en tu computador y comprobar que los cinco contenedores están activos. Si el puerto 8080 u otro está ocupado, debes liberar ese puerto o modificar la publicación del puerto en `docker-compose.yml`.
