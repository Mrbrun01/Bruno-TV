# Bruno TV

Mando a distancia para la tele desde el móvil (Android 15 o posterior, incluidos los Xiaomi con HyperOS 2 o posterior).

## Descargar
Abre **Releases** en este repositorio, descarga `BrunoTV.apk` en el móvil e instálalo.

## Teles compatibles
| Tele | Cómo | Primera vez |
|---|---|---|
| Android TV / Google TV | WiFi | Escribir el código que sale en la tele |
| Samsung (2016 o posterior) | WiFi | Aceptar el aviso en la tele |
| LG webOS | WiFi | Aceptar el aviso en la tele |
| Roku | WiFi | Permitir el control por apps móviles |
| Xiaomi Mi TV con sistema chino | WiFi | Nada (sin silencio, canales, números ni multimedia) |
| Xiaomi TV / TV Box con Google TV | WiFi | Como cualquier Android TV |

No es compatible con Fire TV ni con teles sin WiFi.
Por WiFi, el móvil y la tele deben estar en la misma red. Encender una tele apagada
por WiFi depende del modelo y de sus ajustes de reposo.

## Desarrollo
Cada cambio en `main` compila el APK con GitHub Actions. Las pruebas: `tests/run.sh`.
`app/debug.keystore` es una clave de pruebas (no secreta) para poder actualizar la app
sin desinstalarla.
