# API

La API completa, con cada petición y respuesta, está en Swagger (`http://localhost:8080/swagger-ui.html` con el perfil
`dev`). Esta página es el mapa: qué endpoints hay en cada área y las reglas que no se ven en el contrato.

Convenciones:

- Todo vive bajo `/api/v1` y, salvo lo público, pide `Authorization: Bearer <token>`.
- Las cantidades (capacidad de vehículos, demanda de pedidos) van en las unidades base de cada dimensión de capacidad de
  la organización y en su mismo orden: gramos, cm³ o piezas. El dinero va en centavos.
- Dentro de un plan, las horas van en segundos desde la medianoche local del día de servicio.
- Los errores siguen RFC 9457 (`application/problem+json`) con un `code` estable y el `correlationId` de la petición.
- Editar algo que otro pudo cambiar pide su `version`; si cambió, responde `409` en lugar de pisar el cambio.

## Contenido

- [Cuenta, organización y equipo](#cuenta-organización-y-equipo)
- [Clientes, flota y pedidos](#clientes-flota-y-pedidos)
- [Planeación y optimización](#planeación-y-optimización)
- [App del chofer](#app-del-chofer)
- [Despacho y monitoreo](#despacho-y-monitoreo)
- [Avisos y seguimiento de la tienda](#avisos-y-seguimiento-de-la-tienda)
- [Re-optimización y zonas](#re-optimización-y-zonas)
- [Analítica y aprendizaje](#analítica-y-aprendizaje)
- [Preventa y pronóstico](#preventa-y-pronóstico)
- [Integraciones](#integraciones)

## Cuenta, organización y equipo

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/auth/register` | Crea la cuenta y su distribuidora, con quien registra como dueño |
| `POST /api/v1/auth/login`, `/refresh`, `/logout` | Sesión con token de acceso de 15 min y token de renovación rotativo en cookie `HttpOnly` |
| `POST /api/v1/auth/organization-switch` | Cambiar a otra distribuidora de la que se es miembro |
| `GET /api/v1/organization`, `PUT /api/v1/organization/settings` | Configuración operativa: zona horaria, moneda, dimensiones de capacidad, costos, geocerca, reglas de entrega |
| `GET /api/v1/organization/members`, `PUT .../{userId}/role`, `DELETE .../{userId}` | Equipo y roles: dueño, administrador, despachador y consulta |
| `POST /api/v1/organization/invitations`, `POST /api/v1/invitations/acceptance` | Invitar por enlace y aceptar la invitación |

## Clientes, flota y pedidos

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/geo/geocode` | Buscar el punto de una dirección |
| `GET/POST /api/v1/customers`, `GET/PUT/DELETE .../{id}`, `.../{id}/locations` | Clientes y sus ubicaciones con horario por día |
| `POST /api/v1/customers/import?dryRun=` | Importar clientes desde CSV o Excel, todo o nada |
| `GET /api/v1/customers/locations/review`, `PUT .../locations/{id}/point` | Revisar y colocar en el mapa los puntos dudosos |
| `GET/POST /api/v1/depots`, `/vehicles`, `/drivers` y `PUT/DELETE .../{id}` | Almacenes, vehículos, choferes y vendedores (administradores) |
| `PUT /api/v1/drivers/{id}/shifts` | Turnos semanales de un chofer |
| `GET/PUT /api/v1/availability/{fecha}` | Qué vehículos salen el día y con quién: lo guardado o la propuesta de los turnos |
| `GET/POST /api/v1/orders`, `GET/PUT .../{id}` | Pedidos por fecha, estado o cliente |
| `POST /api/v1/orders/{id}/cancel`, `.../reschedule` | Cancelar o mover a otro día |
| `POST /api/v1/orders/import?serviceDate=&dryRun=` | Importar pedidos desde CSV o Excel; la referencia evita duplicados al reimportar |

## Planeación y optimización

| Endpoint | Para qué |
|---|---|
| `GET /api/v1/plans?date=`, `POST /api/v1/plans`, `GET .../{id}` | Escenarios del día: foto de pedidos y vehículos, perfil de pesos y tiempo límite (5–600 s) |
| `POST /api/v1/plans/{id}/solve`, `.../stop` | Optimizar en segundo plano (`202`) o detenerlo conservando el mejor plan |
| `GET /api/v1/plans/{id}/events` | Avance de la optimización por server-sent events (`status` al conectar, luego `progress`) |
| `GET /api/v1/plans/{id}/explanation`, `.../geometry` | Por qué quedó fuera cada pedido y qué reglas duras rompe el plan; trazo de cada ruta |
| `POST /api/v1/plans/{id}/publish`, `.../unpublish`, `DELETE .../{id}` | Publicar el plan del día (pedidos a planificados), retirarlo o archivar el escenario |
| `GET /api/v1/plans/{id}/routes/{vehicleId}/route-sheet.pdf`, `.../manifest.pdf` | Hoja de ruta y manifiesto de carga de un vehículo en PDF |
| `GET /api/v1/plans/{id}/route-sheets.pdf` | Todas las rutas del día en un solo PDF para imprimir: hoja de ruta y manifiesto de cada una |
| `GET /api/v1/plans/{id}/changes`, `POST .../refresh` | Pedidos nuevos o que ya no están desde la foto del escenario, y actualizarlo conservando el plan |
| `GET /api/v1/plans/{id}/stops/{visitId}/placements`, `POST .../move`, `.../pin` | Ajuste a mano de un borrador: el mejor lugar en cada camión con su costo, mover la parada y fijarla o soltarla |
| `POST /api/v1/plans/{id}/routes/{vehicleId}/lock` | Fijar o soltar una ruta completa antes de volver a optimizar |
| `GET /api/v1/orders/{id}/insertion-options`, `POST .../add-to-route` | Agregar a una ruta publicada un pedido suelto sin mover lo ya visitado |

Reglas de la planeación:

- Las optimizaciones corren en el proceso de la API, una por organización a la vez. Si la aplicación se reinicia a
  media optimización, el escenario se queda en `SOLVING` hasta que alguien lo detenga con `.../stop`.
- La base de datos impide tener dos planes publicados para el mismo día y almacén, y publicar falla si algún pedido se
  canceló o se movió a otro día después de crear el escenario.
- Un día se planea para todos los almacenes a la vez o almacén por almacén, sin mezclar: publicar un plan de todos los
  almacenes reemplaza los de cada uno (`PLAN_FOR_ALL_DEPOTS` impide publicar el de un almacén encima).
- Los pedidos no tienen almacén, así que el escenario de un almacén incluye los pedidos del día que no lleva ya el plan
  publicado de otro, y publicarlo falla con `ORDERS_ON_ANOTHER_PLAN` si otro almacén publicó después alguno de ellos.
- Los PDF salen en el idioma de la organización (español si su `locale` es `es-*`, inglés si no).

## App del chofer

| Endpoint | Para qué |
|---|---|
| `POST /api/v1/drivers/{id}/devices/activation`, `GET .../devices`, `DELETE .../devices/{deviceId}` | Enlace de activación de un solo uso para el teléfono del chofer, sus teléfonos y revocar uno |
| `POST /api/v1/auth/driver/activation`, `/auth/driver/login` | El teléfono elige su PIN con el enlace y después entra con él |
| `GET /api/v1/driver/routes/today` | La ruta del día del chofer, con paradas, pedidos y ventanas |
| `POST /api/v1/driver/actions:batch` | Hasta 100 acciones de la cola offline; cada una se aplica una vez por su UUID (`APPLIED`, `DUPLICATE`, `REJECTED`, `RETRY`) |
| `PUT /api/v1/driver/files/{id}` | Subir una foto o firma con el id que eligió el teléfono; repetirlo no hace nada |
| `POST /api/v1/driver/locations:batch` | Hasta 500 puntos GPS; responde cuántos se guardaron y si conviene marcar llegada |
| `GET/POST /api/v1/driver/incidents`, `POST .../{id}/messages` | Incidencias del chofer y su conversación con la oficina |
| `GET/PUT/DELETE /api/v1/driver/push` | Suscribir el teléfono a los avisos de cambios en su ruta |

Las acciones de un lote se aplican en el orden en que el teléfono las registró (su hora del dispositivo, o la del
servidor al recibirlas si no la trae), y una acción que llega dos veces responde `DUPLICATE` con lo que pasó la
primera vez.

## Despacho y monitoreo

| Endpoint | Para qué |
|---|---|
| `GET /api/v1/routes?date=`, `GET .../{id}` | Rutas del día con su avance, cobro y alertas; detalle con paradas y pedidos |
| `POST /api/v1/routes/{id}/close` | La oficina cierra una ruta que el chofer no pudo terminar |
| `POST /api/v1/stops/{id}/reassign`, `.../cancel`, `.../outcome` | Mover una parada pendiente a otra ruta, cancelarla o registrar su resultado por el chofer |
| `GET /api/v1/stops/{id}/proof`, `POST .../proof/review` | Prueba de entrega con enlaces firmados a fotos y firma; revisar una fuera de geocerca |
| `GET /api/v1/incidents?date=&status=`, `POST .../{id}/resolve` | Incidencias del día y atenderlas |
| `GET/POST /api/v1/incidents/{id}/messages` | Conversación de cada incidencia entre la oficina y el chofer |
| `GET /api/v1/incident-threads?from=&to=` | Conversaciones con choferes de varios días, para la bandeja «Mensajes» |
| `GET /api/v1/tracking/positions?date=`, `GET /api/v1/tracking/routes/{id}` | Última posición de cada camión; ETA, trazo planeado y recorrido real de una ruta |
| `GET /api/v1/tracking/events?date=` | Cambios del día en vivo por server-sent events (`position`, `route`, `eta`) |
| `GET /api/v1/alerts`, `POST .../{id}/acknowledgement` | Alertas internas: retraso, desvío, entrega fuera de geocerca y parada fallida |

## Avisos y seguimiento de la tienda

| Endpoint | Para qué |
|---|---|
| `PUT/DELETE /api/v1/notifications/whatsapp` | Conectar o quitar el número de WhatsApp Business; los secretos nunca se leen de vuelta |
| `GET/PUT /api/v1/notifications/settings` | Plantillas de cada tipo de aviso (WhatsApp y correo) y configuración del correo |
| `GET /api/v1/notifications?date=`, `.../stops/{stopId}` | Avisos del día y lo que se le dijo a la tienda de una parada, con su calificación |
| `GET/POST /api/v1/webhooks/whatsapp/{channelKey}` | Webhook firmado de Meta: marca los mensajes como entregados y leídos |
| `GET /api/v1/public/track/{token}`, `.../events` | Página pública de seguimiento: ETA en vivo y el camión solo cuando su parada es la siguiente |
| `POST /api/v1/public/track/{token}/rating`, `.../requests`, `.../unsubscribe` | Calificar una vez, reportar o avisar algo a la oficina y dejar de recibir avisos |
| `GET /api/v1/ratings?date=` | Calificaciones del día |
| `GET /api/v1/customer-requests?from=&to=`, `POST .../{id}/reply` | Reportes de las tiendas (hasta 31 días) y responderlos por WhatsApp y correo |

En local los dos canales escriben en el log en lugar de enviar (`WHATSAPP_MODE=log`, `EMAIL_MODE=log`).

## Re-optimización y zonas

| Endpoint | Para qué |
|---|---|
| `GET/POST /api/v1/zones`, `PUT/DELETE .../{id}` | Zonas restringidas: polígono, tipos de vehículo que no entran y horario |
| `GET /api/v1/routes/reoptimization` | Rutas sin terminar que mejoran al reordenar lo que falta, la de mayor ganancia primero |
| `GET/POST /api/v1/routes/{id}/reoptimization` | Nuevo orden de lo que falta de una ruta como diferencia, y aplicarlo (`409 ROUTE_CHANGED` si cambió mientras se revisaba) |
| `GET/POST /api/v1/routes/{id}/redistribution` | Repartir las paradas de un camión descompuesto entre las otras rutas del día |

## Analítica y aprendizaje

| Endpoint | Para qué |
|---|---|
| `GET /api/v1/analytics/summary`, `/drivers`, `/customers`, `/heatmap` (`?from=&to=`) | Resultados de un periodo de hasta 93 días: resumen, choferes, clientes y mapa de calor |
| `GET /api/v1/analytics/export.xlsx?from=&to=` | Los resultados en Excel, con cada parada |
| `POST /api/v1/analytics/refresh?from=&to=` | Rehacer los hechos del periodo; normalmente se actualizan solos |
| `GET /api/v1/analytics/suggestions/service-times`, `POST .../{locationId}/dismiss` | Tiempos de servicio aprendidos; se aplican con `PUT /api/v1/customers/locations/{id}/service-time` |

## Preventa y pronóstico

| Endpoint | Para qué |
|---|---|
| `GET /api/v1/analytics/suggestions/demand?date=`, `POST .../{locationId}/dismiss?date=` | Pedidos que se esperan ese día (hasta 7 adelante) con su confianza, y la precisión reciente |
| `GET /api/v1/sales/visit-plans`, `PUT/DELETE .../{locationId}`, `POST .../visit-plans:add-all` | Frecuencia, días permitidos y minutos por visita de cada tienda |
| `POST /api/v1/sales/territories`, `GET .../{id}`, `POST .../{id}/apply` | Optimizar en segundo plano qué vendedor visita cada tienda y qué días, revisarlo y aplicarlo |
| `GET /api/v1/sales/routes?date=`, `POST /api/v1/sales/routes:build?date=` | Rutas de los vendedores para un día (`409 SALES_DAY_STARTED` si ya registraron visitas) |
| `GET /api/v1/driver/sales/today`, `POST /api/v1/driver/sales/actions:batch` | App del vendedor: sus tiendas con lo que suelen pedir, y pedidos o «no pidió» sin duplicados |

Una organización dibuja un territorio a la vez (`409 TERRITORY_SOLVING`), y el optimizador de territorios se comparte
entre organizaciones: si está ocupado con el de otra, responde `409 TERRITORY_SOLVER_BUSY` en lugar de encolarlo.

## Integraciones

| Endpoint | Para qué |
|---|---|
| `GET/POST /api/v1/integrations/api-keys`, `DELETE .../{id}` | API keys con alcances (`orders:read`, `orders:write`, `routes:read`) que se mandan en `X-Api-Key` |
| `GET/POST /api/v1/integrations/webhooks`, `PUT/DELETE .../{id}` | Webhooks firmados con HMAC: `order.delivered`, `order.failed`, `route.started`, `route.completed`, `stop.running_late` |
| `POST .../webhooks/{id}/secret`, `.../test` | Rotar el secreto y mandar un evento de prueba |
| `GET .../webhooks/{id}/deliveries`, `POST .../deliveries/{deliveryId}/retry` | Historial de envíos de 30 días y reenviar uno |
| `POST /api/v1/orders/pos-sales`, `.../pos-sales/{folio}/cancel` | Conector del punto de venta (API key `orders:write`): la venta con entrega se vuelve pedido una vez por folio, y se cancela si aún no sale |

Los secretos se muestran una sola vez, y los envíos fallidos se reintentan durante unas 21 horas.
