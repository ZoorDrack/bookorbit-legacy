# Ревью прототипа 0.0.1 от 12 декабря 2026 г.

## Результаты

| Приоритет | Наблюдение | Изменение в 0.0.2 |
| --- | --- | --- |
| Критический | Ручной POST передавал cfi=null. Повторный GET не исключал изменение позиции между запросами. | Удалены метод и кнопка записи. Сетевой клиент запрещает операции изменения прогресса. |
| Высокий | Старый шаг установки Android SDK запрашивал отсутствующий пакет tools. Lint блокировал targetSdk 28. | Установлены конкретные платформы через sdkmanager, targetSdk 34 при minSdk 19. Lint остаётся обязательным. |
| Высокий | При загрузке существовали несколько копий до 16 МиБ и полный текст. | Буфер 8192 байта, проверка длины, разбор временного файла перед переименованием. Ограничены глубина, заголовки, индекс, текст и JSON. Пик памяти на устройстве ещё не измерен. |
| Высокий | Процент не определяет точное место в DOM книги. Нулевая позиция по умолчанию могла выглядеть как сохранённая. | Поддержаны простые точечные CFI, отдельно обозначен переход по проценту. Пустая позиция не заменяет локальную. |
| Средний | Прокрутка могла выполниться до измерения текста или после повторного открытия экрана. | Восстановление до отрисовки, отсечение устаревших обработчиков и повторная привязка при повороте. |
| Средний | Длинная форма входа могла не поместиться на экране. | Прокручиваемая форма, адрес вводится пользователем и запоминается после входа. |

## Контракт сервера

Сверка с [сервером](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/main.ts) и [Android-клиентом](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/core/network/ApiService.kt). Базовый путь `/api/v1`. На NAS открылась страница входа. Версию установленного сервера определить не удалось. Проверка с авторизацией на конкретном NAS ещё не выполнена.

| Запрос | Что использует Legacy |
| --- | --- |
| POST [auth/login](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/auth/auth.controller.ts) | username и password, в ответе accessToken и user.id |
| POST [auth/refresh](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/auth/auth.service.ts) | При 401 одна попытка с cookie refresh_token, затем повтор запроса с новым Bearer |
| GET [libraries](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/library/library.controller.ts) | Массив библиотек с id и name |
| POST libraries/{id}/books | [sort и pagination](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/core/model/Query.kt), нумерация с 0, размер 50. Ответ items и total |
| GET [books/{bookId}](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/book.controller.ts) | Название, авторы, files. Предпочтение FB2 с role primary |
| GET books/files/{fileId}/download | Полная загрузка при LibraryDownload. В официальном клиенте есть также serve. Legacy использует download для офлайна |
| GET books/files/{fileId}/progress | [Позиция файла](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/book.service.ts), percentage в шкале 0–100, cfi и textUpdatedAt. Для пустого ответа, null или нуля без CFI и даты нет предложения сбросить локальное место |

Сервер поддерживает POST и DELETE на маршруте progress. В Legacy оба запрещены. Проверка синхронизации должна учитывать [модель записи](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/dto/save-progress.dto.ts) и [решения официального клиента](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/feature/reader/ReaderProgressRepository.kt). Используются контракты, код референсных проектов в приложение не включён.

## Как проверять CFI

Для [FB2](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/client/public/assets/foliate/fb2.js) каждый преобразованный дочерний элемент первого body образует отдельный документ. [Foliate](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/client/public/assets/foliate/view.js) добавляет путь к узлу к [индексу документа](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/client/public/assets/foliate/epubcfi.js). У тестовой книги `epubcfi(/6/4!/4/2/4/1:0)` означает второй документ, body, section, второй дочерний элемент после title, первый текстовый узел, смещение 0. Ожидается «Глава 2, абзац 01». Это синтетическая фикстура. Сравнение с реальной парой клиентов ещё требуется.

## Подтверждение сборки

[Запуск № 4](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/48986944684) на коммите `15a07a5` прошёл компиляцию исходников с android.jar API 19, assembleDebug, пять JVM-тестов, lintDebug, проверку minSdk в APK и apksigner для API 19. Схемы v1 и v2 подтверждены. Предупреждение apksigner касается служебного файла AGP в META-INF без защиты v1. Проверка подписи завершилась успешно. Физический запуск на KitKat не выполнялся.

SHA-256 APK `c24f7b9ca674a2005a4a491ec2a773a990f42fdb657474a354331324f2213f22`


## Дополнение 0.0.4

Скачивание требует LibraryDownload, а /serve использует getFileInfo с verifyFileAccess. После отказа на скачивание сервер сам решает, разрешить ли чтение. В этом режиме HTTP-кеш выключен, XML разбирается из ограниченного потока. Тело ответа не записывается на диск.

На устройстве наблюдался SSLHandshakeException. Происхождение сертификата от Let’s Encrypt подтверждено владельцем. Отсутствие доверенного корня на KitKat является вероятной причиной. Проверка конкретной цепочки, её промежуточных сертификатов и набора шифров на планшете ещё не выполнена.

Официальные PEM сохранены без изменений из [ISRG Root X1](https://github.com/letsencrypt/website/blob/main/static/certs/isrgrootx1.pem) и [ISRG Root X2](https://github.com/letsencrypt/website/blob/main/static/certs/isrg-root-x2.pem). Их SHA-256 по DER проверяется в TrustTest. См. [совместимость платформ](https://letsencrypt.org/docs/certificate-compatibility/).

[Сборка № 6](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/49001907448) на коммите ca33ccc прошла проверку API 19, 17 JVM-тестов, Android Lint, проверку подписей v1 и v2 и побайтовое сравнение двух PEM внутри APK. SHA-256 файла BookOrbit-Legacy-debug.apk равен c913e3ee50e68affad5e36e6568d509136946b8742515b5b7a4996d4afb75679.


## HTTPS в 0.0.5

После перехода на 0.0.4 на планшете открылась книга, но при проверке HTTPS остался TLS-HANDSHAKE. Это не устанавливает причину ошибки. Совместимость с современными шифрами и SNI проверяется отдельно от доверия к корневым сертификатам.

На API 19 используется локальный SSLContext с [Conscrypt 2.5.3](https://github.com/google/conscrypt/blob/2.5.3/android/build.gradle). Учтён [набор шифров Android](https://developer.android.com/reference/javax/net/ssl/SSLSocket). Имя сервера передаётся при создании сокета. Адаптер KitKat получает имя из конструктора сокета. Прямой вызов Conscrypt.setHostname допустим только для сокетов, распознанных Conscrypt.isConscrypt. Системные провайдеры, проверка имени в HttpsURLConnection и настройки обратного прокси не изменяются. Conscrypt поставляется с нативными библиотеками и увеличивает размер установки. На устройстве требуется замерить фактическое потребление памяти.

Проверка из экрана подключения выполняет GET /api/v1/auth/login-options. В отличие от авторизации ей не требуется учётная запись. В ответе пользователю показываются код HTTP и согласованный шифр либо класс проблемы и стадия проверки.

Тест на эмуляторе API 19 использует временный сервер с TLS 1.2 и ECDHE-RSA-AES128-GCM-SHA256. Проверяются запрос через HttpsURLConnection по IP и отдельное TLS-соединение с доменным именем. Для второго запроса сервер требует заданное имя SNI. Тестовый центр сертификации создаётся только на время CI, его открытый сертификат включается исключительно в тестовый пакет Android. Отдельная проверка ожидает отказ от штатной конфигурации доверия для этой тестовой цепочки. Внешний сервер пользователя и его данные в CI не используются.

[Сборка № 9](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/49005872144) на коммите e228417 прошла компиляцию с API 19, 17 JVM-тестов, lint, проверку подписей v1 и v2 и установку на эмулятор Android 4.4.2 x86. Получен TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256, проверено имя SNI и отклонена недоверенная тестовая цепочка. APK занимает 3 843 209 байт, SHA-256 b4aed41e2f9faf2795d411afd4fdfc2b17ad04c52611914a2c2fb53d6b56ccfc. Реальный вход на NAS с физического планшета этим тестом не подтверждён.
