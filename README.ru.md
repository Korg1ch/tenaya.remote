# Tenaya Remote

<img src="docs/media/icon.svg" width="96" height="96" alt="Tenaya Remote" align="right" />

[English](README.md) · **Русский**

Пульт для Android TV и Google TV по локальному Wi-Fi. Работает по родному протоколу Android TV Remote v2 (`_androidtvremote2._tcp`): на телевизор ничего ставить не нужно, режим разработчика и Bluetooth не требуются.

[![Release](https://img.shields.io/github/v/release/Korg1ch/tenaya.remote?style=flat-square&label=release&labelColor=1D1B20&color=73DC91)](https://github.com/Korg1ch/tenaya.remote/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/Korg1ch/tenaya.remote/build.yml?style=flat-square&label=build&labelColor=1D1B20)](https://github.com/Korg1ch/tenaya.remote/actions)
[![Android](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=flat-square&labelColor=1D1B20)](https://github.com/Korg1ch/tenaya.remote/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0-CCC2DC?style=flat-square&labelColor=1D1B20)](LICENSE)

<!-- Скриншоты (раскомментировать после добавления PNG в docs/media/)
<p align="center">
  <img src="docs/media/touchpad.png" width="23%" alt="Тачпад" />
  <img src="docs/media/keyboard.png" width="23%" alt="Живая клавиатура" />
  <img src="docs/media/gamepad.png" width="23%" alt="Режим геймпада" />
  <img src="docs/media/settings.png" width="23%" alt="Настройки" />
</p>
-->

## Скачать и установить

<a href="https://github.com/Korg1ch/tenaya.remote/releases/latest">
  <img src="https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C_APK-GitHub_Releases-73DC91?style=for-the-badge&logo=github&logoColor=white&labelColor=1D1B20" alt="Скачать APK с GitHub Releases" height="36" />
</a>

Если впервые на GitHub:
1. Нажми **Скачать APK** выше, пролистай вниз до блока **Assets** и скачай `Tenaya-Remote-x.x.x.apk` (не `-unsigned.apk`).
2. Открой скачанный файл на телефоне и разреши установку.
3. Подключи телефон и ТВ к **одному Wi-Fi**, открой приложение, выбери ТВ из списка и один раз введи 6-значный код с экрана телевизора.

> [!NOTE]
> APK универсальный (чистая Java без нативных `.so`-библиотек) — работает на `arm64-v8a`, `armeabi-v7a`, `x86` и `x86_64`.

## Почему он крутой

- **Настоящий инерционный тачпад вместо унылых стрелочек**: плавные свайпы на 360° с хвостом инерции, настройкой чувствительности, живой точкой-аурой, тапом двумя пальцами для «Назад» и быстрым скроллом двумя пальцами. При желании в один клик переключается в 8-позиционную крестовину или цифровой геймпад на 6 пальцев.
- **Смехотворный вес и нулевой жор**: ~200 КБ APK (меньше одной фотки с камеры), ~1.2 МБ оперативки, холодный старт ~350 мс, **0 внешних зависимостей**. Никакого Gradle, AndroidX, Compose и раздутых фреймворков — чистая Java 8 поверх голого `android.jar`.
- **Вылизанная хаптика**: 3-уровневый движок вибрации (LRA-примитивы на API 30+, амплитудные огибающие на API 26+, чёткие импульсы для старых ERM-моторов) на отдельном потоке, ползунок силы на 10 шагов и свой тактильный характер у каждой кнопки.
- **Живая клавиатура и голос**: текст с клавиатуры телефона летит на ТВ в реальном времени (кириллица, свайп-ввод, вставка из буфера в 1 тап), плюс голосовой ввод через телефон или нативный PCM-поток в ассистент ТВ.
- **Глубокая интеграция с Android**: виджет 4×2 с переключением ТВ, плитка в шторке, панель «Управление устройствами» (питание, пауза, ползунок громкости), опциональный мини-пульт на экране блокировки, «Поделиться» на ТВ (ссылки и текст), а также `tenaya://` и Broadcast API для Tasker и NFC-меток.
- **Адаптивный Material 3 и ноль мусора**: цвета из обоев (Авто / Светлая / Тёмная), удобная вёрстка под телефоны, планшеты, складные экраны и ландшафт, поддержка TalkBack — и ноль аккаунтов, рекламы и трекеров.

## Частые вопросы

<details>
<summary><b>Какие телевизоры поддерживаются?</b></summary>

Любые Android TV и Google TV с поддержкой Android TV Remote Service v2 (Sony, Xiaomi, TCL, Philips, Nvidia Shield, Chromecast с Google TV, большинство ТВ-приставок), а также совместимые открытые демоны ATVR v2. Проприетарные системы не на Android (LG webOS, Samsung Tizen, Roku и др.) не поддерживаются.
</details>

<details>
<summary><b>Можно ли включить полностью выключенный телевизор?</b></summary>

Из режима сна — да, одним тапом по питанию. Если ТВ **полностью обесточен** и отключает питание Wi-Fi/Ethernet без поддержки Wake-on-LAN / WoWLAN, включить его по сети невозможно — точно так же, как и официальным приложением Google TV. Для приставок с WoL можно указать сетевой MAC-адрес в *Добавить ТВ по IP*.
</details>

<details>
<summary><b>Телевизор не находится в списке</b></summary>

Проверь, что телефон и ТВ в одной Wi-Fi сети, а на роутере выключена изоляция клиентов (AP/Client Isolation). ТВ всегда можно добавить вручную по IP (*Выбрать устройство -> Добавить ТВ по IP*).
</details>

<details>
<summary><b>Почему не нужны Bluetooth и геолокация?</b></summary>

Всё работает по локальному Wi-Fi (mDNS + mTLS TCP `:6466`/`:6467`). Микрофон запрашивается только при включении нативного PCM-голоса в ТВ, уведомления — только при включении мини-пульта на экране блокировки.
</details>

## Под капотом

| Подсистема | Реализация |
|---|---|
| **Стек и зависимости** | Чистая Java 8 + `android.jar` (`minSdk 21`, `targetSdk 35`), **0 внешних библиотек** |
| **Сборка** | `aapt2 optimize` -> `javac --release 8 -g:none` -> `R8 --release` -> несжатый `STORED (m=0)` `classes.dex` (прямой ART mmap, минимальный `vdex`) -> `zipalign` -> `apksigner` |
| **Протокол и безопасность** | Чистый Android TV Remote v2 (самописный Protobuf wire-кодек, RSA-2048 X.509 mTLS, TOFU-пиннинг сертификата, стабильный ID при смене DHCP IP) |
| **UI и анимации** | 100% процедурные векторные иконки на Canvas (0 растра), аналитические пружины M3, zero-allocation `TouchpadView.onDraw()` |
| **Вибрация** | Предрасчитанный кэш `VibrationEffect` в отдельном `HandlerThread` со склейкой (coalescing) непрерывных жестов |
| **SHA-256 подписи релизов** | `F8:34:5F:C4:47:63:EF:D2:B2:59:90:D5:B7:E8:08:CA:77:28:9B:19:C7:A9:5C:7B:6A:15:AE:79:AA:D1:86:D8` |

Подробный разбор архитектуры и инженерных решений — в [ARCHITECTURE.md](ARCHITECTURE.md).

<details>
<summary><b>Управление и жесты</b></summary>

| Кнопка / жест | Действие на ТВ |
|---|---|
| Тап / удержание тачпада | `OK` / удержание `OK` (контекстное меню) |
| Свайп / флинг | Навигация на 360° с хвостом инерции |
| Тап / свайп двумя пальцами | `Назад` / ускоренная прокрутка (`1.75x`) |
| Меню / Назад / Домой | `KEYCODE_MENU` / `KEYCODE_BACK` / `KEYCODE_HOME` |
| Микрофон (тап / удержание) | Голосовой ввод (`RU` / `Авто` / `EN` или PCM в ТВ) / живая клавиатура |
| Назад / Плей-Пауза / Вперёд | Медиа-управление (удержание — перемотка) |
| Громкость − / + (и кнопки телефона) | Шаг громкости с мягким упором на `0` и `max` |
| Питание (тап / удержание) | Сон или пробуждение (или WoL) / меню питания ТВ |

</details>

<details>
<summary><b>Автоматизация (Tasker, MacroDroid, NFC, ADB)</b></summary>

Диплинки (`tenaya://cmd?cmd=...`):
```text
tenaya://cmd?cmd=play_pause
tenaya://cmd?cmd=wake
tenaya://cmd?cmd=mute
tenaya://cmd?cmd=link&url=https://youtu.be/dQw4w9WgXcQ
tenaya://cmd?cmd=text&text=привет
```

Broadcast Intent:
```bash
adb shell am broadcast -a tenaya.korg1ch.remote.ACTION_CMD \
  -n tenaya.korg1ch.remote/.RemoteCommandReceiver \
  --es cmd play_pause
```
Команды `cmd`: `play_pause`, `play`, `pause`, `next`, `prev`, `rewind`, `ff`, `vol_up`, `vol_down`, `mute`, `power`, `wake`, `home`, `back`, `ok`, `up`, `down`, `left`, `right`, `menu`, `search`, `enter`, `text` (`--es text ...`), `link` (`--es url ...`), `key` (`--ei keycode ...`). Опционально `--es device <id-или-ip>`.
</details>

<details>
<summary><b>Сборка из исходников и проверка подписи</b></summary>

Нужны JDK 11+ и Android SDK (`build-tools` с `aapt2`/`d8.jar`/`zipalign`/`apksigner` и `platforms/android-35`+).

```bash
# Linux / macOS (F-Droid и CI)
chmod +x ./build.sh
./build.sh                 # подписанный out/tenaya-remote.apk
./build.sh --unsigned      # выровненный неподписанный out/tenaya-remote-unsigned.apk
```

```powershell
# Windows
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

Проверка скачанного релиза:
```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs Tenaya-Remote-<version>.apk
```
</details>

---

Часть экосистемы **Tenaya** (*Tenaya Remote*, *Tenaya Launcher*, *Tenaya Mount*).
Лицензия **GNU GPL v3.0 или выше** ([LICENSE](LICENSE)). Бесплатно и с открытым кодом — внутри приложения нет рекламы, трекеров и даже кнопки доната.

*Независимый open-source проект, не связанный с Google LLC. Android и Android TV — товарные знаки Google LLC.*
