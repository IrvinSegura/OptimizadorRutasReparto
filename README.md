# Optimizador de Rutas de Reparto

Plataforma SaaS para distribuidoras que surten a tienditas, abarrotes y comercios (refrescos, pan, botanas, agua,
lácteos). El despachador carga los pedidos del día y la plataforma arma **las mejores rutas por camión**: respeta la
capacidad, los horarios de cada tienda y la jornada de cada chofer, y gasta lo menos posible en kilómetros y horas.
El chofer sigue su ruta en el teléfono, registra cada entrega con foto, firma y cobro aunque no tenga señal, y la
tienda ve en un enlace a qué hora llega su pedido.

> **Estado (noviembre de 2026): fases 0 a 3 hechas, y la 4 y la 5 casi completas.** Se planifica el día
> (pedidos, catálogos, optimización con Timefold, mapa, Gantt y PDF), el chofer ejecuta su ruta en la app aunque
> pierda la señal, el despachador la sigue en vivo y la tienda recibe el aviso por WhatsApp o correo con su enlace de
> seguimiento. A media jornada se reordena lo que falta o se reparten las paradas de un camión descompuesto; la
> analítica aprende tiempos de servicio, tráfico y ubicaciones, y otros sistemas, como el punto de venta, se conectan
> con API keys y webhooks. Está listo para producción: despliegue con vuelta atrás y respaldos cifrados,
> observabilidad, [pruebas de carga](#resultados), benchmarks y una revisión de seguridad.
> Lo que falta, incluidas las pruebas manuales, está en [Pendiente](#pendiente).

## Qué hace

| Capacidad | Detalle |
|---|---|
| Pedidos | Captura, importación de CSV/Excel con vista previa y errores por fila, y API para ERP. Entregas, recolecciones y envases retornables |
| Clientes | Ubicación geocodificada y revisable en el mapa, varias ventanas de horario por día, tiempo de servicio, notas de acceso y restricciones (refrigeración, vehículo chico) |
| Flota | Depósitos, vehículos con capacidad en varias dimensiones (kg, m³, cajas, tarimas), habilidades, combustible con su consumo y almacén de regreso si termina el día en otro, choferes y vendedores con turnos, jornada máxima y ausencias |
| Huella de carbono | CO₂ estimado de cada ruta y del plan, comparado entre escenarios, y el real de las rutas cerradas en la analítica |
| **Optimización** | Timefold Solver resuelve el problema de rutas con capacidad y ventanas de horario. Optimización asíncrona con **progreso en vivo en el mapa**, perfiles de objetivos (menos vehículos, menos km, puntualidad, jornadas parejas, menos emisiones) y pedidos sin asignar cuando no caben |
| Explicaciones | Por qué un pedido quedó sin asignar y qué regla rompe cada ruta, en lenguaje claro. **¿Dónde cabe?** sugiere las mejores posiciones para un pedido con su costo extra |
| Edición manual | Arrastrar paradas entre rutas en el mapa o en el Gantt con recálculo instantáneo de horarios, costo y reglas; fijar paradas o rutas y re-optimizar el resto |
| Escenarios | Copiar un plan y probar variantes ("¿y sin el camión 4?") y compararlas lado a lado |
| Re-optimización en vivo | A media jornada inserta pedidos urgentes o reparte las paradas de un camión descompuesto, sin mover lo ya entregado, y propone el cambio como diferencia |
| App del chofer | PWA instalable con PIN: ruta del día, manifiesto de carga, navegación con Google Maps o Waze, prueba de entrega (foto, firma, cantidades, envases, cobro), incidencias y corte de caja. **Funciona sin señal** y sincroniza sin duplicados |
| Monitoreo | Camiones en vivo, avance de cada ruta, ETA recalculada, alertas de retraso y desvío, entregas fuera de geocerca, recorrido real contra planeado |
| Cliente final | WhatsApp o correo con la ventana estimada y un enlace de seguimiento; el camión se ve solo cuando su parada es la siguiente. Calificación al recibir |
| **Aprendizaje** | Tiempos de servicio reales por cliente, factores de tráfico por tipo de día y franja horaria (con el antes y el después de la ETA) y ubicaciones mal geocodificadas corregidas con las entregas reales; todo como sugerencia para aplicar o descartar |
| Pronóstico de demanda | Qué tiendas piden mañana (o en la semana) y cuánto: costumbre por día de la semana, semanal o quincenal, y Croston para las que piden cada tantos días. Sale como pedido sugerido para crear o descartar, con su precisión de las últimas 4 semanas ([estudio](benchmarks/results/forecast.md)) |
| **Preventa** | Cada tienda con su frecuencia de visita (semanal, quincenal o cada 4 semanas); Timefold le asigna vendedor y días con jornadas parejas y zonas compactas, sin mover lo que ya funciona. Las rutas del día se ordenan con el mismo motor y el vendedor levanta el pedido en la app, también sin señal; entra solo para la entrega del día siguiente |
| Analítica | Entregas a tiempo, OTIF, precisión de ETA, fallos por motivo, costo por entrega, km planeados vs. reales, carga de los camiones y calificación, por día, chofer, cliente y zona de reparto; mapa de calor y exportación a Excel |
| Integraciones | API keys con alcances, webhooks firmados con reintentos y conector con el [punto de venta](https://github.com/IrvinSegura/Sistema-de-Inventario-y-Facturacion_Back): cada venta con entrega se vuelve un pedido una sola vez |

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
| `analytics` | KPIs, reportes, aprendizaje y pronóstico de demanda |
| `sales` | Preventa: frecuencias de visita, territorio de vendedores, rutas del día y pedidos levantados |
| `integrations` | API keys, webhooks y conector con el punto de venta |

## Stack

| Capa | Tecnología |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Modulith, JdbcClient, Flyway |
| Optimización | Timefold Solver |
| Datos | PostgreSQL 17 + PostGIS |
| Ruteo | OSRM (por defecto) o Valhalla (camiones), datos de OpenStreetMap |
| Archivos | S3 compatible: Garage en local, Object Storage de Oracle en producción |
| Panel | React, TypeScript, Vite, TanStack Query y Table, MapLibre GL |
| App del chofer | PWA con Workbox e IndexedDB |
| Seguimiento | TypeScript sin framework |
| Infraestructura | Docker Compose, GitHub Actions, Caddy, OpenTelemetry + Tempo, Prometheus y Grafana |
| Pruebas | JUnit 5, ConstraintVerifier, Testcontainers, ArchUnit, Vitest, Playwright con axe, k6 y benchmarks Solomon y Gehring & Homberger |

## Estructura del repositorio

```
backend/          API y optimizador (Java, Spring Boot)
panel/            panel del despachador y administración (React)
driver-app/       app del chofer (PWA y Android con Capacitor)
tracking-page/    página pública de seguimiento y portal de la tienda
shared/           código compartido por las tres apps web (tipos de la API, colores de marca y formatos)
routing/          scripts para descargar, recortar y procesar el mapa de la región
docker/           configuración de los servicios locales (Garage, PostgreSQL, observabilidad)
deploy/           producción en la VM: Compose, Caddy, despliegue con vuelta atrás y respaldos cifrados
tools/seed/       datos de demostración para probar el panel contra la API local (npm run seed)
loadtest/         pruebas de carga con k6 contra un stack aislado
e2e/              pruebas de punta a punta con Playwright de las tres apps juntas, contra ese stack
benchmarks/       instancias, mejores resultados conocidos y resultados del optimizador
security/         pruebas de seguridad dinámicas contra el entorno local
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

Con la API arriba, el panel corre con Node 24. Las tres apps web son npm workspaces: un solo `npm install` en la
raíz las instala todas con un único `package-lock.json`, y `npm run build` o `npm test` en la raíz corren las tres.

```bash
npm install
npm run dev -w panel
```

Queda en `http://localhost:5173` y le pasa `/api` a la API en el puerto 8080 (otra dirección con `API_URL`), así la
cookie de sesión es del mismo origen. Para probarlo con datos, `npm run seed` (desde la raíz) crea una organización de
demostración con un almacén en Apodaca, 6 camiones con chofer, 80 clientes en Monterrey y los pedidos de hoy y de
mañana; la cuenta está en [`tools/seed/seed-demo.mjs`](tools/seed/seed-demo.mjs) y es solo para desarrollo local. Si la
demo es de antes y sus choferes se llaman «Chofer 1» a «Chofer 6», `npm run seed:names` les pone nombre.

El perfil `dev` también levanta Garage, el almacenamiento S3 local de las fotos y firmas (puerto 3900, solo local).
La app del chofer corre igual que el panel y queda en `http://localhost:5174`:

```bash
npm run dev -w driver-app
```

En **Flota** del panel, el botón de teléfonos de cada chofer genera el enlace de activación. Para abrirla en un
teléfono real hace falta HTTPS.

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

### API de la fase 1

Las cantidades (capacidad de vehículos, demanda de pedidos) van en unidades base de cada dimensión de capacidad de la
organización y en su mismo orden: gramos, cm³ o piezas. El dinero va en centavos.

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/geo/geocode` | Buscar el punto de una dirección |
| `GET/POST /api/v1/customers`, `GET/PUT/DELETE .../{id}`, `.../{id}/locations` | Clientes y sus ubicaciones con horario por día |
| `POST /api/v1/customers/import?dryRun=` | Importar clientes desde CSV o Excel, todo o nada |
| `GET /api/v1/customers/locations/review`, `PUT .../locations/{id}/point` | Revisar y colocar en el mapa los puntos dudosos |
| `GET/POST /api/v1/depots`, `/vehicles`, `/drivers` y `PUT/DELETE .../{id}` | Almacenes, vehículos y choferes (administradores) |
| `PUT /api/v1/drivers/{id}/shifts` | Turnos semanales de un chofer |
| `GET/PUT /api/v1/availability/{fecha}` | Qué vehículos salen el día y con quién: lo guardado o la propuesta de los turnos |
| `GET/POST /api/v1/orders`, `GET/PUT .../{id}` | Pedidos por fecha, estado o cliente; editar con `version` para no pisar cambios |
| `POST /api/v1/orders/{id}/cancel`, `.../reschedule` | Cancelar o mover a otro día |
| `POST /api/v1/orders/import?serviceDate=&dryRun=` | Importar pedidos desde CSV o Excel; la referencia evita duplicados al reimportar |
| `GET /api/v1/plans?date=`, `POST /api/v1/plans`, `GET .../{id}` | Escenarios del día: foto de pedidos y vehículos, perfil de pesos y tiempo límite (5–600 s) |
| `POST /api/v1/plans/{id}/solve`, `.../stop` | Optimizar en segundo plano (202) o detenerlo conservando el mejor plan |
| `GET /api/v1/plans/{id}/events` | Avance de la optimización por server-sent events (`status` al conectar, luego `progress`) |
| `GET /api/v1/plans/{id}/explanation`, `.../geometry` | Por qué quedó fuera cada pedido y qué reglas duras rompe el plan; trazo de cada ruta |
| `POST /api/v1/plans/{id}/publish`, `.../unpublish`, `DELETE .../{id}` | Publicar el plan del día (pedidos a planificados), retirarlo o archivar el escenario |
| `GET /api/v1/plans/{id}/routes/{vehicleId}/route-sheet.pdf`, `.../manifest.pdf` | Hoja de ruta y manifiesto de carga de un vehículo en PDF |
| `GET /api/v1/plans/{id}/route-sheets.pdf` | Todas las rutas del día en un solo PDF para imprimir: hoja de ruta y manifiesto de cada una |
| `GET /api/v1/plans/{id}/changes`, `POST .../refresh` | Pedidos nuevos o que ya no están desde la foto del escenario, y actualizarlo conservando el plan |
| `GET /api/v1/plans/{id}/stops/{visitId}/placements`, `POST .../move`, `.../pin` | Ajuste a mano de un borrador: el mejor lugar en cada camión con su costo, mover la parada y fijarla o soltarla |
| `POST /api/v1/plans/{id}/routes/{vehicleId}/lock` | Fijar o soltar una ruta completa antes de volver a optimizar |
| `GET /api/v1/orders/{id}/insertion-options`, `POST .../add-to-route` | **Agregar a una ruta** publicada un pedido suelto sin mover lo ya visitado |

Dentro de un plan, las horas van en segundos desde la medianoche local del día de servicio. Las optimizaciones corren
en este proceso, una por organización a la vez: si la aplicación se reinicia a media optimización, el escenario se
queda en `SOLVING` hasta que alguien lo detenga con `.../stop`. La base de datos impide tener dos planes publicados
para el mismo día y almacén, y publicar falla si algún pedido se canceló o se movió a otro día después de crear el
escenario. Un día se planea para todos los almacenes a la vez o almacén por almacén, sin mezclar: publicar un plan de
todos los almacenes reemplaza los planes de cada uno (`PLAN_FOR_ALL_DEPOTS` impide publicar el de un almacén encima).
Los pedidos no tienen almacén, así que un escenario de un almacén concreto incluye los pedidos del día que no lleva
ya el plan publicado de otro almacén, y publicarlo falla con `ORDERS_ON_ANOTHER_PLAN` si otro almacén publicó
después alguno de sus pedidos. Los PDF salen en el idioma de la organización (español si su `locale` es `es-*`, inglés si no).

### API de la fase 2

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/drivers/{id}/devices/activation`, `GET .../devices`, `DELETE .../devices/{deviceId}` | Enlace de activación de un solo uso para el teléfono del chofer, sus teléfonos y revocar uno |
| `POST /api/v1/auth/driver/activation`, `/auth/driver/login` | El teléfono elige su PIN con el enlace y después entra con él |
| `GET /api/v1/driver/routes/today` | La ruta del día del chofer, con paradas, pedidos y ventanas |
| `POST /api/v1/driver/actions:batch` | Hasta 100 acciones de la cola offline; cada una se aplica una vez por su UUID (`APPLIED`, `DUPLICATE`, `REJECTED`, `RETRY`) |
| `PUT /api/v1/driver/files/{id}` | Subir una foto o firma con el id que eligió el teléfono; repetirlo no hace nada |
| `POST /api/v1/driver/locations:batch` | Hasta 500 puntos GPS; responde cuántos se guardaron y si conviene marcar llegada |
| `GET /api/v1/routes?date=`, `GET .../{id}` | Rutas del día con su avance, cobro y alertas; detalle con paradas y pedidos |
| `POST /api/v1/stops/{id}/reassign`, `.../cancel` | Mover una parada pendiente a otra ruta o cancelarla |
| `GET /api/v1/stops/{id}/proof`, `POST .../proof/review` | Prueba de entrega con enlaces firmados a fotos y firma; revisar una fuera de geocerca |
| `GET /api/v1/incidents?date=&status=`, `POST .../{id}/resolve` | Incidencias del día y atenderlas |
| `GET /api/v1/tracking/positions?date=`, `GET /api/v1/tracking/routes/{id}` | Última posición de cada camión; ETA, trazo planeado y recorrido real de una ruta |
| `GET /api/v1/tracking/events?date=` | Cambios del día en vivo por server-sent events (`position`, `route`, `eta`) |
| `GET/POST /api/v1/incidents/{id}/messages`, `GET /api/v1/driver/incidents`, `POST .../{id}/messages` | Conversación de cada incidencia entre la oficina y el chofer |
| `GET/PUT/DELETE /api/v1/driver/push` | Suscribir el teléfono del chofer a los avisos de cambios en su ruta |

### API de la fase 3

| Endpoint | Para qué |
|---|---|
| `PUT/DELETE /api/v1/notifications/whatsapp` | Conectar o quitar el número de WhatsApp Business; los secretos nunca se leen de vuelta |
| `GET/PUT /api/v1/notifications/settings` | Plantillas de cada tipo de aviso (WhatsApp y correo) y configuración del correo |
| `GET /api/v1/notifications?date=`, `.../stops/{stopId}` | Avisos del día y lo que se le dijo a la tienda de una parada, con su calificación |
| `GET/POST /api/v1/webhooks/whatsapp/{channelKey}` | Webhook firmado de Meta: marca los mensajes como entregados y leídos |
| `GET /api/v1/public/track/{token}`, `.../events` | Página pública de seguimiento: ETA en vivo y el camión solo cuando su parada es la siguiente |
| `POST /api/v1/public/track/{token}/rating`, `.../requests`, `.../unsubscribe` | Calificar una vez, reportar o avisar algo a la oficina y dejar de recibir avisos |
| `GET /api/v1/ratings?date=` | Calificaciones del día |
| `GET /api/v1/alerts`, `POST .../{id}/acknowledgement` | Alertas internas: retraso, desvío, entrega fuera de geocerca y parada fallida |
| `GET /api/v1/customer-requests?from=&to=`, `POST .../{id}/reply` | Reportes de las tiendas (hasta 31 días) y responderlos por WhatsApp y correo |
| `GET /api/v1/incident-threads?from=&to=` | Conversaciones con choferes de varios días, para la bandeja «Mensajes» |

En local los dos canales escriben en el log (`WHATSAPP_MODE=log`, `EMAIL_MODE=log`).

### API de la fase 4

| Endpoint | Para qué |
|---|---|
| `GET/POST /api/v1/zones`, `PUT/DELETE .../{id}` | Zonas restringidas: polígono, tipos de vehículo que no entran y horario |
| `GET /api/v1/routes/reoptimization` | Rutas sin terminar que mejoran al reordenar lo que falta, la de mayor ganancia primero |
| `GET/POST /api/v1/routes/{id}/reoptimization` | Nuevo orden de lo que falta de una ruta como diferencia, y aplicarlo (`409 ROUTE_CHANGED` si cambió mientras se revisaba) |
| `GET/POST /api/v1/routes/{id}/redistribution` | Repartir las paradas de un camión descompuesto entre las otras rutas del día |
| `GET /api/v1/analytics/summary`, `/drivers`, `/customers`, `/heatmap` (`?from=&to=`) | Resultados de un periodo de hasta 93 días: resumen, choferes, clientes y mapa de calor |
| `GET /api/v1/analytics/export.xlsx?from=&to=` | Los resultados en Excel, con cada parada |
| `POST /api/v1/analytics/refresh?from=&to=` | Rehacer los hechos del periodo; normalmente se actualizan solos |
| `GET /api/v1/analytics/suggestions/service-times`, `POST .../{locationId}/dismiss` | Tiempos de servicio aprendidos; se aplican con `PUT /api/v1/customers/locations/{id}/service-time` |

### API de la fase 5

| Endpoint | Para qué |
|---|---|
| `GET/POST /api/v1/integrations/api-keys`, `DELETE .../{id}` | API keys con alcances (`orders:read`, `orders:write`, `routes:read`) que se mandan en `X-Api-Key` |
| `GET/POST /api/v1/integrations/webhooks`, `PUT/DELETE .../{id}` | Webhooks firmados con HMAC: `order.delivered`, `order.failed`, `route.started`, `route.completed`, `stop.running_late` |
| `POST .../webhooks/{id}/secret`, `.../test` | Rotar el secreto y mandar un evento de prueba |
| `GET .../webhooks/{id}/deliveries`, `POST .../deliveries/{deliveryId}/retry` | Historial de envíos de 30 días y reenviar uno |
| `POST /api/v1/orders/pos-sales`, `.../pos-sales/{folio}/cancel` | Conector del punto de venta (API key `orders:write`): la venta con entrega se vuelve pedido una vez por folio, y se cancela si aún no sale |

Los secretos se muestran una sola vez y los envíos fallidos se reintentan durante unas 21 h.

### API de preventa y pronóstico

| Endpoint | Para qué |
|---|---|
| `GET /api/v1/analytics/suggestions/demand?date=`, `POST .../{locationId}/dismiss?date=` | Pedidos que se esperan ese día (hasta 7 adelante) con su confianza, y la precisión reciente |
| `GET /api/v1/sales/visit-plans`, `PUT/DELETE .../{locationId}`, `POST .../visit-plans:add-all` | Frecuencia, días permitidos y minutos por visita de cada tienda |
| `POST /api/v1/sales/territories`, `GET .../{id}`, `POST .../{id}/apply` | Optimizar en segundo plano qué vendedor visita cada tienda y qué días, revisarlo y aplicarlo |
| `GET /api/v1/sales/routes?date=`, `POST /api/v1/sales/routes:build?date=` | Rutas de los vendedores para un día (`409 SALES_DAY_STARTED` si ya registraron visitas) |
| `GET /api/v1/driver/sales/today`, `POST /api/v1/driver/sales/actions:batch` | App del vendedor: sus tiendas con lo que suelen pedir, y pedidos o «no pidió» sin duplicados |

## Resultados

Medido en noviembre de 2026; los detalles y cómo repetirlo están en cada enlace.

**Carga** ([resultados](loadtest/results.md)), con el backend limitado a 4 CPU como la VM de producción:

| Prueba | Resultado |
|---|---|
| 200 choferes al ritmo real de la app y 10 despachadores en Monitoreo, 10 min | 0 % de errores, 1 000 entregas con foto y firma, p95 entre 6 y 43 ms por endpoint |
| Los mismos choferes a 15× ese tráfico (305 peticiones/s) | 0 % de errores; registrar una entrega sube a p95 0.7 s |
| 20 optimizaciones simultáneas de 300 pedidos y 15 camiones | Los 20 planes sin reglas rotas y con todo asignado; el panel sigue en p95 28 ms; con 4 a la vez, la última sale a los 2.5 min |

**Calidad del optimizador**, con las mismas reglas del producto contra la mejor solución conocida
([benchmarks](benchmarks/README.md)):

| Conjunto | Tiempo | Factibles | Vehículos de más (promedio) | Distancia frente a la mejor |
|---|---|---:|---:|---|
| [Solomon](benchmarks/results/solomon.md), 56 instancias de 100 clientes | 20 s | 56 / 56 | 1.6 | +10 a +19 % según la familia |
| [Gehring & Homberger](benchmarks/results/homberger.md), 60 instancias de 200 clientes | 60 s | 60 / 60 | 4.4 | +28 % (R1) a +101 % (C2) |

Siempre encuentra un plan que cumple todas las reglas, pero usa más camiones que lo mejor publicado, sobre todo en
las familias agrupadas (C1, C2) con ventanas cerradas; el resto de la distancia viene de esos camiones de más.

El perfil **Menos vehículos** cambia km por camiones: además de triplicar el costo fijo, premia vaciar las rutas cortas
parada por parada. En una misma corrida de los dos perfiles ([comparación](benchmarks/results/profiles.md)) bajó los
camiones de más de 2.3 a 1.6 en Solomon (iguala la mejor solución en 9 instancias en vez de 1) y de 4.5 a 3.1 en
Gehring & Homberger, con todas las instancias factibles, a cambio de cerca del doble de distancia frente a la mejor.
Con un tope para que no pesara más que los km ya no quitaba camiones, así que es una elección del despachador y no la
conducta por defecto.

**Precisión de la ETA** ([estudio](benchmarks/results/eta.md)), simulado con el mismo antes y después de la pantalla
Resultados: con horas pico, los factores de tráfico aprendidos bajan el error medio de la primera ETA de 40 a 17.5 min
(−56 %), y sin patrón que aprender no la empeoran. Falta repetirlo con operación real.

**Pronóstico de demanda** ([estudio](benchmarks/results/forecast.md)), con tiendas sintéticas de 16 semanas: en una
operación habitual (80 % pide en días fijos) acierta 86 % de lo que sugiere, cubre 91 % de lo pedido y el error de
cantidad baja de 48 % (repetir la semana pasada) a 34 %; con tiendas quincenales, de 104 % a 40 %. Sin patrón no hay
qué aprender y lo dice con confianza baja. Falta medirlo con pedidos reales.

**Territorio de preventa** ([estudio](benchmarks/results/territory.md)), con ciudades sintéticas de 150 a 800 tiendas
y 3 a 10 vendedores, 30 s por corrida: frente a rebanar el mapa a mano, cada tienda queda en promedio a 0.55 km del
centro de su día en vez de 1.31 km (0.86 en vez de 1.06 con 800 tiendas) y la diferencia entre el día más cargado y el
más ligero de un vendedor baja de unos 50 a entre 16 y 27 min, siempre sin pasar el tope por día. Al agregar 10 % de
tiendas cambia el vendedor o el día de 1 % a 14 % de las que ya tenían. En la ciudad grande, partir de cero en vez de
del barrido dejaba los días más dispersos que a mano; por eso el primer territorio parte del barrido.

**Seguridad**: 84 de 84 pruebas dinámicas pasan (tokens, aislamiento entre
empresas, choferes, API keys, SSRF, entrada, cuentas, transporte y límites). Se encontró y corrigió que el bloqueo de
cuenta revelaba qué correos están registrados.

## Pendiente

### Pruebas manuales

- **Fase 1**: medir el día de 300 pedidos con OSRM. Hoy se midió con tiempos en línea recta.
- **Fase 2**: probar la app del chofer en un teléfono real con modo avión.
- **Fase 3**: probar con un número de WhatsApp real y plantillas aprobadas en Meta.

### Para cerrar la fase 5

- Demo pública con datos sintéticos de una ciudad real, desplegada en la VM.
- Que cualquiera lo levante completo con `docker compose up`: hoy Compose levanta la base, el almacenamiento y el
  backend, pero el panel y las apps corren con `npm run dev`.
- Decirle al despachador su lugar en la fila cuando varias empresas optimizan a la vez
  ([resultados de carga](loadtest/results.md)).

### Para cerrar la fase 4

- Publicar el antes y el después de la ETA con los factores de tráfico, con datos de operación real (el cálculo ya
  existe y está validado en simulación).
- Factores de tráfico por zona de reparto.
- Quitar camiones sin pagarlo en km: la regla de «Menos vehículos» solo lo logra pesando más que la distancia. Lo
  siguiente sería una búsqueda en dos etapas (primero vaciar rutas, luego pulir km) dentro de la misma corrida.

### Preventa y pronóstico

- Probar la app del vendedor en un teléfono real y medir el pronóstico con pedidos reales. Después, un modelo de
  aprendizaje automático si le gana a los métodos actuales.

## Documentación

| Documento | Contenido |
|---|---|
| [Despliegue](deploy/README.md) | Preparar la VM, desplegar, volver atrás, respaldar y restaurar |
| [Pruebas de carga](loadtest/README.md) | Qué simula cada prueba de k6 y cómo correrla; [resultados](loadtest/results.md) |
| [Benchmarks](benchmarks/README.md) | Solomon y Gehring & Homberger contra los mejores resultados conocidos |