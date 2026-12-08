# OneTarget

Lanzador **superpuesto** para Android (pensado para el Xiaomi Redmi Note 13 Pro con HyperOS).
No sustituye al launcher de HyperOS: funciona encima de cualquier app.

- **Mantén pulsado cualquier borde** de la pantalla → aparece un **menú circular** con tus apps.
- Sin levantar el dedo, **arrastra hasta una app y suelta** para abrirla. Si sueltas sin elegir, el menú se queda abierto y funciona con toques.
- El **botón central** abre el **cajón de apps**, con dos páginas (desliza o usa las pestañas):
  1. **Biblioteca**, como la del iPhone: carpetas automáticas por categoría (Social, Juegos, Productividad,
     Finanzas…) más *Sugerencias* (lo que más usas) y *Añadidas recientemente*. Las **3 primeras apps de cada
     carpeta se abren directamente**; el cuarto hueco (miniaturas) abre la carpeta completa.
  2. **A–Z**, estilo Niagara: favoritos arriba, lista con la letra de sección al margen e **índice lateral con efecto onda**.

  La búsqueda (abajo, zona del pulgar) es común a ambas y muestra resultados en la página A–Z.
- Búsqueda tolerante: sin acentos (`camara` → Cámara), por palabra (`maps` → Google Maps), por iniciales (`gm` → Google Maps) y abreviaturas (`wsp` → WhatsApp). Enter abre el primer resultado.
- En el cajón, **mantén pulsada una app** para añadirla/quitarla del menú circular, **moverla a otra sección** o abrir su información (desde ahí se desinstala).

### Personalizar la biblioteca

- **＋ Nueva sección** (arriba de la biblioteca): ponle nombre y elige sus apps (toca una app para añadirla o quitarla; ✓ = está dentro).
- **Mantén pulsada una sección** → Añadir o quitar apps, Renombrar, Ordenar secciones, Eliminar.
  Eliminar una sección no desinstala nada: sus apps vuelven a sus secciones automáticas.
- **Mover una app**: mantenla pulsada → *Mover a sección…* → elige una sección propia, crea una nueva
  o elige una categoría automática (sirve para corregir una clasificación equivocada).
- **Reordenar apps** dentro de una sección propia: ábrela, mantén pulsada una app y arrástrala.
  Si la sueltas sin moverla, salen sus opciones (incluido *Quitar de «…»*).
- **Ordenar secciones**: botón *Ordenar* → mantén pulsada una tarjeta y arrástrala → *Listo*.
  *Orden automático* vuelve al orden por uso.
- Cada app está en una sola sección propia; mientras esté en una, no aparece en su categoría automática
  (sí puede seguir saliendo en *Sugerencias* y *Añadidas recientemente*).
- Todo se guarda solo en el teléfono (preferencias de la app). Desinstalar OneTarget lo borra.

## Variantes del APK

| APK | Para quién |
|---|---|
| `app-estandar-release.apk` | **Recomendada.** Sin servicio de accesibilidad: Play Protect no la bloquea al instalarla a mano. |
| `app-gestos-release.apk` | Añade el servicio de accesibilidad opcional (ver "Compatibilidad con la navegación por gestos"). Play Protect suele **bloquear su instalación** manual ("No se instaló la app") porque ese permiso es típico del malware bancario. |

Ambas usan el mismo paquete: se puede pasar de una a otra desinstalando la anterior.

## Arquitectura: Rust + Kotlin

| Capa | Lenguaje | Qué hace |
|---|---|---|
| `core/` | **Rust** | Lógica pura, testeada con `cargo test`: geometría del menú (colocación, sectores, zona muerta del arrastre), zonas de borde compatibles con los gestos, índice de apps (orden alfabético español con Ñ, secciones, búsqueda), clasificación en categorías y composición de la biblioteca (secciones propias, categorías corregidas y orden elegido por el usuario), y ranking por uso con decaimiento ("frecencia"). |
| `core/src/ffi.rs` | Rust (JNI) | Puente fino con la JVM. Ningún `panic` cruza a Java (`catch_unwind`). |
| `app/` | **Kotlin** | Todo lo que exige APIs de Android: servicio en primer plano, ventanas superpuestas (`WindowManager`), dibujo, lanzar apps (`LauncherApps`), ajustes y permisos de HyperOS. |

Las APIs de superposición, servicios y UI de Android solo existen en Java/Kotlin, por eso la interfaz es Kotlin y el "cerebro" es Rust.

```
Borde (EdgeStripView) ─pulsación larga─► OverlayController ─► PieMenuView ──► Launcher.launch()
                                                  │                 │ botón central
                                                  │                 ▼
                                                  └────────────► DrawerView (estilo Niagara)
                    NativeCore (Kotlin) ──JNI──► libonetarget_core.so (Rust)
```

## Instalar en el teléfono

1. Descarga **`app-estandar-release.apk`** (de la pestaña *Actions* del repositorio → artefacto `OneTarget-apk`, o compílalo tú).
2. Ábrelo en el teléfono y permite la instalación desde esa fuente.
3. Abre **OneTarget** y sigue la sección **Permisos**:
   - **Mostrar sobre otras apps** — obligatorio.
   - **Notificaciones** — recomendado (aviso con Pausar/Reanudar).
   - **Sin restricciones de batería** — recomendado.
   - **HyperOS · Inicio automático** — actívalo para que el servicio vuelva tras reiniciar.
   - **HyperOS · Otros permisos → "Mostrar ventanas emergentes mientras se ejecuta en segundo plano"** — **imprescindible en Xiaomi**: sin él, HyperOS bloquea en silencio abrir apps desde el menú.
4. Activa **Menú de bordes activo** y pulsa **Probar el menú ahora**.
5. Elige tus apps en **Elegir apps del menú** (hasta 8; si no eliges, se usan las que más abres).

> Recomendado en HyperOS: en *Seguridad → Batería → OneTarget*, elige **Sin restricciones**, y en Recientes bloquea la tarjeta de OneTarget (candado) para que no la cierre "Limpiar".

## Compatibilidad con la navegación por gestos

Las zonas sensibles **no se solapan nunca con las zonas que el sistema reserva** para sus gestos:

- Android informa del tamaño de esas zonas (`systemGestures`); OneTarget lo lee al arrancar y en cada giro de pantalla,
  y el núcleo Rust (`core/src/zones.rs`) coloca cada franja **justo por dentro**.
- Las franjas laterales tampoco invaden la barra de estado ni la zona del gesto Inicio; la inferior queda por encima del gesto Inicio.
- Si HyperOS no informa del tamaño real (o lo informa a cero), se aplica un margen mínimo (24 dp a los lados, 32 dp abajo)
  cuando detecta navegación por gestos (`navigation_mode=2` de Android o `force_fsg_nav_bar=1` de HyperOS).
- Ajustes → *Separación extra del borde* añade margen si aun así notas que algún gesto se cruza.

Así, **Atrás e Inicio funcionan exactamente igual**, y la pulsación larga para OneTarget se hace a un dedo del borde.
Activa *Resaltar zonas de borde* para ver dónde están. Con navegación por botones, las franjas van pegadas al borde.

La variante **gestos** añade además el servicio de accesibilidad opcional (deslizar en la franja = Atrás/Inicio/Notificaciones);
con la colocación actual normalmente no hace falta.

## Teclado

Las franjas se añaden con `FLAG_NOT_FOCUSABLE | FLAG_ALT_FOCUSABLE_IM`: con esa combinación Android las coloca
**detrás del teclado**, así que las teclas cercanas a los bordes reciben sus toques. Si en algún teclado o versión
de HyperOS siguieran estorbando, activa *Ajustes → Evitar la zona del teclado*: los bordes laterales solo
funcionan en la mitad superior de la pantalla, donde nunca hay teclado.

## Compilar

Requisitos: JDK 17+, Android SDK (platform 35), **NDK 27.3.13750724**, Rust con `rustup target add aarch64-linux-android`.

```bash
cd core && cargo test          # tests del núcleo Rust (en el PC, sin teléfono)
./gradlew assembleRelease      # compila Rust + Kotlin → app/build/outputs/apk/{estandar,gestos}/release/*.apk
```

Gradle llama a `cargo build --target aarch64-linux-android` automáticamente (tarea `cargoBuild`) usando el
`clang` del NDK como enlazador, con alineación de 16 KB para Android 15+.

El APK release se firma con la clave *debug* de la máquina que compila. **Cada máquina tiene una clave distinta**:
un APK compilado en otro sitio no se instala encima del anterior ("No se instaló la app"); hay que desinstalar
primero. Para actualizaciones sin desinstalar hace falta una clave de firma fija (pendiente).

## Limitaciones conocidas

- Solo **arm64-v8a** (cualquier móvil Android actual; no funciona en emuladores x86).
- Una superposición no puede "dejar pasar" un toque que ya recibió: un toque corto sobre la franja no llega a la app de debajo. Por eso la franja es fina (16 dp) y ajustable.
- Las apps que ocultan superposiciones por seguridad (bancos, pantallas de permisos) ocultan también los bordes mientras están abiertas. Es intencionado del sistema.
- Por seguridad, el menú no se abre con la pantalla bloqueada.
- Probado en compilación, `lint` y tests de Rust; el comportamiento sobre HyperOS debe validarse en el dispositivo.
