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

Сверка с [сервером](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/main.ts) и [Android-клиентом](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/core/network/ApiService.kt). Базовый путь `/api/v1`. На NAS открылась страница входа. Пользователь указал версию v3.12.0. В 0.0.5 пользователь подтвердил авторизацию по HTTPS. Обмен через новый маршрут на NAS ещё нужно проверить.

| Запрос | Что использует Legacy |
| --- | --- |
| POST [auth/login](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/auth/auth.controller.ts) | username и password, в ответе accessToken и user.id |
| POST [auth/refresh](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/auth/auth.service.ts) | Для запросов с разрешённым повтором при 401 одна попытка с cookie refresh_token, затем повтор с новым Bearer. Для PUT повтор запрещён |
| GET [libraries](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/library/library.controller.ts) | Массив библиотек с id и name |
| POST libraries/{id}/books | [sort и pagination](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/core/model/Query.kt), нумерация с 0, размер 50. Ответ items и total |
| GET [books/{bookId}](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/book.controller.ts) | Название, авторы, files. Предпочтение FB2 с role primary |
| GET books/files/{fileId}/download | Полная загрузка при LibraryDownload. В официальном клиенте есть также serve. Legacy использует download для офлайна |
| GET books/files/{fileId}/progress | [Позиция файла](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/book.service.ts), percentage в шкале 0–100, cfi и textUpdatedAt. Для пустого ответа, null или нуля без CFI и даты нет предложения сбросить локальное место |

Сервер поддерживает POST и DELETE на маршруте progress. В Legacy оба запрещены. Проверка синхронизации должна учитывать [модель записи](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/dto/save-progress.dto.ts) и [решения стороннего клиента](https://github.com/deranjer/bookorbit-android/blob/a55eaa13d8ba27cd143dda882836ed35a4dc923f/app/src/main/java/com/bookorbit/feature/reader/ReaderProgressRepository.kt). Используются контракты, код референсных проектов в приложение не включён.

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

## 0.0.6 · Протокол ручной отправки

Сверены [маршруты](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/reading-progress.controller.ts), [схема записи](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/dto/reading-progress.dto.ts) и [проверка давности](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/reading-progress.service.ts). Прежний маршрут /books/files/{fileId}/progress остаётся только для GET.

1. Для точного UTF-16-смещения требуется обратимое преобразование в CFI. GET /api/v1/reading-progress?fileId=42 должен вернуть одну запись items с тем же fileId. Сохраняем для сравнения обе метки времени, процент и CFI. Для кеша сверяем байты через SHA-256. В режиме /serve без кеша используется только что полученный текст.
2. Блокируем передачу, если CFI не сопоставлен, точка не впереди, процент уменьшится, есть номер страницы, маркеры озвучки, Kobo или KOReader. Нулевая позиция без CFI и без меток времени считается пустой.
3. После подтверждения сверяем запись повторным GET. В PUT /api/v1/reading-progress отправляется один элемент writes с fileId, kind=text, text.cfi, percentage и editedAt. Вместо часов планшета используем более позднюю из updatedAt и text.updatedAt. Для отсутствующей позиции используем начало эпохи UTC, чтобы любая вновь созданная запись оказалась новее.
4. При superseded сообщаем о конфликте. Для saved требуем совпадение CFI, корректный fileId и подтверждение возвращённой позиции отдельным GET. При сбое после начала PUT результат может быть неизвестен. Автоповтора нет.
5. На сервере проверка и upsert выполняются раздельно, точность сравнения — миллисекунды. Это не атомарная гарантия. [Сохранение на сервере](https://github.com/bookorbit/bookorbit/blob/9c308a1875764c90278e7f0cf94ccf2ebe1b2000/server/src/modules/book/book.service.ts) также может обновить статус и связанные позиции. Сам клиент не вызывает методы смены статуса.

Имитатор проверяет форму обмена и воспроизводит отклонение устаревшей записи. Он не подтверждает наличие маршрута, правила прав и побочные эффекты на конкретной установке BookOrbit.

## Проверка 0.0.6

[GitHub Actions № 10](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/49007550386) для 6b5f123 собрал подписанный debug APK. Прошли проверка API 19, модульные тесты, lint, проверка minSdk 19 и подписей v1/v2. На эмуляторе Android 4.4.2 x86 пройдены TLS, SNI, отказ недоверенному УЦ и обмен с локальным имитатором. Для файла 42 клиент сохранил epubcfi(/6/8!/4/2/4/1:5), прочитал его через прежний GET, проверил смещение и заблокировал отправку из главы 3.

Дополнительная проверка с функциями fromRange и toRange из epubcfi.js BookOrbit на двух синтетических деревьях дала тот же адрес четвёртой главы и путь epubcfi(/6/4!/4/2[a]/2/4[p1]/1:2) во вложенном разделе после символа вне BMP. Обратный переход по числовым шагам без ID вернул нужный текстовый узел и смещение. Запуск всей веб-читалки и проверка установленного на NAS сервера в эту проверку не входят.

## BookOrbit v3.12.0

В теге установленной версии [контроллер](https://github.com/bookorbit/bookorbit/blob/v3.12.0/server/src/modules/book/reading-progress.controller.ts) зарегистрирован в [модуле книг](https://github.com/bookorbit/bookorbit/blob/v3.12.0/server/src/modules/book/book.module.ts). Для 0.0.6 доступны GET /api/v1/reading-progress?fileId=… и PUT /api/v1/reading-progress. [Схема записи](https://github.com/bookorbit/bookorbit/blob/v3.12.0/server/src/modules/book/dto/reading-progress.dto.ts) принимает fileId, kind, percentage, editedAt и text.cfi. Схема ответа содержит items для GET и results для PUT. Проверены исходники тега. Доступ через конкретный прокси и права профиля не проверялись.

В [saveOne версии 3.12.0](https://github.com/bookorbit/bookorbit/blob/v3.12.0/server/src/modules/book/reading-progress.service.ts) ответ superseded зависит от сравнения общей updatedAt с editedAt. Отдельная text.updatedAt в этом сравнении не участвует. Legacy повторно проверяет обе метки перед отправкой, однако после последнего GET изменение только текстовой метки может пройти незамеченным. Проверка и сохранение раздельны. Избегать одновременной записи, особенно при подключении других клиентов синхронизации.

[Преобразование FB2](https://github.com/bookorbit/bookorbit/blob/v3.12.0/client/public/assets/foliate/fb2.js) и [обработка CFI](https://github.com/bookorbit/bookorbit/blob/v3.12.0/client/public/assets/foliate/epubcfi.js) совпали с ранее проверенными файлами. Дополнительные body идут после основного текста. При добавлении сносок и иллюстраций проверять пути до и после элемента по DOM этого преобразования.

## 0.0.7 · Экран чтения

[Сборка № 11](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/49062652855) проверила исходники приложения с android.jar API 19, модульные тесты, lint, minSdk 19 и подпись v1/v2. На эмуляторе Android 4.4.2 x86 пройдены TLS, отправка и сверка CFI через имитатор и новый сценарий интерфейса ReaderProbe.

Тест открывает скачанный FB2 из списка с локальным смещением 1321. Пара событий касания центра показывает меню. Проверяются высота и прокрутка области текста до и после показа панелей, переход к смещению 9000 и возврат. Затем тест переводит Activity в альбомную ориентацию, проверяет видимость исходного символа и сохранённое смещение. Первое нажатие «Назад» закрывает панели, второе возвращает к списку. В этом сценарии переходы и системная кнопка вызываются через методы Android Views и Activity.

Модули Api, ProgressSync, Fb2 и Fb2Positions не менялись после 0.0.6. Тест обмена работает с имитатором, локальная проверка экрана чтения не использует учётные данные сервера. На физическом планшете отдельно проверить жесты у краёв, удобство кнопок, открытие оглавления и настроек, возврат к каталогу, сетевое сравнение позиций и поведение после сворачивания.

[Сборка № 12](https://github.com/ZoorDrack/bookorbit-legacy/actions/runs/49062962847) повторила эти проверки и добавила 24 варианта разметки на том же эмуляторе. Для 320 × 480 и 600 × 960 dp в двух ориентациях, двух темах и при размерах текста 14, 22 и 40 sp проверены сохранение первой видимой строки при показе и скрытии панелей, высота области чтения, границы кнопок и минимальный размер 48 dp. Все варианты прошли. Тест меняет размеры области разметки в памяти. Это не испытание на 24 устройствах.
