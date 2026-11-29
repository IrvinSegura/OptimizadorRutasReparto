# Pronóstico de demanda (datos sintéticos)

2026-11-15 · 5 semillas por escenario · cada día de las últimas 4 semanas se pronostica con las 12
anteriores, como el recuadro de precisión del panel

Tiendas simuladas de lunes a sábado durante 16 semanas. Las de días fijos piden 1 a 3 días por
semana (las quincenales, cada 2 semanas); las irregulares, cada 5 a 15 días con ±1 día; las demás, al azar. **Acierto** es de lo que
sugiere, cuánto se pidió; **cobertura**, de lo que se pidió, cuánto sugirió; **error** es la cantidad
que falta o sobra entre la pedida (WAPE), comparada con repetir lo que cada tienda pidió una semana
antes. No sustituye la medición con pedidos reales.

| Escenario | Cómo piden | Acierto | Cobertura | Error | Error repitiendo la semana pasada |
|---|---|---:|---:|---:|---:|
| Habitual | 80 % pide en días fijos, 15 % cada tantos días, 5 % al azar | 86 % | 91 % | 34 % | 48 % |
| Irregular | 30 % en días fijos, 50 % cada tantos días, 20 % al azar | 65 % | 57 % | 81 % | 103 % |
| Poco confiable | Como Habitual, pero cumple su costumbre solo 6 de cada 10 veces | 57 % | 75 % | 90 % | 98 % |
| Cantidades variables | Como Habitual, con ±50 % en cada pedido | 87 % | 92 % | 45 % | 61 % |
| Sin patrón | Todas piden al azar, 2 de cada 7 días | 28 % | 20 % | 135 % | 147 % |
| Operación chica | Como Habitual, con 25 tiendas | 87 % | 91 % | 33 % | 50 % |
| Quincenal | Como Habitual, pero la mitad de las de días fijos pide cada 2 semanas | 84 % | 85 % | 40 % | 104 % |
