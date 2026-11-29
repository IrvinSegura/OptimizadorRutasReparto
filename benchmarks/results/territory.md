# Territorio de preventa (datos sintéticos)

2026-11-15 · 3 semillas por escenario · 30 s por corrida

Tiendas en una ciudad de 16 × 12 km agrupadas en colonias: 60 % semanales (una de cada cinco
dos veces por semana), 25 % cada dos semanas y 15 % cada cuatro, 10 min por visita, vendedores
de lunes a sábado que salen del mismo almacén. El **barrido** es lo que se haría a mano: rebanar
el mapa alrededor de su centro, una rebanada por vendedor, y cada rebanada en días de la misma
forma; el primer territorio parte de ahí y el optimizador lo mejora. **Dispersión** es la distancia promedio de cada tienda al centro de las tiendas de su
día; **desbalance**, la diferencia de minutos de visita entre el día más cargado y el más
ligero de cada vendedor, en promedio. **Cambios** cuenta las tiendas que ya tenían vendedor y
días a las que la segunda corrida, con 10 % más tiendas, les cambia algo.

| Escenario | Tiendas | Vendedores | Factible | Dispersión barrido | Dispersión optimizada | Desbalance barrido | Desbalance optimizado | Día más largo (min) | Cambios al agregar 10 % |
|---|---:|---:|---|---:|---:|---:|---:|---:|---:|
| Chica | 150 | 3 | Sí | 1.31 km | 0.55 km | 49 min | 16 min | 90 | 1.3 % |
| Mediana | 400 | 6 | Sí | 1.15 km | 0.72 km | 51 min | 22 min | 120 | 4.5 % |
| Grande | 800 | 10 | Sí | 1.06 km | 0.86 km | 53 min | 27 min | 140 | 13.7 % |
