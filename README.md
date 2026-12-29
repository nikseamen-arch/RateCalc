# RateCal

Android-приложение с виджетами: курсы валют и календарь, календарь месяца, только курсы, а для экрана блокировки One UI ближайшее событие или дата.
Источники курсов: ЦБ РФ, Мосбиржа, Yahoo Finance.

- Пакет: `app.ratecal.stable` (не менять, иначе обновление не встанет поверх установленной версии)
- Android 8.0 и новее

## Экран блокировки

`work/LockWatch.kt` узнаёт по признакам уведомлений, что внизу экрана появился плеер, режим Samsung или «живое» уведомление (`data/YieldPrefs.kt`), `widget/WidgetVeil.kt` меняет видимость виджетов. Тексты уведомлений не читать и не записывать.

### Строка под часами

`widget/LockWidget.kt` и `data/LockPlan.kt`: виджет 2×1 «Дата и события» для системной строки Samsung. Строка не документирована, виджет попадает в неё через `res/xml/lock_info*.xml` и `res/values/samsung_widget_attrs.xml`. Проверено на Galaxy Fold, One UI 9: 2×1 около 119×53 dp. Под плеером он не гаснет: стоит вверху.

## Сборка

GitHub Actions собирает APK при каждой загрузке в `main`: **Actions → последний запуск → Artifacts → RateCal-apk**. Новая версия сама появляется в [Releases](https://github.com/nikseamen-arch/RateCalc/releases).

Нужны секреты репозитория: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Сборка сверяет отпечаток сертификата и останавливается, если ключ другой.

## Новая версия

1. В `app/build.gradle.kts` увеличить `versionCode` на 1 и поменять `versionName`.
2. Дополнить `CHANGELOG.md`.
3. Обновить `RELEASE.md`: это описание выпуска.
4. Непроверенное собирать в ветке `check-номер`. Загрузка в `main` с новым `versionName` **сразу публикует** APK в Releases.

Файл ключа и пароль в репозиторий не добавлять.

## Проверка на эмуляторе

**Actions → Build → Run workflow** дополнительно запускает APK на эмуляторе. Снимки экранов: артефакт `smoke` и ветка `ci-output`.
