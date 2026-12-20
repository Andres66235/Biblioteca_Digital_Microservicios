param(
    [ValidateSet('Todo','Directo','Gateway','Redis','Estado')]
    [string]$Etapa = 'Todo',
    [switch]$Pausas
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$semillaLibro = '978-3-16-148410-0'
$semillaPrestamo = 'PRE-1001'
$semillaMiembro = 'M001'
$claves = @("catalogo:libro:$semillaLibro", "prestamos:prestamo:$semillaPrestamo", "miembros:miembro:$semillaMiembro")
$directo = @{
    Libro = 'http://localhost:8091/libros'
    Prestamo = 'http://localhost:8092/prestamos'
    Miembro = 'http://localhost:8093/miembros'
    SaludCatalogo = 'http://localhost:8091/catalogo/health'
}
$gateway = @{
    Libro = 'http://localhost:8080/api/catalogo/libros'
    Prestamo = 'http://localhost:8080/api/prestamos'
    Miembro = 'http://localhost:8080/api/miembros'
    SaludCatalogo = 'http://localhost:8080/api/catalogo/health'
}

function Seccion([string]$Titulo) {
    Write-Host "`n===== $Titulo =====" -ForegroundColor Cyan
}
function Pausar {
    if ($Pausas) {
        Read-Host 'Toma la captura si corresponde. Presiona Enter para continuar' | Out-Null
    }
}
function Confirmar([bool]$Condicion, [string]$Mensaje) {
    if (-not $Condicion) { throw "ERROR: $Mensaje" }
    Write-Host "OK: $Mensaje" -ForegroundColor Green
}
function Peticion {
    param(
        [string]$Metodo,
        [string]$Url,
        [hashtable]$Datos,
        [int]$Esperado = 200
    )
    Write-Host "`n$Metodo $Url" -ForegroundColor Yellow
    $argsHttp = @{ Uri = $Url; Method = $Metodo; UseBasicParsing = $true; TimeoutSec = 30 }
    if ($null -ne $Datos) {
        $argsHttp.ContentType = 'application/json; charset=utf-8'
        $argsHttp.Body = [System.Text.Encoding]::UTF8.GetBytes(($Datos | ConvertTo-Json -Depth 8 -Compress))
    }
    $http = Invoke-WebRequest @argsHttp
    Confirmar ($http.StatusCode -eq $Esperado) "HTTP $Esperado"
    $obj = $http.Content | ConvertFrom-Json
    Write-Host ($obj | ConvertTo-Json -Depth 8)
    return $obj
}
function LimpiarClave([string]$Clave) {
    & docker compose exec -T redis redis-cli DEL $Clave | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "No se pudo eliminar la clave $Clave" }
}
function ParCache([string]$Nombre, [string]$Url, [string]$Clave) {
    Seccion "$Nombre - BASE DE DATOS -> CACHE Redis"
    LimpiarClave $Clave
    # Se lanzan ambas solicitudes sin pausa para no superar el TTL.
    $primera = Peticion 'GET' $Url
    $segunda = Peticion 'GET' $Url
    Confirmar ($primera.fuente -eq 'BASE DE DATOS') 'Primera consulta desde BASE DE DATOS'
    Confirmar ($segunda.fuente -eq 'CACHE Redis') 'Segunda consulta desde CACHE Redis'
    Write-Host ("BASE DE DATOS: {0} ms | CACHE Redis: {1} ms" -f $primera.tiempoMs, $segunda.tiempoMs) -ForegroundColor Cyan
    Pausar
}
function NuevoIsbn {
    # ISBN-13 de prueba con prefijo 978 y digito de control valido.
    $numero = '978' + (Get-Random -Minimum 100000000 -Maximum 999999999)
    $suma = 0
    for ($i = 0; $i -lt 12; $i++) {
        $digito = [int]::Parse($numero.Substring($i, 1))
        if ($i % 2 -eq 0) { $suma += $digito } else { $suma += 3 * $digito }
    }
    return $numero + ((10 - ($suma % 10)) % 10)
}
function ProbarApi([string]$Nombre, [hashtable]$Rutas) {
    Seccion "$Nombre - endpoints de salud"
    $a = Peticion 'GET' $Rutas.SaludCatalogo
    $b = Peticion 'GET' "$($Rutas.Prestamo)/health"
    $c = Peticion 'GET' "$($Rutas.Miembro)/health"
    Confirmar ($a.servicio -eq 'svc-catalogo' -and $a.estado -eq 'OK') 'Catalogo'
    Confirmar ($b.servicio -eq 'svc-prestamos' -and $b.estado -eq 'OK') 'Prestamos'
    Confirmar ($c.servicio -eq 'svc-miembros' -and $c.estado -eq 'OK') 'Miembros'
    Pausar

    ParCache "$Nombre - Catalogo" "$($Rutas.Libro)/$semillaLibro" $claves[0]
    ParCache "$Nombre - Prestamos" "$($Rutas.Prestamo)/$semillaPrestamo" $claves[1]
    ParCache "$Nombre - Miembros" "$($Rutas.Miembro)/$semillaMiembro" $claves[2]

    Seccion "$Nombre - registrar y consultar un libro"
    $isbn = NuevoIsbn
    $libro = Peticion -Metodo POST -Url $Rutas.Libro -Esperado 201 -Datos @{
        isbn=$isbn; titulo='Libro de prueba'; autor='Autor de prueba'; genero='Novela'
        anioPublicacion=2026; disponible=$true; copiasTotales=5; copiasDisponibles=5
    }
    $getLibro = Peticion GET "$($Rutas.Libro)/$isbn"
    Confirmar ($getLibro.datos.isbn -eq $isbn -and $libro.isbn -eq $isbn) 'Libro creado y recuperado'
    Pausar

    Seccion "$Nombre - registrar y consultar miembro"
    $miembro = Peticion -Metodo POST -Url $Rutas.Miembro -Esperado 201 -Datos @{
        nombre='Usuario de prueba'; email="prueba.$isbn@example.com"; tipoMiembro='ESTUDIANTE'
    }
    Confirmar ([bool]$miembro.id) 'ID de miembro autogenerado'
    $getMiembro = Peticion GET "$($Rutas.Miembro)/$($miembro.id)"
    Confirmar ($getMiembro.datos.id -eq $miembro.id) 'Miembro creado y recuperado'
    Pausar

    Seccion "$Nombre - prestamo, cache y devolucion"
    $prestamo = Peticion -Metodo POST -Url $Rutas.Prestamo -Esperado 201 -Datos @{
        isbn=$isbn; miembroId=$miembro.id
    }
    $url = "$($Rutas.Prestamo)/$($prestamo.id)"
    $consulta = Peticion GET $url
    $cache = Peticion GET $url
    Confirmar ($consulta.datos.estado -eq 'ACTIVO' -and $cache.fuente -eq 'CACHE Redis') 'Prestamo activo almacenado en cache'
    $devuelto = Peticion PUT "$url/devolver"
    Confirmar ($devuelto.estado -eq 'DEVUELTO' -and [bool]$devuelto.fechaDevolucionReal) 'Devolucion registrada'
    $despues = Peticion GET $url
    $cacheNueva = Peticion GET $url
    Confirmar ($despues.fuente -eq 'BASE DE DATOS' -and $despues.datos.estado -eq 'DEVUELTO') 'Cache invalidada tras PUT'
    Confirmar ($cacheNueva.fuente -eq 'CACHE Redis' -and $cacheNueva.datos.estado -eq 'DEVUELTO') 'Cache actualizada'
    Pausar
}

$carpeta = Join-Path $PSScriptRoot 'evidencias'
New-Item -ItemType Directory -Force -Path $carpeta | Out-Null
$registro = Join-Path $carpeta ("pruebas-{0}-{1}.txt" -f $Etapa,(Get-Date -Format 'yyyyMMdd-HHmmss'))
Start-Transcript -Path $registro | Out-Null
try {
    if ($Etapa -in @('Todo','Estado')) {
        Seccion 'docker compose ps'
        & docker compose ps
        if ($LASTEXITCODE -ne 0) { throw 'Docker Compose no responde' }
        Pausar
    }
    if ($Etapa -in @('Todo','Directo')) { ProbarApi 'DIRECTO' $directo }
    if ($Etapa -in @('Todo','Gateway')) { ProbarApi 'API GATEWAY (8080)' $gateway }
    if ($Etapa -in @('Todo','Redis')) {
        Seccion 'Redis: generar tres claves nuevas y mostrar KEYS * y TTL'
        foreach ($clave in $claves) { LimpiarClave $clave }
        # No hay pausas entre los GET: asi se conservan todas las claves.
        $null = Invoke-RestMethod "$($gateway.Libro)/$semillaLibro" -TimeoutSec 30
        $null = Invoke-RestMethod "$($gateway.Prestamo)/$semillaPrestamo" -TimeoutSec 30
        $null = Invoke-RestMethod "$($gateway.Miembro)/$semillaMiembro" -TimeoutSec 30
        Write-Host 'docker compose exec -T redis redis-cli KEYS "*"'
        $encontradas = @(& docker compose exec -T redis redis-cli KEYS '*')
        $encontradas | ForEach-Object { Write-Host $_ }
        foreach ($clave in $claves) {
            Confirmar ($encontradas -contains $clave) "Existe $clave"
            $ttl = [int](& docker compose exec -T redis redis-cli TTL $clave)
            Write-Host "TTL $clave = $ttl segundos"
            $maximo = if ($clave -like 'miembros:*') { 120 } else { 60 }
            Confirmar ($ttl -gt 0 -and $ttl -le $maximo) "TTL valido (maximo $maximo s)"
        }
        Pausar
    }
    Write-Host "`nETAPA $Etapa FINALIZADA SIN ERRORES" -ForegroundColor Green
} catch {
    Write-Host "`nPRUEBA FALLIDA: $($_.Exception.Message)" -ForegroundColor Red
    throw
} finally {
    Stop-Transcript | Out-Null
    Write-Host "Registro guardado en: $registro"
}