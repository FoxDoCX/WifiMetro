# Что нового в WifiMetro 3.4

### Сборка 124 · 29 декабря 2026

В окне «В пути» нажмите «Свернуть», чтобы вернуться к карте. Под картой останутся текущая станция, оставшееся время и кнопка «Развернуть». Таймер продолжает отсчёт, а если поездка на паузе, пауза сохраняется. Сворачивание не завершает поездку и не добавляет её в сводку.

### Остальные изменения версии 3.4

- **Схема метро.** Все 448 станций встроенного набора получили единую разметку. Прямые и диагональные участки соединены плавными поворотами. Кольцевая, БКЛ и МЦК сохраняют форму окружностей. На дальнем масштабе видны конечные D1–D4 и ветка к Новопеределкину.
- **Карта и поиск.** Переключатель «Схема / Карта» находится под поиском. Двойное касание приближает выбранный участок. На схеме видна Москва-река, на географической карте также показаны улицы и парки. Прозрачность подложки регулируется в меню слоёв. Карта, поиск и построение маршрутов работают без интернета.
- **Пересадки.** Короткие переходы объединены общим контуром, длинные обозначены пунктиром. При выборе маршрута остальные линии приглушаются. Нажмите на строку пересадки под временем поездки, чтобы увидеть станции, направления и подсказки по вагонам.
- **В пути.** Можно поставить поездку на паузу, поправить текущую станцию и настроить напоминание за одну или две станции. В тоннеле приложение оценивает положение по времени. Для оповещений разрешите уведомления Android.
- **Личные отметки.** Можно запомнить сторону открытия дверей по направлению движения и отмечать загруженность. Оценка по времени суток и типу дня основана на ваших записях. Резервная копия сохраняет избранное, места и отметки.
- **Стоимость поездки.** Можно выбрать самый дешёвый из рассчитанных вариантов и оценить расходы за неделю или месяц. Итог зависит от зон, тарифов и числа поездок.
- **Wi-Fi и виджеты.** Обновлена повторная проверка соединения после потери интернета. Добавлены показатели качества связи, оценка трафика и виджеты Wi-Fi и маршрута. Скорость канала Wi-Fi может отличаться от скорости доступа в интернет.
- **Оформление и данные.** Появились чёрный фон для AMOLED, история обновлений данных и уведомления о закрытиях для избранных станций. Сведения о закрытиях зависят от последнего загруженного пакета.

### Установка

Требуется Android 10 или новее. Для обновления с 3.3 откройте **Настройки → Проверить наличие обновлений** или установите [универсальный APK](https://github.com/FoxDoCX/WifiMetro/releases/download/v3.4/WifiMetro-3.4-universal.apk) поверх предыдущей версии. Если уже установлена предыдущая сборка 3.4, скачайте новый APK и установите его поверх старого без удаления приложения. Встроенная проверка сравнивает названия версий и не предложит обновление с 3.4 на 3.4.

### Как обновить данные без переустановки

Откройте **Настройки → Инструменты → Обновление данных → Проверить обновления**. Подписанные пакеты обновляют карту, тарифы, расписание, пересадки и закрытия отдельно от APK. Для установки вручную скачайте [пакет №7](https://github.com/FoxDoCX/WifiMetro/releases/download/v3.4/WifiMetro-7.wdata) и выберите «Импорт .wdata или .wmap». Если пакет №7 уже установлен, повторный импорт не требуется. Время первых и последних поездов известно для части направлений.

---

# Что нового в WifiMetro 3.3

- **Построение маршрута.** На главном экране выберите «Отправление», затем «Куда едем?». В меню вариантов можно добавить промежуточную станцию и сравнить время, расстояние и стоимость.
- **Карта и геолокация.** При первом запуске Android предложит разрешить доступ к местоположению. Кнопка прицела на карте показывает положение телефона и расстояние до ближайшей станции. На схеме положение приблизительное. В тоннеле сигнал может пропадать.
- **Станции.** Добавлены схемы выходов, подсказки по вагонам для пересадок, заметки и личные отметки загруженности. Поиск станций и расчёт маршрута работают без интернета.
- **В пути.** Появились обратный отсчёт, подсказки о пересадках, голосовое сопровождение при наличии офлайн-голоса и крупный шрифт. Положение по таймеру можно поправить вручную.
- **Тройка.** Добавлены оценка расходов по зонам, сравнение с ценой проездного, таймер пересадки и сводка поездок. Цена проездного и минуты пешком вводятся вручную.
- **Инструменты.** В настройках доступны обновление данных, геолокация и инструменты карты. На главном экране есть диагностика Wi-Fi, VPN и частного DNS, а также помощь в пути.

### Как обновить данные без переустановки

Откройте **Настройки → Инструменты → Обновление данных → Проверить обновления**. Карта, тарифы, расписание, пересадки и закрытия сверяются с подписанным пакетом. Автопроверку можно включить отдельно. Для ручной установки скачайте [пакет №5](https://github.com/FoxDoCX/WifiMetro/releases/download/v3.3/WifiMetro-5.wdata) и выберите «Импорт .wdata или .wmap».

В пакет №5 входят те же данные, что и в APK 3.3. Это не онлайн-табло. Сведения о первых и последних поездах доступны для части направлений. При отсутствии связи можно установить резервный пакет из приложения.

### Установка

Для большинства пользователей подойдёт [универсальный APK](https://github.com/FoxDoCX/WifiMetro/releases/download/v3.3/WifiMetro-3.3-universal.apk). Для обновления с 3.1.1 используйте встроенную проверку обновлений приложения или установите APK поверх старой версии. Требуется Android 10 или новее.


# WifiMetro — что изменено относительно старой сборки

База: fork [XeonDead/mosmetro-android](https://github.com/XeonDead/mosmetro-android)  
(он же поверх upstream [mosmetro-android/mosmetro-android](https://github.com/mosmetro-android/mosmetro-android)).

Версия на дату отчёта: **2.6.1** (`versionCode` 811 / 812 для ABI-сплитов).

---

## 1. Версия и целевая платформа

| Параметр | Было (upstream / старый fork) | Стало |
|---|---|---|
| `versionName` | 2.3.2 | **2.6.1** |
| `versionCode` | 77 | **81** (+ суффикс ABI: v7 → `*10+1`, v8 → `*10+2`) |
| `compileSdk` | 31 → 35 (fork) | **36** (Android 16) |
| `targetSdk` | 25 → 30 (fork) | **36** |
| `minSdk` | 16 → 26 (fork) | **26** |
| ABI | universal / не зафиксировано | отдельные APK: **armeabi-v7a**, **arm64-v8a** |

Артефакты: `dist/WifiMetro-2.6.1-android16-*-debug.apk`

---

## 2. Критические багфиксы (падал / ломал работу)

### `Notify.java`
- **Было (fork):** в `show()` создавался пустой `new NotificationCompat.Builder(...).build()` — foreground/уведомления без контента.
- **Стало:** `super(context, CHANNEL_ID)` + нормальный `build()`, канал уведомлений, `ServiceCompat.startForeground(..., DATA_SYNC)`.

### `DnsClient.java`
- **Было (fork):** `InetSocketAddress.toString()` → строки вида `/1.1.1.1:53`, DNS ломался.
- **Стало:** берётся `getHostAddress()` / `getHostString()`.

### `WifiUtils.isEnabled()`
- **Было (fork):** вместо «Wi‑Fi включён» проверялся `SupplicantState` (association) — ложные «Wi‑Fi выключен».
- **Стало:** снова `WifiManager.isWifiEnabled()`; отдельно добавлен `isAssociated()`.

### `BackendWorker.java`
- **Было (fork):** `new Constraints(NetworkType.UNMETERED, false, false, false)` — несовместимо/хрупко на WorkManager 2.10.
- **Стало:** `Constraints.Builder`, ошибки старта не валят приложение.

### Краш при открытии на Android 15/16
- Тема **Holo** (`Theme.Holo.*`) заменена на **DeviceDefault**.
- `registerReceiver` без флагов → `Util.registerReceiver(..., EXPORTED/NOT_EXPORTED)`.
- Старт `MosMetroApp` обёрнут в try/catch (Logger / WorkManager / Sentry), чтобы побочный сбой не ронял UI.

---

## 3. Android 12–16 совместимость

- `android:exported` для Activity/Receiver с intent-filter.
- `POST_NOTIFICATIONS` + запрос при старте настроек (API 33+).
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`.
- Сервисы: `foregroundServiceType="dataSync"` (ConnectionService, ReceiverService).
- Запуск сервисов через `ContextCompat.startForegroundService` (`Util.startService`).
- PendingIntent: всегда `FLAG_IMMUTABLE` (`Util.pendingFlags`).
- `ACCESS_FINE_LOCATION` (SSID на новых Android, иначе `<unknown ssid>`).
- `ACCESS_BACKGROUND_LOCATION` в манифесте.
- `WRITE_EXTERNAL_STORAGE` ограничен `maxSdkVersion=28`.
- Cleartext / network security: разрешён HTTP для captive portals (`wi-fi.ru`, `welcome.wi-fi.ru`, `auth.wi-fi.ru`, `gowifi.ru`, `mos.ru` и др.).
- Ранний `startForeground` в `ConnectionService.onStartCommand` (требование O+/FGS).

---

## 4. Сети / провайдеры (SSID)

Добавлено к списку поддержки:

- городской Wi‑Fi: `Moscow_WiFi_Free`, `Moscow_WIFI_Free`, `Moscow_Wi-Fi_Free`
- МТС: `MTS_WiFi_Free`, `MTS_WIFI_Free`
- сравнение SSID — **case-insensitive**

Уже было (транспорт Maximtelecom и др.):  
`MT_FREE`, `MosMetro_Free`, `MosGorTrans_Free`, `CPPK_Free`, `Air_WiFi_Free`, `AURA`, …  
+ ByFly (Беларусь) из fork.

> Важно: для `MTS_WiFi_Free` и части `Moscow_WiFi_Free` SSID добавлен,  
> но отдельный портал (МТС ID / Mos ID / SMS) может потребовать нового Provider —  
> автологин через `auth.wi-fi.ru` / `welcome.wi-fi.ru` работает там, где портал тот же.

---

## 5. Зависимости и сборка

Обновлено (по сравнению с upstream 2023; частично уже в XeonDead):

- Android Gradle Plugin **8.13**, Gradle wrapper **8.13**
- OkHttp, WorkManager, Sentry, dnsjava, jsoup, RecyclerView и др. — актуальные версии fork + наши правки
- Добавлен `gradlew` / `gradle/wrapper` (в исходном fork wrapper не было)
- `local.properties` для локального SDK (не коммитить секреты)
- ABI splits в `app/build.gradle`

---

## 6. Ключевые изменённые файлы

```
app/build.gradle
app/src/main/AndroidManifest.xml
app/src/main/res/xml/network_security_config.xml
app/src/main/res/values/themes.xml
app/src/main/res/values-v11/themes.xml
app/src/main/res/values-v14/themes.xml
app/src/main/res/values-v21/themes.xml

app/src/main/java/pw/thedrhax/util/Notify.java
app/src/main/java/pw/thedrhax/util/WifiUtils.java
app/src/main/java/pw/thedrhax/util/Util.java
app/src/main/java/pw/thedrhax/util/PermissionUtils.java
app/src/main/java/pw/thedrhax/mosmetro/httpclient/DnsClient.java
app/src/main/java/pw/thedrhax/mosmetro/MosMetroApp.java
app/src/main/java/pw/thedrhax/mosmetro/services/BackendWorker.java
app/src/main/java/pw/thedrhax/mosmetro/services/ConnectionService.java
app/src/main/java/pw/thedrhax/mosmetro/services/ReceiverService.java
app/src/main/java/pw/thedrhax/mosmetro/services/NetworkReceiver.java
app/src/main/java/pw/thedrhax/mosmetro/services/BootReceiver.java
app/src/main/java/pw/thedrhax/mosmetro/activities/SettingsActivity.java
app/src/main/java/pw/thedrhax/mosmetro/activities/DebugActivity.java
app/src/main/java/pw/thedrhax/mosmetro/activities/ConnectionServiceActivity.java
app/src/main/java/pw/thedrhax/mosmetro/widgets/ToggleWidget.java
app/src/main/java/pw/thedrhax/mosmetro/updater/UpdateChecker.java
app/src/main/java/pw/thedrhax/mosmetro/authenticator/Provider.java
app/src/main/java/pw/thedrhax/mosmetro/authenticator/ProviderMetrics.java
```

---

## 7. Чего ещё нет (осознанно)

- Полноценный silent-login для **МТС ID** / **Mos ID / SMS** без дампа captive portal.
- Release-подпись своим keystore (сейчас debug APK).
- PR обратно в upstream (репозиторий upstream фактически заморожен с 2023).

---

## 8. Как ставить

1. Удалить предыдущую debug-сборку (если была).
2. Установить `dist/WifiMetro-2.6.1-android16-arm64-v8a-debug.apk` (на большинстве телефонов).
3. Выдать разрешения: геолокация (SSID), уведомления; при необходимости — игнор оптимизации батареи.
4. Включить автоподключение; при проблемах на MIUI — «постоянный фоновый процесс».

Лицензия проекта по-прежнему **GPL-3.0**.
