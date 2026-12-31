# Nexo Files · Android
**Versión inicial 0.1.0** — explorador de archivos nativo, local y sin anuncios, inspirado en las funciones del proyecto [rustyfiles](https://github.com/gelenmedya/rustyfiles).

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
| Función | Implementación inicial |
|---|---|
| Explorador | Almacenamiento compartido, espacio privado de trabajo, unidades extraíbles detectadas por StorageManager. |
| Pestañas | Hasta 12, con ruta e historial de navegación independientes. |
| Vista doble | Dos ubicaciones visibles; lado a lado cuando hay espacio, apiladas en teléfono. Copia/movimiento entre ellas. |
| Favoritos | Persistentes; accesos rápidos a descargas, cámara, documentos, música y video. |
| Vistas | Lista y cuadrícula con miniaturas de fotos visibles. |
| Búsqueda | Por nombre, en la carpeta o en subcarpetas; no es un índice persistente. Máximo 300 000 elementos inspeccionados / 150 000 resultados. |
| Orden | Nombre ascendente/descendente, tamaño, fecha y tipo, con carpetas primero. |
| Selección | Pulsación larga, selección múltiple y seleccionar todo. |
| Operaciones | Crear archivo vacío/carpeta, copiar, cortar, pegar, mover, renombrar, renombrado por prefijo y secuencia, eliminar con confirmación. Colisiones de copia se conservan con sufijos, sin reemplazo intencional. |
| Progreso | Operaciones en Dispatchers.IO, avance por bytes/elementos, cancelación cooperativa de copia/compresión/extracción. |
| Archivos | Crear ZIP; navegar y extraer ZIP, TAR, 7z y RAR; descomprimir GZ. La extracción valida rutas y limita el contenido expandido. RAR cifrado, ZIP cifrado y 7z cifrado aún no están implementados. |
| Vista rápida | Imagen ajustada, texto UTF-8 hasta 64 KB, primera página de PDF, lista de ZIP; otros formatos con apps externas. |
| Compartir | Intent de Android con acceso temporal de lectura; en algunas unidades extraíbles se exporta al caché (hasta 150 MB). |
| Propiedades | Tamaño de archivos, conteo del tamaño recursivo de carpetas, fecha y ruta. |
| Almacenamiento | Capacidad y espacio libre de la unidad actual. |
| Apariencia | Material 3, claro/oscuro/sistema, español. |
| Privacidad | Sin permiso de internet, sin cuentas, sin publicidad ni telemetría. |

## Permisos y seguridad
El permiso especial MANAGE_EXTERNAL_STORAGE es voluntario: el usuario debe habilitarlo después de instalar. Android limita el acceso incluso con ese permiso; no se intenta acceder a datos privados de otras aplicaciones ni saltar restricciones de Android/data u obb.
[Documentación oficial](https://developer.android.com/training/data-storage/manage-all-files).

El motor evita seguir enlaces simbólicos, verifica que una carpeta no se copie dentro de sí misma, trabaja sobre un destino temporal antes de publicar copias/ZIP, y añade sufijos en caso de conflicto. Para mover entre volúmenes, primero copia y verifica el contenido, después intenta eliminar el original. No se reemplazan archivos intencionalmente. Las operaciones de varios archivos son individuales: si alguna falla, los anteriores pueden permanecer completados; revisa ambas carpetas antes de reintentar. Cancelar un movimiento entre volúmenes tras terminar su copia puede dejar ambos ejemplares.

El extractor ZIP valida rutas, CRC, duplicados, y tiene límites de 100 000 entradas y 20 GiB extraídos. No extrae ZIP con contraseña ni sigue enlaces.

La papelera renombra elementos junto al original para que la recuperación funcione en el mismo volumen. Su índice se guarda en preferencias; si se borra el dato de la app, se pierde el índice aunque los archivos ocultos sigan en disco. Vaciar la papelera es permanente. El análisis de duplicados usa SHA-256 y solo informa grupos; no elimina nada automáticamente. La extracción RAR usa Junrar, distribuido bajo la licencia UnRAR; se permite extraer, pero no implementar compresión RAR compatible.
Las operaciones se mantienen mientras viva el proceso de la app; una interrupción del sistema puede dejar una carpeta temporal oculta `.nexo-stage-*`. No elimines restos temporales mientras haya operaciones en curso. No hay servicio de primer plano ni reanudación tras reiniciar.
Google Play tiene requisitos específicos para publicar una app que pide acceso a todos los archivos. Antes de distribuir, audita permisos, declara el caso de uso y prueba dispositivos reales.

## Arquitectura
```
app/src/main/java/com/nexofiles/app/
├── MainActivity.kt    # enlace al permiso, compartir y abrir con
├── core/
│   ├── Models.kt             # modelos inmutables
│   ├── BrowserViewModel.kt   # pestañas, historial, estado y operaciones
│   └── FileEngine.java       # funciones de disco independientes de Android
└── ui/
    ├── Theme.kt              # colores y temas
    ├── BrowserScreen.kt      # interfaz responsive Compose
    └── Preview.kt            # visualización rápida y ZIP
```

Kotlin 2.0.21 + Jetpack Compose/Material 3 + coroutines + Java NIO.
Android Gradle Plugin 8.7.3, Gradle 8.9, target SDK 35. Se empezó sin Rust/JNI para evitar introducir complejidad prematura: el motor está desacoplado de la UI y puede sustituirse más adelante si los benchmarks reales justifican un motor Rust.

## Pruebas realizadas
`bash tools/test-core.sh` compila el motor Java y ejecuta pruebas de integración sin SDK Android. Hay 12 pruebas correctas en TEST-RESULTS.txt. Verifica archivos reales temporales, no solo simulaciones.

**Estado importante:** `:app:assembleDebug` compiló correctamente en este entorno. La integración y el manejo de archivos todavía requieren pruebas con archivos reales en dispositivo.

### Checklist Android antes de usar con datos reales
- Arranque sin permiso, concederlo, revocarlo y volver a iniciar.
- Navegar desde almacenamiento interno, SD (si existe), y espacio privado.
- Crear una carpeta de prueba con archivos ficticios.
- Copiar, mover, renombrar y comprimir archivos; confirmar conflictos.
- Abrir un ZIP, una foto, un PDF y un TXT; compartir un archivo con otra app.
- Probar doble panel en horizontal y vertical; abrir/cerrar pestañas.
- Verificar comportamiento al rotar, suspender la app y desconectar una unidad.
- Confirmar que las carpetas privadas de otras apps permanecen inaccesibles.
- Medir carga/desplazamiento con miles de archivos y memoria de miniaturas.

## Próximas versiones (no implementadas)
- v0.2: papelera reversible, deshacer/rehacer, historial de operaciones persistente, sesiones de pestañas, comparación de paneles, servicio en primer plano y pausa/reanudación.
- v0.3: índice por nombre con base de datos local, búsqueda avanzada, análisis de espacio tipo treemap, detección de duplicados, más formatos de archivo comprimido y vista previa multimedia interna.
- v0.4: conexiones SMB/SFTP/FTP/WebDAV, transferencia local entre dispositivos, SAF para proveedores de almacenamiento y opcional integración con nube.
- v1.0: benchmarks y optimizaciones respaldadas por métricas; evaluar componentes Rust para archivado y operaciones intensivas mediante NDK/JNI.

Referencia funcional: README del [repositorio rustyfiles](https://github.com/gelenmedya/rustyfiles). Sus métricas de escritorio no se atribuyen a Nexo Files.
