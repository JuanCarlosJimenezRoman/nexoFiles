# Nexo Files · Android
**Versión 0.4.0** — explorador de archivos nativo, sin anuncios y con acceso opcional a carpetas de red, inspirado en las funciones del proyecto [rustyfiles](https://github.com/gelenmedya/rustyfiles).

Esta app tiene interfaz, marca y código propios. No es una versión oficial ni un port binario de rustyfiles. Su enfoque es trasladar las ideas útiles al almacenamiento de Android, sin intentar sustituir el shell del sistema.

## Requisitos
- Android Studio con JDK 17 (o JDK integrado compatible).
- SDK Android 35.
- Equipo o emulador con Android 11 (API 30) o posterior; ideal Android 13–16.
- La primera sincronización necesita internet para descargar Gradle y las dependencias Maven de Google / Maven Central.

## Cómo probar en tu Samsung Galaxy Tab A9+ / teléfono
1. Descomprime el archivo y abre la carpeta `NexoFiles` desde Android Studio (**Open**).
2. Espera **Gradle Sync**. Si te solicita el SDK 35, instálalo desde SDK Manager.
3. Conecta tu Android por USB; habilita Depuración USB en Opciones de desarrollador y autoriza la computadora. O usa un emulador Android 11+.
4. Elige el dispositivo y pulsa **Run ▶**.
5. Dentro de Nexo Files, pulsa **Permitir** y habilita el acceso a todos los archivos en Ajustes. Si prefieres no otorgarlo, la app conserva un espacio privado de prueba funcional.

Para compilar desde PowerShell, en la raíz del proyecto:
```powershell
.\gradlew.bat :app:assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

En Linux/macOS: `./gradlew :app:assembleDebug`.
El proyecto incluye los scripts y JAR oficiales de Gradle Wrapper 8.9. No requiere instalar Gradle globalmente.

También puedes crear un repositorio **propio** de GitHub, subir el contenido de esta carpeta incluyendo `.github/workflows/android.yml`, ir a Actions > Android debug APK > Run workflow y descargar el resultado si la compilación termina correctamente. Este flujo no se ha ejecutado en este entorno.

## Funciones incluidas
| Función | Implementación |
|---|---|
| Inicio | Uso del almacenamiento, accesos a imágenes, videos, audio, documentos y recientes, y herramientas. Las categorías leen el índice multimedia de Android, sin escanear el disco. |
| Explorador | Almacenamiento compartido, espacio privado de trabajo, unidades extraíbles detectadas por StorageManager. |
| Carpetas de red | Carpetas compartidas SMB 2 y 3 de un PC, NAS o router, como una ubicación más: explorar, buscar, copiar y mover en ambos sentidos, crear, renombrar, eliminar, abrir y compartir. |
| Pestañas | Hasta 12, con ruta e historial de navegación independientes. |
| Vista doble | Dos ubicaciones visibles; lado a lado cuando hay espacio, apiladas en teléfono. Copia/movimiento entre ellas. |
| Favoritos | Persistentes; accesos rápidos a descargas, cámara, documentos, música y video. |
| Vistas | Lista y cuadrícula con miniaturas de fotos visibles. |
| Búsqueda | Por nombre, en la carpeta o en subcarpetas; no es un índice persistente. Máximo 300 000 elementos inspeccionados / 150 000 resultados. |
| Orden | Nombre ascendente/descendente, tamaño, fecha y tipo, con carpetas primero. |
| Selección | Pulsación larga, selección múltiple y seleccionar todo. |
| Operaciones | Crear archivo vacío/carpeta, copiar, cortar, pegar, mover, renombrar, renombrado por prefijo y secuencia, eliminar con confirmación. Colisiones de copia se conservan con sufijos, sin reemplazo intencional. |
| Progreso | Una operación a la vez, con avance, pausa y cancelación en copia, movimiento, compresión y extracción. Un servicio en primer plano la muestra en una notificación y la mantiene al salir de la app. |
| Archivos | Crear ZIP; navegar y extraer ZIP, 7z, RAR, TAR, TAR.GZ, TAR.BZ2 y TAR.XZ; descomprimir GZ, BZ2 y XZ. ZIP, 7z y RAR piden contraseña si están cifrados. La extracción valida rutas y limita el contenido expandido. |
| Vista rápida | Imagen ajustada, texto UTF-8 hasta 64 KB, primera página de PDF y contenido de archivos comprimidos; otros formatos con apps externas. |
| Analizador | Bajo demanda, con progreso y cancelación: archivos grandes, duplicados por SHA-256, carpetas vacías, candidatos a revisar, recientes y tamaño por carpeta. Envía a la papelera solo lo seleccionado y conserva al menos una copia de cada duplicado. |
| Audio | Biblioteca por etiquetas, cola, orden aleatorio, repetición y reproducción en segundo plano con notificación. |
| Video | Reproductor con velocidad, giro de pantalla, pista de audio y subtítulos, incluidos SRT, VTT y ASS con el mismo nombre. Avisa si el códec no es compatible. |
| Editor | Texto UTF-8 de hasta 512 KB. Confirma antes de guardar o descartar, conserva BOM y saltos de línea, y avisa si otra app cambió el archivo. |
| Limpieza | Caché de Nexo y papelera, con tamaño, selección y confirmación. Enlaces a Ajustes para lo que solo puede limpiar Android. |
| Comparar paneles | Diferencias entre dos carpetas por tamaño y fecha o por contenido, y copia de lo que falta en un lado. Nunca reemplaza archivos. |
| Compartir | Intent de Android con acceso temporal de lectura; en algunas unidades extraíbles se exporta al caché (hasta 150 MB). |
| Propiedades | Tamaño de archivos, conteo del tamaño recursivo de carpetas, fecha y ruta. |
| Almacenamiento | Capacidad y espacio libre de la unidad actual. |
| Apariencia | Interfaz de vidrio: un fondo desenfocado detrás de toda la app, paneles translúcidos y líneas finas. El fondo puede ser tu fondo de pantalla, una imagen tuya, el atardecer incluido o ninguno. Oscuro/claro/sistema, siete colores de acento, español. |
| Privacidad | El permiso de internet solo se usa para conectar con las carpetas de red que tú añades. Sin cuentas, sin publicidad ni telemetría. |

## Permisos y seguridad
El permiso especial MANAGE_EXTERNAL_STORAGE es voluntario: el usuario debe habilitarlo después de instalar. Android limita el acceso incluso con ese permiso; no se intenta acceder a datos privados de otras aplicaciones ni saltar restricciones de Android/data u obb.
Con ese acceso, Nexo también puede leer tu fondo de pantalla para mostrarlo desenfocado; la imagen no sale del dispositivo. Los fondos animados no se pueden leer.
El permiso de notificaciones es opcional y se pide la primera vez que hay una operación o audio en curso. Los permisos de servicio en primer plano permiten continuar ambas cosas al salir de la app.
[Documentación oficial](https://developer.android.com/training/data-storage/manage-all-files).
El permiso de internet se concede al instalar y sirve para las carpetas de red. Sin ninguna añadida, la app no abre conexiones.

El motor evita seguir enlaces simbólicos, verifica que una carpeta no se copie dentro de sí misma, trabaja sobre un destino temporal antes de publicar copias/ZIP, y añade sufijos en caso de conflicto. Para mover entre volúmenes, primero copia y verifica el contenido, después intenta eliminar el original. No se reemplazan archivos intencionalmente. Las operaciones de varios archivos son individuales: si alguna falla, los anteriores pueden permanecer completados; revisa ambas carpetas antes de reintentar. Cancelar un movimiento entre volúmenes tras terminar su copia puede dejar ambos ejemplares.

Los extractores validan rutas y duplicados, y tienen límites de 100 000 entradas y 20 GiB extraídos. No siguen enlaces. Las contraseñas no se guardan.

La papelera renombra elementos junto al original para que la recuperación funcione en el mismo volumen. Su índice se guarda en el almacenamiento privado de la app; si se pierde, el analizador vuelve a encontrar los elementos al recorrer su carpeta, porque el nombre original forma parte del nombre oculto. Vaciar la papelera es permanente. La extracción RAR usa Junrar, distribuido bajo la licencia UnRAR; se permite extraer, pero no implementar compresión RAR compatible.

Si el sistema detiene la app durante una copia o un movimiento, al volver se ofrece continuar con los elementos pendientes o descartarlos, y se borran los restos `.nexo-stage-*` del destino. El elemento que estaba en curso se copia de nuevo desde el principio; si se interrumpió justo después de terminarlo, puede quedar una copia con sufijo. Las demás operaciones no se reanudan. Android 15 limita a seis horas el servicio en primer plano de operaciones.
Google Play tiene requisitos específicos para publicar una app que pide acceso a todos los archivos. Antes de distribuir, audita permisos, declara el caso de uso y prueba dispositivos reales.

## Carpetas de red (SMB)
Abre el panel de ubicaciones y pulsa **Red > Añadir carpeta de red**. Escribe el servidor (nombre o IP, con `:puerto` si no es el 445), el nombre de la carpeta compartida y tu usuario; sin usuario se entra como invitado. Nexo guarda el servidor solo si consigue conectar.

- **Contraseña:** se guarda cifrada con una clave de Android Keystore, que no sale del dispositivo. Si el dispositivo no permite cifrarla, se conserva solo hasta cerrar la app.
- **Cifrado de la conexión:** se usa con servidores SMB 3 que lo admiten. Con SMB 2 y como invitado los archivos viajan sin cifrar: úsalo en redes de confianza. SMB 1 no está admitido.
- **Eliminar es permanente:** en el servidor no hay papelera de Nexo, y la confirmación lo avisa.
- **Copiar y mover:** no reemplazan archivos. Mover hacia o desde el servidor copia primero y después elimina el original. Si la app se cierra a mitad, la operación no se reanuda y puede quedar en el servidor un resto oculto `.nexo-stage-*`.
- **Abrir y compartir:** descarga una copia temporal de hasta 150 MB. Los videos y el audio también se descargan antes de reproducirse.
- **Solo en el dispositivo:** comprimir, extraer, editar, renombrar por lote, calcular el tamaño de carpetas, analizar y comparar. Copia antes los elementos.
- **Enlaces y nombres no admitidos en Android:** no se muestran, y una carpeta que los contiene no se puede mover fuera del servidor.
- **Límites conocidos:** la búsqueda en subcarpetas inspecciona hasta 50 000 elementos. El acceso de invitado falló con un servidor limitado a SMB 2.1. No hay búsqueda automática de servidores.

## Arquitectura
```
app/src/main/java/com/nexofiles/app/
├── MainActivity.kt    # permisos, compartir y abrir con
├── core/
│   ├── Models.kt             # modelos inmutables
│   ├── BrowserViewModel.kt   # pestañas, historial, estado y herramientas
│   ├── OperationHub.kt       # operación en curso, pausa y recuperación
│   ├── MediaCatalog.kt       # categorías y biblioteca de audio
│   ├── AudioPlayer.kt        # control del reproductor de audio
│   ├── TrashIndex.kt         # índice de la papelera
│   ├── Metrics.kt            # tiempos medidos en el dispositivo
│   ├── NetworkPlaces.kt      # servidores guardados y conexiones
│   ├── SmbShare.java         # operaciones en una carpeta SMB
│   ├── FileEngine.java       # operaciones de disco y archivos comprimidos
│   ├── StorageAnalyzer.java  # análisis de almacenamiento
│   ├── FolderCompare.java    # comparación de carpetas
│   └── TextDocument.java     # lectura y guardado seguro de texto
├── service/
│   ├── OperationService.kt   # notificación de operaciones largas
│   └── PlaybackService.kt    # audio en segundo plano
└── ui/
    ├── Theme.kt              # colores y temas
    ├── Glass.kt              # fondo desenfocado y superficies de vidrio
    ├── Home.kt               # inicio
    ├── BrowserScreen.kt      # explorador responsive en Compose
    ├── Tools.kt              # analizador, limpieza, comparación y editor
    ├── ServerDialog.kt       # añadir y editar carpetas de red
    ├── Players.kt            # audio y video
    └── Preview.kt            # visualización rápida
```

Kotlin 2.0.21 + Jetpack Compose/Material 3 + coroutines + Java NIO + Media3 (ExoPlayer) + smbj. Los archivos `.java` de `core/` no dependen de Android y se prueban sin su SDK.
Android Gradle Plugin 8.7.3, Gradle 8.9, target SDK 35. Se empezó sin Rust/JNI para evitar introducir complejidad prematura: el motor está desacoplado de la UI y puede sustituirse más adelante si los benchmarks reales justifican un motor Rust.

## Pruebas realizadas
`bash tools/test-core.sh` compila el motor Java y ejecuta pruebas de integración sin SDK Android. La primera vez descarga las bibliotecas de Maven Central. Hay 20 pruebas correctas en TEST-RESULTS.txt. Verifica archivos reales temporales, no solo simulaciones.

`./gradlew :app:testDebugUnitTest` abre la app completa sobre Robolectric (Android simulado en la JVM) y recorre inicio, categorías, analizador, papelera, editor, comparación, limpieza, contraseñas, movimiento y continuación de una copia interrumpida: 9 pruebas correctas. Otra comprueba que una carpeta reabierta muestra sus cambios, y 4 dibujan las pantallas de vidrio en teléfono, tablet y Android 11 y miden el contraste del texto. Ninguna prueba cubre la extracción RAR, la reproducción real de audio y video, ni las notificaciones.

`sudo bash tools/test-smb.sh` (Linux, con el paquete `samba`) levanta un servidor SMB temporal y prueba el motor de red contra él: 10 pruebas correctas. `sudo bash tools/test-smb.sh screens` repite el uso completo desde las pantallas de la app con ese servidor; en la ejecución normal esa prueba se omite. No se ha probado con Windows ni con un NAS, ni el cifrado de la contraseña con el Keystore de un dispositivo real.

**Estado importante:** `:app:assembleDebug` compiló correctamente en este entorno. La integración y el manejo de archivos todavía requieren pruebas en dispositivo.

### Checklist Android antes de usar con datos reales
- Arranque sin permiso, concederlo, revocarlo y volver a iniciar.
- Navegar desde almacenamiento interno, SD (si existe), y espacio privado.
- Crear una carpeta de prueba con archivos ficticios.
- Copiar, mover, renombrar y comprimir archivos; confirmar conflictos.
- Abrir un ZIP, una foto, un PDF y un TXT; compartir un archivo con otra app.
- Probar doble panel en horizontal y vertical; abrir/cerrar pestañas.
- Con el acceso concedido, ver tu fondo de pantalla desenfocado detrás de la app, cambiarlo y volver; probar los otros fondos de Configuración.
- Desplazar una carpeta larga con el fondo activo y con **Liso**, y comprobar que va igual de fluida.
- Verificar comportamiento al rotar, suspender la app y desconectar una unidad.
- Confirmar que las carpetas privadas de otras apps permanecen inaccesibles.
- Iniciar una copia larga, pausarla y reanudarla desde la notificación, y salir de la app.
- Forzar la detención durante una copia, volver a abrir y elegir Continuar.
- Reproducir audio con la pantalla apagada; reproducir un video con subtítulos y girar la pantalla.
- Editar un TXT, salir sin guardar y modificarlo desde otra app antes de guardar.
- Extraer un ZIP, un 7z y un RAR con contraseña.
- Añadir una carpeta de red de Windows o un NAS, cerrar y abrir la app, y copiar en ambos sentidos; cortar el Wi-Fi durante una copia.
- Medir carga/desplazamiento con miles de archivos y memoria de miniaturas.

## Ruta de desarrollo: centro de archivos Nexo

Objetivo: reunir exploración, acceso multimedia y mantenimiento local en una app rápida, con estética propia inspirada en rustyfiles. Mantener cero anuncios, cero telemetría y usar Internet solo para las ubicaciones remotas que el usuario añada. Los análisis se ejecutan bajo demanda, muestran progreso y se pueden cancelar; ninguna limpieza borra contenido sin revisión y confirmación.

| Etapa | Estado | Falta |
|---|---|---|
| 1. Inicio y accesos rápidos | Implementada en 0.2.0 | Probar en dispositivo. |
| 2. Analizador de almacenamiento | Implementada en 0.2.0 | Probar en dispositivo con almacenamiento real. |
| 3. Audio integrado | Implementada en 0.2.0 | Probar en dispositivo la reproducción prolongada en segundo plano. |
| 4. Video integrado | Implementada en 0.2.0 | Probar en dispositivo los formatos comunes. |
| 5. Editor de texto | Implementada en 0.2.0 | Probar en dispositivo. Búsqueda dentro del documento como mejora posterior. |
| 6. Limpieza prudente | Implementada en 0.2.0 | Probar en dispositivo. |
| 7. Rendimiento y acabado | Parcial: pausa, servicio en primer plano, continuación de copias y movimientos, caché de miniaturas y pantalla de mediciones | Registrar mediciones en dispositivos objetivo con carpetas grandes y corregir los cuellos que muestren. |
| 8. Funciones de expansión | Parcial: comparación de carpetas, formatos TAR.GZ, TAR.BZ2, TAR.XZ, BZ2 y XZ (0.2.0) y carpetas SMB (0.3.0) | Probar SMB en dispositivo con Windows o NAS. SFTP/FTP/WebDAV, proveedores SAF y nube opcional. Cada proveedor debe integrarse como ubicación coherente y documentar permisos, seguridad y límites. |

Para registrar mediciones: abre la app desde cero, recorre las carpetas de prueba y copia el resultado de **Configuración > Ver mediciones de rendimiento**.

### Reglas de producto
- Priorizar inicio rápido y navegación fluida; los análisis completos nunca bloquean el explorador.
- Mantener procesamiento local por defecto. Red y cuentas solo se añaden para una función remota concreta y opcional.
- No prometer paridad total con VLC: ampliar el reproductor por capacidades probadas y compatibilidad real de Android.
- Android no permite limpiar libremente datos privados ni caché de otras apps; Nexo solo informa, permite revisar archivos accesibles y dirige a Ajustes cuando corresponda.
- Hacer benchmarks antes de introducir Rust/NDK; cambiar el motor solo si las mediciones muestran una mejora que justifique su costo.

Referencia funcional: README del [repositorio rustyfiles](https://github.com/gelenmedya/rustyfiles). Sus métricas de escritorio no se atribuyen a Nexo Files.
