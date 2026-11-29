<div align="center">

# Optimizador de Rutas de Reparto

**Las mejores rutas por camión para las distribuidoras que surten a la tiendita de la esquina, y el seguimiento de cada entrega hasta la puerta.**

SaaS multiempresa para distribuidoras de refrescos, pan, botanas, agua o lácteos: optimiza el reparto del día con
Timefold, el chofer lo ejecuta en su teléfono aunque no tenga señal y la tienda sigue su pedido en vivo.

[![CI](https://github.com/IrvinSegura/OptimizadorRutasReparto/actions/workflows/ci.yml/badge.svg)](https://github.com/IrvinSegura/OptimizadorRutasReparto/actions/workflows/ci.yml)
[![Nightly](https://github.com/IrvinSegura/OptimizadorRutasReparto/actions/workflows/nightly.yml/badge.svg)](https://github.com/IrvinSegura/OptimizadorRutasReparto/actions/workflows/nightly.yml)
![Java 25](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Modulith](https://img.shields.io/badge/Spring%20Modulith-2.1-6DB33F?logo=spring&logoColor=white)
![Timefold](https://img.shields.io/badge/Timefold-2.7-1F6FEB)
![PostgreSQL + PostGIS](https://img.shields.io/badge/PostgreSQL-17%20%2B%20PostGIS-4169E1?logo=postgresql&logoColor=white)
![React 19](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-7-3178C6?logo=typescript&logoColor=white)
![MapLibre](https://img.shields.io/badge/MapLibre%20GL-6-396CB2?logo=maplibre&logoColor=white)

[Funcionalidades](#funcionalidades) ·
[Resultados](#resultados) ·
[Inicio rápido](#inicio-rápido) ·
[Arquitectura](#arquitectura) ·
[Seguridad](#seguridad) ·
[Pruebas](#pruebas) ·
[Documentación](#documentación)

<br>

<img src="docs/images/plan-map.png" alt="Plan del día optimizado: 80 pedidos repartidos en 5 camiones sobre el mapa de Monterrey, con distancia, costo y emisiones" width="100%">

<sub>80 pedidos en 5 camiones, 0 llegadas tarde y todas las reglas cumplidas: el plan que Timefold arma para la distribuidora de demostración.</sub>

</div>

---

## Tabla de contenido

- [Resumen](#resumen)
- [La app en imágenes](#la-app-en-imágenes)
- [Funcionalidades](#funcionalidades)
  - [Planeación y optimización](#planeación-y-optimización)
  - [Ajuste a mano y escenarios](#ajuste-a-mano-y-escenarios)
  - [App del chofer](#app-del-chofer)
  - [Monitoreo y re-optimización en vivo](#monitoreo-y-re-optimización-en-vivo)
  - [La tienda](#la-tienda)
  - [Aprendizaje y pronóstico](#aprendizaje-y-pronóstico)
  - [Preventa](#preventa)
  - [Analítica e integraciones](#analítica-e-integraciones)
- [Resultados](#resultados)
- [Stack tecnológico](#stack-tecnológico)
- [Inicio rápido](#inicio-rápido)
- [Arquitectura](#arquitectura)
- [Decisiones técnicas](#decisiones-técnicas)
- [Seguridad](#seguridad)
- [Pruebas](#pruebas)
- [Despliegue y operación](#despliegue-y-operación)
- [Estructura del repositorio](#estructura-del-repositorio)
- [Documentación](#documentación)

## Resumen

| | |
|---|---|
| **Problema** | El despachador arma las rutas a mano cada mañana: camiones que salen medio vacíos o se pasan de peso, tiendas que cierran antes de que llegue el pedido y nadie sabe dónde va el camión hasta que vuelve. |
| **Solución** | Un optimizador que respeta capacidad, horarios de cada tienda y jornada de cada chofer y gasta lo menos posible en kilómetros y horas; una app que funciona sin señal y seguimiento en vivo para la oficina y para la tienda. |
| **Para quién** | Distribuidoras con una o varias bodegas y su propia flota que surten tienditas, abarrotes y comercios con preventa o venta en ruta. |
| **Cómo se usa** | Se cargan los pedidos (captura, CSV/Excel o API), se optimiza, se ajusta en el mapa y se publica. Cada chofer recibe su ruta en el teléfono y cada tienda su aviso por WhatsApp o correo. |

> [!TIP]
> Todo corre en local **sin cuentas externas**: WhatsApp y el correo escriben en el log (`WHATSAPP_MODE=log`,
> `EMAIL_MODE=log`), Garage hace de S3 y el motor de ruteo por defecto calcula en línea recta (`ROUTING_ENGINE=haversine`). `npm run seed` llena
> una distribuidora de demostración en Monterrey para probarlo en minutos.

## La app en imágenes

Un día de reparto de la distribuidora de demostración, de la oficina a la puerta de la tienda.

### Panel del despachador

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/images/dashboard.png" alt="Inicio del panel con las rutas de hoy, paradas cerradas, plan de mañana y efectivo cobrado">
      <p><b>Inicio.</b> La operación de hoy de un vistazo: camiones en la calle, avance de cada ruta, efectivo cobrado y el plan de mañana.</p>
    </td>
    <td width="50%" valign="top">
      <img src="docs/images/live-monitoring.png" alt="Monitoreo en vivo con la posición de cada camión en el mapa y el avance de sus paradas">
      <p><b>Monitoreo en vivo.</b> Dónde va cada camión, cuántas paradas lleva y cuánto ha cobrado; desde aquí se re-optimiza el resto del día.</p>
    </td>
  </tr>
</table>

<img src="docs/images/plan-schedule.png" alt="Gantt con el horario de cada camión: turno, esperas y servicio de cada parada">

<p align="center"><sub><b>Horario de las rutas.</b> El turno de cada camión con sus paradas; se arrastra una parada a otra hora o a otro camión y el plan se recalcula al instante.</sub></p>

### App del chofer y página de la tienda

<table>
  <tr>
    <td width="25%" valign="top" align="center">
      <img src="docs/images/driver-ready.png" alt="App del chofer antes de salir: su camión, paradas, horario, cobro y revisión del vehículo">
      <p><sub><b>Listo para salir.</b> Su ruta, lo que va a cobrar y la revisión del camión.</sub></p>
    </td>
    <td width="25%" valign="top" align="center">
      <img src="docs/images/driver-progress.png" alt="App del chofer a media jornada con la siguiente parada y el avance de la ruta">
      <p><sub><b>En ruta.</b> La siguiente parada y el aviso al llegar, por la ubicación del teléfono.</sub></p>
    </td>
    <td width="25%" valign="top" align="center">
      <img src="docs/images/driver-map.png" alt="Mapa de la ruta en la app del chofer, guardado para verse sin señal">
      <p><sub><b>Mapa sin señal.</b> Se guarda en el teléfono y se ve aunque no haya cobertura.</sub></p>
    </td>
    <td width="25%" valign="top" align="center">
      <img src="docs/images/store-tracking.png" alt="Página de seguimiento de la tienda con la hora estimada y el camión en el mapa">
      <p><sub><b>La tienda.</b> Ve la hora estimada y el camión en el mapa cuando es la siguiente entrega.</sub></p>
    </td>
  </tr>
</table>

## Funcionalidades

### Planeación y optimización

- **Pedidos** por captura, importación de CSV o Excel con vista previa y errores por fila, o API para el ERP; entregas,
  recolecciones y envases retornables. Reimportar no duplica: la referencia de cada pedido lo identifica.
- **Clientes** con ubicación geocodificada que se revisa en el mapa, varias ventanas de horario por día, tiempo de
  servicio, notas de acceso y restricciones (refrigeración, solo vehículo chico).
- **Flota** con almacenes, vehículos con capacidad en varias dimensiones (kg, m³, cajas, tarimas), habilidades,
  combustible y almacén de regreso; choferes y vendedores con turnos, jornada máxima y ausencias.
- **Optimización con Timefold Solver** del problema de rutas con capacidad y ventanas de horario, en segundo plano y
  con el **avance en vivo en el mapa**. Perfiles de objetivos: menos vehículos, menos km, puntualidad, jornadas
  parejas o menos emisiones. Lo que no cabe queda como pedido sin asignar, nunca como una ruta imposible.
- **Explicaciones** en lenguaje claro: por qué un pedido quedó fuera y qué regla rompe cada ruta.
- **Zonas restringidas** con polígono, tipos de vehículo que no entran y horario.
- **Huella de carbono**: CO₂ estimado de cada ruta y del plan, comparado entre escenarios.
- **Hoja de ruta y manifiesto de carga** en PDF, por camión o todas las rutas del día en un solo archivo.

### Ajuste a mano y escenarios

- Arrastrar paradas entre rutas en el mapa o en el Gantt con recálculo instantáneo de horarios, costo y reglas.
- **¿Dónde cabe?** sugiere los mejores lugares para un pedido en cada camión, con su costo extra.
- Fijar paradas o rutas completas y volver a optimizar solo el resto.
- Copiar un plan, probar variantes («¿y sin el camión 4?») y compararlas lado a lado.
- Si llegan pedidos después de crear el escenario, se ven los cambios y se actualiza conservando el plan.

### App del chofer

- PWA instalable (y APK para Android con Capacitor) que se activa con un enlace de un solo uso y se abre con PIN.
- Ruta del día, manifiesto de carga y navegación con Google Maps o Waze.
- Prueba de entrega con foto, firma, cantidades, envases y cobro; incidencias con conversación con la oficina y corte
  de caja.
- **Funciona sin señal**: todo entra a una cola local y se sincroniza al volver la conexión, sin duplicados.
- Avisos push cuando la oficina cambia su ruta.

### Monitoreo y re-optimización en vivo

- Camiones en el mapa en tiempo real, avance de cada ruta y ETA recalculada con cada posición.
- Alertas de retraso, desvío, entrega fuera de geocerca y parada fallida; recorrido real contra el planeado.
- **A media jornada**: reordenar lo que falta de una ruta, insertar un pedido urgente o repartir las paradas de un
  camión descompuesto entre los demás, sin mover lo ya entregado. El cambio se propone como diferencia antes de
  aplicarse.

### La tienda

- Aviso por WhatsApp Business o correo con la ventana estimada y un enlace de seguimiento.
- En la página de seguimiento el camión **solo aparece cuando su parada es la siguiente**; antes se ve la ETA.
- Calificación al recibir, reportes a la oficina y baja de los avisos con un clic.

### Aprendizaje y pronóstico

- **Tiempos de servicio reales** por cliente, **factores de tráfico** por tipo de día y franja horaria y ubicaciones mal
  geocodificadas corregidas con las entregas reales. Todo llega como sugerencia para aplicar o descartar.
- **Pronóstico de demanda**: qué tiendas piden mañana (o en la semana) y cuánto, por costumbre del día de la semana,
  semanal o quincenal, y Croston para las que piden cada tantos días. Sale como pedido sugerido con su confianza y la
  precisión de las últimas 4 semanas.

### Preventa

- Cada tienda con su frecuencia de visita (semanal, quincenal o cada 4 semanas) y sus días permitidos.
- Timefold asigna **vendedor y días** con jornadas parejas y zonas compactas, sin mover lo que ya funciona.
- Las rutas del día de cada vendedor salen del mismo motor; el vendedor levanta el pedido en la app, también sin señal,
  y entra solo para la entrega del día siguiente.

### Analítica e integraciones

- Entregas a tiempo, OTIF, precisión de la ETA, fallos por motivo, costo por entrega, km planeados contra reales,
  carga de los camiones y calificación, por día, chofer, cliente y zona; mapa de calor y exportación a Excel.
- **API keys** con alcances y **webhooks firmados** con HMAC y reintentos (`order.delivered`, `route.started`,
  `stop.running_late`…).
- Conector con el [punto de venta](https://github.com/IrvinSegura/Sistema-de-Inventario-y-Facturacion_Back): cada venta
  con entrega se vuelve un pedido una sola vez.

## Resultados

Medido en noviembre de 2026; los detalles y cómo repetirlo están en cada enlace.

**Carga** ([resultados](loadtest/results.md)), con el backend limitado a 4 CPU como la VM de producción:

| Prueba | Resultado |
|---|---|
| 200 choferes al ritmo real de la app y 10 despachadores en Monitoreo, 10 min | 0 % de errores, 1 000 entregas con foto y firma, p95 entre 6 y 43 ms por endpoint |
| Los mismos choferes a 15× ese tráfico (305 peticiones/s) | 0 % de errores; registrar una entrega sube a p95 0.7 s |
| 20 optimizaciones simultáneas de 300 pedidos y 15 camiones | Los 20 planes sin reglas rotas y con todo asignado; el panel sigue en p95 28 ms |

**Calidad del optimizador** con las mismas reglas del producto, contra la mejor solución publicada
([benchmarks](benchmarks/README.md)):

| Conjunto | Tiempo | Factibles | Vehículos de más (promedio) | Distancia frente a la mejor |
|---|---|---:|---:|---|
| [Solomon](benchmarks/results/solomon.md), 56 instancias de 100 clientes | 20 s | 56 / 56 | 1.6 | +10 a +19 % según la familia |
| [Gehring & Homberger](benchmarks/results/homberger.md), 60 instancias de 200 clientes | 60 s | 60 / 60 | 4.4 | +28 % (R1) a +101 % (C2) |

Siempre encuentra un plan que cumple todas las reglas; la distancia de más viene sobre todo de los camiones de más en
las familias agrupadas (C1, C2) con ventanas cerradas. El perfil **Menos vehículos**
([comparación](benchmarks/results/profiles.md)) baja los camiones de más de 2.3 a 1.6 en Solomon y de 4.5 a 3.1 en
Gehring & Homberger, a cambio de cerca del doble de distancia: por eso es una elección del despachador y no la conducta
por defecto.

| Estudio | Resultado |
|---|---|
| [Precisión de la ETA](benchmarks/results/eta.md) | Con horas pico, los factores de tráfico aprendidos bajan el error medio de la primera ETA de 40 a 17.5 min (−56 %); sin patrón que aprender no la empeoran |
| [Pronóstico de demanda](benchmarks/results/forecast.md) | Con 80 % de tiendas que piden en días fijos acierta 86 % de lo que sugiere, cubre 91 % de lo pedido y el error de cantidad baja de 48 % (repetir la semana pasada) a 34 % |
| [Territorio de preventa](benchmarks/results/territory.md) | De 150 a 800 tiendas: cada tienda queda a 0.55 km del centro de su día en vez de 1.31 km a mano, y la diferencia entre el día más cargado y el más ligero baja de unos 50 a 16–27 min |
| Seguridad | 84 de 84 pruebas dinámicas pasan: tokens, aislamiento entre empresas, choferes, API keys, SSRF, entrada, cuentas, transporte y límites |

Los tres estudios usan datos sintéticos; los escenarios y la forma de repetirlos están en cada enlace.

## Stack tecnológico

| Capa | Tecnologías |
|---|---|
| Backend | Java 25, Spring Boot 4.1, Spring Modulith 2.1, `JdbcClient`, Flyway, Spring Security (JWT RS256) |
| Optimización | Timefold Solver 2.7: rutas con capacidad y ventanas de horario, territorios de preventa |
| Datos | PostgreSQL 17 + PostGIS 3.5, Row-Level Security forzado |
| Ruteo | OSRM o Valhalla (costos de camión) con datos de OpenStreetMap; línea recta sin nada que levantar para desarrollar |
| Archivos | S3 compatible: Garage en local, Object Storage de Oracle en producción, enlaces firmados |
| Panel | React 19, TypeScript 7, Vite 8, TanStack Query y Table, MapLibre GL |
| App del chofer | PWA con Workbox e IndexedDB, Android con Capacitor 8 |
| Seguimiento | TypeScript sin framework |
| Pruebas | JUnit 5, ConstraintVerifier, Testcontainers, ArchUnit, Spring Modulith tests, Vitest, Playwright con axe, k6, benchmarks Solomon y Gehring & Homberger |
| Operación | Docker Compose, Caddy, GitHub Actions, OpenTelemetry + Tempo, Prometheus y Grafana, Oracle Cloud (arm64) |

## Inicio rápido

**Requisitos:** JDK 25, Docker y Node 24.

```bash
cp .env.example .env
```

Arranca el backend. El perfil `dev` levanta con Docker Compose PostgreSQL + PostGIS (puerto 5460) y Garage (puerto
3900), ambos solo en localhost, aplica las migraciones y activa Swagger:

```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Las tres apps web son npm workspaces: un solo `npm install` en la raíz las instala todas. Cada una en su terminal:

```bash
npm install
npm run dev -w panel
```

```bash
npm run dev -w driver-app
```

```bash
npm run dev -w tracking-page
```

Con la API arriba, llena una distribuidora de demostración: un almacén en Apodaca, 6 camiones con chofer, 80 clientes
en Monterrey y los pedidos de hoy y de mañana. La cuenta está en [`tools/seed/seed-demo.mjs`](tools/seed/seed-demo.mjs)
y es solo para desarrollo local.

```bash
npm run seed
```

| Servicio | URL |
|---|---|
| Panel del despachador | http://localhost:5173 |
| App del chofer | http://localhost:5174 |
| Página de seguimiento | http://localhost:5175 |
| API y Swagger | http://localhost:8080/swagger-ui.html |

Entra al panel con la cuenta de demostración, crea un escenario en **Planificación** y optimízalo. Para el chofer, en
**Flota** el botón de teléfonos de cada chofer genera su enlace de activación.

<details>
<summary><b>Otras formas de ejecutarlo</b></summary>

- **IntelliJ:** ▶ en `RoutePlannerApplication` con el perfil `dev`.
- **Backend en contenedor:** `docker compose --profile app up -d --build`.
- **Tiempos por calle con OSRM** (datos © OpenStreetMap, licencia ODbL): prepara la zona metropolitana y levanta el
  servicio con `routing/prepare-region.sh -100.65,25.45,-99.95,25.95` y `docker compose --profile routing up -d osrm`.
- **Valhalla en lugar de OSRM:** `docker compose --profile valhalla up -d` y `ROUTING_ENGINE=valhalla`.
- **Observabilidad:** `docker compose --profile observability up -d` levanta Prometheus, Tempo y Grafana en
  http://localhost:3000 (con `TRACING_ENABLED=true` la API manda sus trazas).
- **La app del chofer en un teléfono real:** necesita HTTPS; `DRIVER_APP_HTTPS=1 npm run dev -w driver-app`.
- **Nombres para la demo:** si los choferes se llaman «Chofer 1» a «Chofer 6», `npm run seed:names` les pone nombre.

</details>

> [!NOTE]
> El panel le pasa `/api` a la API en el puerto 8080 (otra dirección con `API_URL`), así la cookie de sesión es del
> mismo origen. La configuración local se ajusta en [`.env.example`](.env.example).

## Arquitectura

Monolito modular (**Spring Modulith**) con **arquitectura limpia** dentro de cada módulo, más un motor de ruteo propio
(OSRM o Valhalla) para los tiempos por calle. Los módulos solo se hablan por su API pública y por eventos; las reglas
se verifican en cada build (`ModularityTests`, `CleanArchitectureTests`). Dentro del backend, cada flecha va del
módulo que usa al que es usado.

```mermaid
flowchart LR
    PANEL[Panel] -->|REST + SSE| API
    PWA[App del chofer] -->|REST, cola offline| API
    TRACK[Seguimiento] -->|REST + SSE| API
    ERP[ERP / punto de venta] <-->|API key / webhooks| API
    subgraph API[Backend Spring Boot]
        planning --> orders
        dispatch --> planning
        tracking --> dispatch
        notifications --> tracking
        sales --> orders
        sales --> planning
        analytics --> dispatch
    end
    API --> DB[(PostgreSQL + PostGIS + RLS)]
    API --> OSRM[OSRM / Valhalla]
    API --> S3[(Fotos y firmas en S3)]
    API --> WA[WhatsApp / correo]
```

### Flujo de un día de reparto

```mermaid
sequenceDiagram
    autonumber
    participant D as Despachador (panel)
    participant P as planning
    participant T as Timefold
    participant X as dispatch
    participant C as Chofer (app)
    participant S as Tienda
    D->>P: Crea el escenario (foto de pedidos y vehículos)
    D->>P: POST /solve
    P->>T: Problema con la matriz de tiempos del motor de ruteo
    T-->>D: Avance por SSE en el mapa
    D->>P: Ajusta a mano y publica
    P-->>X: Evento PlanPublished
    X->>C: Ruta del día
    X->>S: Aviso por WhatsApp o correo con su enlace
    loop En cada parada, con o sin señal
        C->>X: Lote de acciones (llegada, foto, firma, cobro)
        X-->>S: ETA y estado en vivo
    end
```

### Módulos

| Módulo | Responsabilidad |
|---|---|
| `identity` | Usuarios, roles, invitaciones y dispositivos de los choferes |
| `organizations` | Configuración operativa y costos de cada distribuidora |
| `geo` | Geocodificación, zonas, matrices de tiempo y distancia, trazos |
| `customers` | Tiendas, ubicaciones, ventanas de horario y restricciones |
| `fleet` | Almacenes, vehículos, choferes, turnos y disponibilidad |
| `orders` | Pedidos, importación y API para el ERP |
| `planning` | Escenarios, optimización, explicaciones, edición, publicación y re-optimización |
| `dispatch` | Ejecución: rutas, paradas, prueba de entrega, cobros e incidencias |
| `tracking` | GPS, ETA, retrasos y desvíos |
| `notifications` | WhatsApp, correo, push, alertas y página de seguimiento |
| `analytics` | Indicadores, reportes, aprendizaje y pronóstico de demanda |
| `sales` | Preventa: frecuencias de visita, territorio de vendedores, rutas del día y pedidos levantados |
| `integrations` | API keys, webhooks y conector con el punto de venta |
| `shared` | Tenancy, errores RFC 9457, rate limiting y correlation id |

Cada módulo se organiza así:

```
<módulo>/                 API pública del módulo (interfaces, records y eventos que otros módulos pueden usar)
  domain/                 reglas de negocio puras, sin Spring ni base de datos
  application/            casos de uso y transacciones
  infrastructure/         adaptadores: JDBC, OSRM, S3, WhatsApp, configuración
  web/                    controladores REST
```

## Decisiones técnicas

<details open>
<summary><b>Timefold con reglas duras, medias y blandas</b></summary>

Capacidad, ventanas de horario cerradas, jornada máxima y zonas restringidas son reglas duras: un plan que las rompe
no se publica. Los pedidos sin asignar pesan como regla media: el solver prefiere dejar fuera un pedido antes que romper
una regla, y ningún ahorro de kilómetros vale más que un pedido entregado. Km, horas, espera, puntualidad, jornadas
parejas y emisiones son blandas y se pesan según el perfil. Las reglas tienen sus pruebas con `ConstraintVerifier`.
</details>

<details>
<summary><b>Offline primero en la app del chofer</b></summary>

Todo lo que hace el chofer entra a una cola en IndexedDB con un UUID elegido en el teléfono, y las fotos se suben con
un id propio, así que reintentar nunca duplica. El servidor aplica cada lote en el orden en que el teléfono registró
las acciones, con una sola hora de referencia por lote para que el orden no cambie mientras se ordena, y responde por
acción (`APPLIED`, `DUPLICATE`, `REJECTED`, `RETRY`).
</details>

<details>
<summary><b>Aislamiento entre empresas en la base de datos</b></summary>

Cada tabla con datos de una distribuidora tiene Row-Level Security **forzado** y la API se conecta con un rol sin
privilegios de dueño: un `WHERE` olvidado no puede leer datos de otra empresa. Las migraciones corren con el rol dueño
y la aplicación con el restringido, también en las pruebas de integración.
</details>

<details>
<summary><b>Ruteo propio con OSRM o Valhalla</b></summary>

La matriz de tiempos de 300 pedidos son 90 000 pares: con una API comercial sería caro y lento. OSRM corre en la misma
máquina con el mapa de la región, y Valhalla queda como alternativa cuando importan los costos de camión. Para
desarrollar sin preparar el mapa, el motor por defecto calcula en línea recta con una velocidad media.
</details>

<details>
<summary><b>Eventos entre módulos y dependencias en una sola dirección</b></summary>

`planning` publica `PlanPublished` y `PlanWithdrawn` sin saber quién los escucha; `dispatch` los recibe y crea las
rutas del día. Cuando `planning` necesita saber qué ya se entregó para re-optimizar, lo pide por la interfaz
`ExecutionSnapshotProvider`, que `dispatch` implementa: la dependencia apunta de `dispatch` a `planning` y no hay
ciclos.
</details>

<details>
<summary><b>El optimizador se comparte sin acaparar la máquina</b></summary>

Las optimizaciones corren en el proceso de la API, una por organización a la vez y con un tope para todas juntas
(`PLANNER_BUSY` si está lleno). Con 20 optimizaciones simultáneas el panel sigue respondiendo en p95 28 ms. El de
territorios responde `409 TERRITORY_SOLVER_BUSY` en lugar de encolar si otra empresa lo está usando.
</details>

<details>
<summary><b>JdbcClient en lugar de JPA</b></summary>

Las consultas importantes son geoespaciales (PostGIS) o de agregación para la analítica: SQL explícito con
`JdbcClient` deja ver y medir cada consulta, sin carga perezosa ni consultas N+1 ocultas.
</details>

## Seguridad

| Amenaza | Defensa |
|---|---|
| Fuga entre empresas | RLS forzado + rol sin privilegios de dueño + pruebas contra PostgreSQL real que atacan una empresa desde otra |
| Robo de sesión del panel | Access token JWT RS256 de 15 min con el algoritmo fijo (se rechaza `none` o HS256). Refresh token rotativo en cookie `HttpOnly` con ruta limitada |
| CSRF | Los endpoints con cookie exigen el header `X-CSRF-Protection`; CORS solo con los orígenes del panel |
| Fuerza bruta | Bloqueo tras 5 contraseñas equivocadas y límite de 20 intentos por minuto por dirección (Bucket4j) |
| Enumeración de cuentas | Un correo que no existe responde igual que uno bloqueado, también en tiempo |
| Teléfono del chofer perdido | Enlace de activación de un solo uso, PIN con bloqueo tras intentos fallidos y revocación del teléfono desde el panel |
| Contraseñas y PIN | BCrypt; máximo 72 bytes para que nada se ignore en silencio |
| Fotos y firmas | En un bucket privado; solo se ven con enlaces firmados que caducan |
| Integraciones | API keys con alcances en `X-Api-Key`, guardadas como hash. Webhooks firmados con HMAC en `X-Webhook-Signature`, a URLs públicas `https` (se rechazan IPs privadas: SSRF) |
| Secretos guardados | Credenciales de WhatsApp y del correo y secretos de los webhooks cifrados con AES-GCM; son de solo escritura y nunca vuelven al panel |
| Página pública de seguimiento | El token largo y aleatorio es la única credencial, y el camión solo se ve cuando la parada es la siguiente |
| Exposición | CSP `default-src 'none'`, `X-Frame-Options: DENY`, `nosniff`, errores RFC 9457 sin stack traces, actuator en un puerto privado en producción |

Las [pruebas dinámicas](security/checks.mjs) corren cada noche contra un stack aislado con los límites de producción.

## Pruebas

| Parte | Comando | Qué cubre |
|---|---|---|
| Backend | `cd backend && ./mvnw verify` | **288 pruebas**: reglas del optimizador con `ConstraintVerifier`, dominio, reglas de arquitectura y de módulos, e integración contra PostgreSQL + PostGIS real con Testcontainers y el rol restringido para ejercitar RLS |
| Panel | `npm test -w panel` | **84 pruebas**: Gantt y arrastrar paradas, comparar escenarios, re-optimizar y repartir un camión, alertas, mensajes, eventos SSE, analítica, integraciones y preventa |
| App del chofer | `npm test -w driver-app` | **44 pruebas**: cola offline y sincronización, mapa sin señal, PIN, cambios en la ruta, ETAs, manifiesto y preventa |
| Seguimiento | `npm test -w tracking-page` | **21 pruebas**: cliente de la API, formatos y marca de cada distribuidora |
| De punta a punta | `npm run e2e` | **Playwright con axe** contra el stack aislado: el despacho publica, el chofer activa su teléfono y entrega, y la tienda ve «Entregado»; cancelación en la calle; y revisiones de diseño (títulos aplastados, desplazamiento lateral) |
| Carga | [`loadtest/`](loadtest/README.md) | k6 contra un stack aislado limitado a 4 CPU |
| Seguridad | `node security/checks.mjs` | **84 pruebas dinámicas** contra el stack aislado |
| Optimizador | [`benchmarks/`](benchmarks/README.md) | Solomon y Gehring & Homberger contra la mejor solución publicada |

`npm test` en la raíz corre las tres apps web juntas.

La CI corre en GitHub Actions:

| Workflow | Cuándo | Qué hace |
|---|---|---|
| `ci.yml` | Push a `main` y cada pull request | Backend, las tres apps web, pruebas de punta a punta, scripts e imágenes de Docker |
| `nightly.yml` | Cada noche | Pruebas de seguridad dinámicas y una prueba de carga corta contra `main` |
| `benchmarks.yml` | Cada semana | El optimizador contra Solomon, para notar si una regla empeora las rutas |
| `release.yml` | Con cada tag `v*` | Imágenes arm64 y amd64 a GHCR y despliegue a la VM con vuelta atrás |
| `android.yml` | A mano o al cambiar la app del chofer | APK de la app del chofer |

## Despliegue y operación

- **Infraestructura:** una VM de Oracle Cloud (Ampere A1, arm64) con Docker Compose y Caddy con TLS automático para el
  panel, la app del chofer y la página de seguimiento, cada uno en su subdominio.
- **Despliegue continuo:** un tag de versión construye las imágenes y las despliega por SSH; migra, corre una prueba
  de humo y vuelve solo a la versión anterior si falla.
- **Respaldos:** cifrados con `age`, con una prueba mensual de restauración en una base aparte.
- **Monitoreo:** métricas de Prometheus, trazas OpenTelemetry en Tempo, tableros y alertas en Grafana.

Todo el detalle está en [deploy/README.md](deploy/README.md).

## Estructura del repositorio

```
backend/        API y optimizador (Java, Spring Boot, Spring Modulith, Timefold)
panel/          panel del despachador y administración (React)
driver-app/     app del chofer (PWA y Android con Capacitor)
tracking-page/  página pública de seguimiento y portal de la tienda
shared/         código compartido por las tres apps web (tipos de la API, colores de marca y formatos)
routing/        scripts para descargar, recortar y procesar el mapa de la región
docker/         configuración de los servicios locales (PostgreSQL, Garage, observabilidad)
deploy/         producción en la VM: Compose, Caddy, despliegue con vuelta atrás y respaldos cifrados
docs/           mapa de la API y capturas de la app
tools/seed/     datos de demostración para el entorno local (npm run seed)
loadtest/       pruebas de carga con k6 contra un stack aislado
e2e/            pruebas de punta a punta con Playwright de las tres apps juntas
benchmarks/     instancias, mejores resultados conocidos y resultados del optimizador
security/       pruebas de seguridad dinámicas contra el entorno local
```

## Documentación

| Documento | Contenido |
|---|---|
| [API](docs/api.md) | Los endpoints por área y las reglas que no se ven en el contrato |
| [Despliegue](deploy/README.md) | Preparar la VM, desplegar, volver atrás, respaldar y restaurar |
| [Pruebas de carga](loadtest/README.md) | Qué simula cada prueba de k6 y cómo correrla; [resultados](loadtest/results.md) |
| [Benchmarks](benchmarks/README.md) | Solomon y Gehring & Homberger contra los mejores resultados conocidos |

La documentación interactiva de la API está en Swagger (`/swagger-ui.html` con el perfil `dev`).

---

<div align="center">
<sub>Hecho por <a href="https://github.com/IrvinSegura">Irvin Segura</a>.</sub>
</div>
