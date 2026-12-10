# Ejecuta desde PowerShell con todos los contenedores iniciados:
# powershell -ExecutionPolicy Bypass -File .\pruebas.ps1
$base = 'http://localhost:8080'
function Mostrar($titulo, $objeto) {
    Write-Host "`n===== $titulo =====" -ForegroundColor Cyan
    $objeto | ConvertTo-Json -Depth 8
}

# Tres GET con caché: la primera consulta va a 'BASE DE DATOS'; la segunda a 'CACHE Redis'.
Mostrar 'Catálogo: 1ra consulta' (Invoke-RestMethod "$base/libros/978-3-16-148410-0")
Mostrar 'Catálogo: 2da consulta' (Invoke-RestMethod "$base/libros/978-3-16-148410-0")
Mostrar 'Préstamos: 1ra consulta' (Invoke-RestMethod "$base/prestamos/PRE-1001")
Mostrar 'Préstamos: 2da consulta' (Invoke-RestMethod "$base/prestamos/PRE-1001")
Mostrar 'Miembros: 1ra consulta' (Invoke-RestMethod "$base/miembros/M001")
Mostrar 'Miembros: 2da consulta' (Invoke-RestMethod "$base/miembros/M001")

# Demuestra los métodos POST de cada microservicio y el método PUT de préstamos.
$libro = @{
    isbn='978-0-06-112008-4'; titulo='Matar a un ruiseñor'; autor='Harper Lee';
    genero='Novela'; anioPublicacion=1960; disponible=$true;
    copiasTotales=4; copiasDisponibles=4
} | ConvertTo-Json
try {
    Mostrar 'POST libro' (Invoke-RestMethod "$base/libros" -Method Post -ContentType 'application/json' -Body $libro)
} catch { Write-Host 'Libro ya creado u otro problema en POST (puedes volver a ejecutar el script).' }

$miembro = @{ nombre='Ana Perez'; email='ana@example.com'; tipoMiembro='ESTUDIANTE' } | ConvertTo-Json
$nuevoMiembro = Invoke-RestMethod "$base/miembros" -Method Post -ContentType 'application/json' -Body $miembro
Mostrar 'POST miembro' $nuevoMiembro

$prestamo = @{ isbn='978-0-06-112008-4'; miembroId=$nuevoMiembro.id } | ConvertTo-Json
$nuevoPrestamo = Invoke-RestMethod "$base/prestamos" -Method Post -ContentType 'application/json' -Body $prestamo
Mostrar 'POST préstamo' $nuevoPrestamo
Mostrar 'GET préstamo nuevo' (Invoke-RestMethod "$base/prestamos/$($nuevoPrestamo.id)")
Mostrar 'PUT devolución' (Invoke-RestMethod "$base/prestamos/$($nuevoPrestamo.id)/devolver" -Method Put)
Mostrar 'GET tras devolución (caché invalidada)' (Invoke-RestMethod "$base/prestamos/$($nuevoPrestamo.id)")

Mostrar 'Health catálogo' (Invoke-RestMethod "$base/catalogo/health")
Mostrar 'Health préstamos' (Invoke-RestMethod "$base/prestamos/health")
Mostrar 'Health miembros' (Invoke-RestMethod "$base/miembros/health")
