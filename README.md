# Optimizador de Rutas de Reparto

Plataforma SaaS para distribuidoras que surten a tienditas, abarrotes y comercios (refrescos, pan, botanas, agua,
lácteos). El despachador carga los pedidos del día y la plataforma arma **las mejores rutas por camión**: respeta la
capacidad, los horarios de cada tienda y la jornada de cada chofer, y gasta lo menos posible en kilómetros y horas.
El chofer sigue su ruta en el teléfono, registra cada entrega con foto, firma y cobro aunque no tenga señal, y la
tienda ve en un enlace a qué hora llega su pedido.

> **Estado: fase 0 terminada.** Ya hay registro de distribuidoras, inicio de sesión, roles, invitaciones y configuración
> operativa, con aislamiento entre organizaciones probado en la base de datos. La arquitectura y el plan están en
> [`docs/`](docs); el desarrollo sigue el [roadmap](docs/roadmap.md) por fases.

## Qué hace

| Capacidad | Detalle |
|---|---|
| Pedidos | Captura, importación de CSV/Excel con vista previa y errores por fila, y API para ERP. Entregas, recolecciones y envases retornables |
| Clientes | Ubicación geocodificada y revisable en el mapa, varias ventanas de horario por día, tiempo de servicio, notas de acceso y restricciones (refrigeración, vehículo chico) |
| Flota | Depósitos, vehículos con capacidad en varias dimensiones (kg, m³, cajas, tarimas) y habilidades, choferes con turnos, jornada máxima y ausencias |
| **Optimización** | Timefold Solver resuelve el problema de rutas con capacidad y ventanas de horario. Optimización asíncrona con **progreso en vivo en el mapa**, perfiles de objetivos (menos vehículos, menos km, puntualidad, jornadas parejas) y pedidos sin asignar cuando no caben |
| Explicaciones | Por qué un pedido quedó sin asignar y qué regla rompe cada ruta, en lenguaje claro. **¿Dónde cabe?** sugiere las mejores posiciones para un pedido con su costo extra |
| Edición manual | Arrastrar paradas entre rutas en el mapa o en el Gantt con recálculo instantáneo de horarios y reglas; fijar paradas y re-optimizar el resto |
| Escenarios | Copiar un plan y probar variantes ("¿y sin el camión 4?") y compararlas lado a lado |
| Re-optimización en vivo | A media jornada inserta pedidos urgentes o reparte las paradas de un camión descompuesto, sin mover lo ya entregado, y propone el cambio como diferencia |
| App del chofer | PWA instalable con PIN: ruta del día, manifiesto de carga, navegación con Google Maps o Waze, prueba de entrega (foto, firma, cantidades, envases, cobro), incidencias y corte de caja. **Funciona sin señal** y sincroniza sin duplicados |
| Monitoreo | Camiones en vivo, avance de cada ruta, ETA recalculada, alertas de retraso y desvío, entregas fuera de geocerca, recorrido real contra planeado |
| Cliente final | WhatsApp o correo con la ventana estimada y un enlace de seguimiento; el camión se ve solo cuando su parada es la siguiente. Calificación al recibir |
| **Aprendizaje** | Tiempos de servicio reales por cliente, factores de tráfico por zona y hora a partir del GPS, y corrección de ubicaciones mal geocodificadas con las entregas reales |
| Analítica | Entregas a tiempo, OTIF, costo por entrega, km planeados vs. reales, utilización, precisión de ETA, por chofer, cliente y zona; exportación a Excel |
| Integraciones | API keys con alcances, webhooks firmados con reintentos y conector con el [punto de venta](https://github.com/IrvinSegura/Sistema-de-Inventario-y-Facturacion_Back) |

## Arquitectura

Monolito modular (Spring Modulith) con arquitectura limpia dentro de cada módulo, más un motor de ruteo propio
(OSRM o Valhalla) para los tiempos por calle.

```mermaid
flowchart LR
    PANEL[Panel] -->|REST + SSE| API
    PWA[App del chofer] -->|REST, cola offline| API
    TRACK[Seguimiento] -->|REST + SSE| API
    ERP[ERP / POS] <-->|API key / webhooks| API
    subgraph API[Backend Spring Boot]
        orders --> planning
        planning --> dispatch
        dispatch --> tracking
        tracking --> notifications
    end
    API --> DB[(PostgreSQL + PostGIS)]
    API --> OSRM[OSRM / Valhalla]
    API --> S3[(Fotos y firmas)]
    API --> WA[WhatsApp / correo]
```

| Módulo | Responsabilidad |
|---|---|
| `identity` | Usuarios, roles, invitaciones y dispositivos de choferes |
| `organizations` | Configuración operativa y costos de cada distribuidora |
| `geo` | Geocodificación, zonas, matrices de tiempo y distancia, trazos |
| `customers` | Tiendas, ubicaciones, ventanas de horario, restricciones |
| `fleet` | Depósitos, vehículos, choferes, turnos y disponibilidad |
| `orders` | Pedidos, importación y API para ERP |
| `planning` | Escenarios, optimización, explicaciones, edición, publicación y re-optimización |
| `dispatch` | Ejecución: rutas, paradas, prueba de entrega, cobros e incidencias |
| `tracking` | GPS, ETA, retrasos y desvíos |
| `notifications` | WhatsApp, correo, alertas y página de seguimiento |
| `analytics` | KPIs, reportes y aprendizaje |
| `integrations` | API keys, webhooks y conector con el punto de venta |

## Stack

| Capa | Tecnología |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Modulith, JdbcClient, Flyway |
| Optimización | Timefold Solver |
| Datos | PostgreSQL 17 + PostGIS |
| Ruteo | OSRM (por defecto) o Valhalla (camiones), datos de OpenStreetMap |
| Archivos | S3 compatible (se elige en la fase 2) |
| Panel | React, TypeScript, Vite, TanStack Query y Table, MapLibre GL |
| App del chofer | PWA con Workbox e IndexedDB |
| Seguimiento | TypeScript sin framework |
| Infraestructura | Docker Compose, Caddy, GitHub Actions, OpenTelemetry + Grafana |
| Pruebas | JUnit 5, ConstraintVerifier, Testcontainers, ArchUnit, Timefold Benchmarker, Vitest, Playwright, k6 |

## Estructura del repositorio

```
backend/          API y optimizador (Java, Spring Boot)
panel/            panel del despachador y administración (React)
driver-app/       app del chofer (PWA)
tracking-page/    página pública de seguimiento
packages/shared/  cliente HTTP, tipos del OpenAPI y componentes de mapa compartidos
routing/          scripts para descargar, recortar y procesar el mapa de la región
benchmarks/       configuraciones y resultados del benchmark del optimizador
loadtest/         pruebas de carga con k6
deploy/           despliegue en la VM (Compose, Caddy, respaldos)
docs/             documentación de diseño
```

## Cómo correrlo

Se necesita JDK 25 y Docker.

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

El perfil `dev` levanta PostgreSQL + PostGIS con Docker Compose (puerto 5460, solo local), aplica las migraciones y
publica la API en `http://localhost:8080` con su documentación en `/swagger-ui.html`. La configuración local se puede
ajustar copiando [`.env.example`](.env.example) a `.env`.

Las pruebas usan una base de datos real con Testcontainers, así que también necesitan Docker:

```bash
cd backend
./mvnw verify
```

Para los tiempos por calle, se prepara una zona metropolitana con OSRM y se levanta el servicio (los datos son de
© OpenStreetMap, con licencia ODbL):

```bash
routing/prepare-region.sh -100.65,25.45,-99.95,25.95
```

```bash
docker compose --profile routing up -d osrm
```

### API de la fase 0

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/auth/register` | Crea la cuenta y su distribuidora, con quien registra como dueño |
| `POST /api/v1/auth/login`, `/refresh`, `/logout` | Sesión con token de acceso de 15 min y token de renovación rotativo en cookie `HttpOnly` |
| `POST /api/v1/auth/organization-switch` | Cambiar a otra distribuidora de la que se es miembro |
| `GET /api/v1/organization`, `PUT /api/v1/organization/settings` | Configuración operativa: zona horaria, moneda, dimensiones de capacidad, costos, geocerca, reglas de entrega |
| `GET /api/v1/organization/members`, `PUT .../{userId}/role`, `DELETE .../{userId}` | Equipo y roles: dueño, administrador, despachador y consulta |
| `POST /api/v1/organization/invitations`, `POST /api/v1/invitations/acceptance` | Invitar por enlace y aceptar la invitación |

## Documentación

| Documento | Contenido |
|---|---|
| [Arquitectura](docs/architecture.md) | Estilo, módulos y dependencias, eventos, decisiones técnicas, multiempresa, seguridad, observabilidad, pruebas y despliegue |
| [Módulos](docs/modules.md) | Responsabilidad, modelo, casos de uso, API pública, eventos y endpoints de cada módulo |
| [Motor de optimización](docs/optimization.md) | Modelo de Timefold, restricciones, configuración, re-optimización, explicaciones y benchmarks |
| [Modelo de datos](docs/data-model.md) | Tablas por módulo, RLS, PostGIS, particiones e idempotencia |
| [Aplicaciones web](docs/frontends.md) | Panel, app del chofer offline-first y página de seguimiento |
| [Roadmap](docs/roadmap.md) | Fases con su criterio de terminado e ideas para después |
