# Precisión de la ETA con factores de tráfico aprendidos (simulación)

2026-11-14 · 5 semillas por escenario · aprende de 6 semanas y prueba en las 2 siguientes, como el antes y
el después de la pantalla Resultados

Operaciones simuladas de lunes a sábado, con salidas entre 7:00 y 8:30, tramos de 3 a 40 min según el
motor, tiempo de servicio real ±30 % del planeado y un 3 % de tramos con un desvío largo (se
descartan como en el producto). El error es el promedio, en minutos, entre la llegada real a cada
parada y la que se calcula al salir la ruta. No sustituye la medición con operación real.

| Escenario | Qué pasa en la calle | Error de tramo antes → después | Error de ETA antes → después | Mejora |
|---|---|---:|---:|---:|
| Hora pico | Picos a las 8:00, 14:00 y 18:30; el motor se queda corto todo el día | 5.2 → 4.0 | 40.1 → 17.5 | +56 % |
| Motor optimista | Todo tarda 30 % más que el motor, sin horas pico | 5.2 → 3.9 | 37.1 → 18.2 | +51 % |
| Sin patrón | El motor acierta en promedio; solo hay ruido | 3.4 → 3.4 | 15.1 → 15.0 | +1 % |
| Calles muy variables | Hora pico con el doble de ruido por tramo | 7.2 → 7.1 | 43.3 → 28.5 | +34 % |
| Cambio de temporada | Hora pico, y las 2 últimas semanas todo 15 % más lento | 7.2 → 4.6 | 57.8 → 27.2 | +53 % |
| Operación chica | Hora pico con 3 camiones de 8 paradas | 6.0 → 4.3 | 34.5 → 15.7 | +55 % |
