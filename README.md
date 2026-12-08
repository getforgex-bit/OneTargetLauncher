# OneTarget

Lanzador **superpuesto** para Android (pensado para el Xiaomi Redmi Note 13 Pro con HyperOS).
No sustituye al launcher de HyperOS: funciona encima de cualquier app.

- **Mantén pulsado cualquier borde** de la pantalla → aparece un **menú circular** con tus apps.
- Sin levantar el dedo, **arrastra hasta una app y suelta** para abrirla. Si sueltas sin elegir, el menú se queda abierto y funciona con toques.
- El **botón central** abre un **cajón de apps estilo Niagara**: favoritos arriba, lista A–Z con la letra de sección al margen, **índice lateral con efecto onda** y búsqueda abajo (zona del pulgar).
- Búsqueda tolerante: sin acentos (`camara` → Cámara), por palabra (`maps` → Google Maps), por iniciales (`gm` → Google Maps) y abreviaturas (`wsp` → WhatsApp). Enter abre el primer resultado.
- En el cajón, **mantén pulsada una app** para añadirla/quitarla del menú circular o abrir su información (desde ahí se desinstala).

## Variantes del APK

| APK | Para quién |
|---|---|
| `app-estandar-release.apk` | **Recomendada.** Sin servicio de accesibilidad: Play Protect no la bloquea al instalarla a mano. |
| `app-gestos-release.apk` | Añade el servicio de accesibilidad opcional (ver "Gestos del sistema y bordes"). Play Protect suele **bloquear su instalación** manual ("No se instaló la app") porque ese permiso es típico del malware bancario. |

Ambas usan el mismo paquete: se puede pasar de una a otra desinstalando la anterior.

## Arquitectura: Rust + Kotlin

| Capa | Lenguaje | Qué hace |
|---|---|---|
| `core/` | **Rust** | Lógica pura, testeada con `cargo test`: geometría del menú (colocación, sectores, zona muerta del arrastre), índice de apps (orden alfabético español con Ñ, secciones, búsqueda) y ranking por uso con decaimiento ("frecencia"). |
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

## Gestos del sistema y bordes

Las zonas de borde son franjas finas (14 dp por defecto, ajustable) que reciben los toques del borde:

- **Mantener pulsado** → menú circular.
- **Deslizar hacia dentro** → normalmente lo sigue gestionando el sistema (gesto Atrás).
  Si en tu configuración de HyperOS el borde te bloquea el gesto Atrás, primero prueba a aumentar el grosor de la franja.
  Si no basta, instala la variante **gestos** y activa el servicio de accesibilidad
  opcional **"OneTarget · gestos de borde"**: reproduce Atrás (bordes laterales), Inicio (inferior) o Notificaciones (superior).
  No lee el contenido de la pantalla. En Android 13+, para APKs instalados a mano, primero:
  *Ajustes → Apps → OneTarget → ⋮ → Permitir ajustes restringidos*.
- Los bordes superior e inferior vienen desactivados porque compiten con la barra de estado y el gesto Inicio.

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
- Una superposición no puede "dejar pasar" un toque que ya recibió: un toque corto justo en la franja del borde no llega a la app de debajo. Por eso la franja es fina y ajustable.
- Las apps que ocultan superposiciones por seguridad (bancos, pantallas de permisos) ocultan también los bordes mientras están abiertas. Es intencionado del sistema.
- Por seguridad, el menú no se abre con la pantalla bloqueada.
- Probado en compilación, `lint` y tests de Rust; el comportamiento sobre HyperOS debe validarse en el dispositivo.
