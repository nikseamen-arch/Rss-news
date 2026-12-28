# Premium News

Читалка новостей для Android, которая бережёт трафик. Собирает ленты RSS с выбранных вами сайтов, показывает их в программе и в виджетах, а статьи сохраняет для чтения без сети. Сделана для Samsung Galaxy Fold и медленного или платного интернета.

Рекламы и аналитики нет. Интерфейс на русском языке.

## Что умеет

- **Свои источники.** Любая лента RSS или Atom по адресу https. Список можно перенести из другой программы файлом OPML. Для начала добавлены BBC, The Guardian, Al Jazeera и Reuters, их можно отключить.
- **Чтение без сети.** Для каждой новости сохраняется анонс, часть статьи или весь текст, как выберете.
- **Удобный список.** Категории, поиск, избранное, отметка непрочитанного, уведомления о новых статьях.
- **Fold.** На раскрытом экране лента и статья стоят рядом.
- **Пять виджетов.** Компактный, главная новость и две следующие, лента, дашборд с фото и расход трафика за сегодня.
- **Четыре темы.** AMOLED, Samsung Blue, светлая и Neon. Размер текста и шрифт статьи настраиваются.
- **Резервная копия.** Источники, избранное и настройки в одном файле. Адрес и токен вашего AI-сервера в него не попадают.

## Трафик

- Дневной лимит, по умолчанию 100 МБ. Его можно изменить или отключить.
- Фото: обычный режим, экономия или совсем без картинок.
- Режим «Только по Wi-Fi» и полный офлайн.

Программа считает только собственный трафик, и это оценка: данные оператора могут немного отличаться.

## Пересказы статей

По желанию программа показывает короткие пересказы, которые делает нейросеть. Для этого нужен свой аккаунт Cloudflare, инструкция лежит в [cloudflare/START-RU.txt](cloudflare/START-RU.txt). Пока вы не укажете адрес своего сервера, статьи никуда не отправляются. Всё остальное работает и без него.

Если стоит [My Launcher](https://github.com/nikseamen-arch/My-launcher), ленту можно читать прямо на его странице новостей.

## Установка

Нужен Android 15 или новее. Скачайте APK со страницы [Releases](https://github.com/nikseamen-arch/Rss-news/releases) и откройте его.

Нашли ошибку? Напишите в [Issues](https://github.com/nikseamen-arch/Rss-news/issues).

## Для разработчиков

Kotlin, Jetpack Compose, Room, WorkManager. Нужны JDK 17 и Android SDK 35:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

APK окажется в `app/build/outputs/apk/debug`. Устройство проекта описано в [PROJECT.md](PROJECT.md), история версий в [CHANGELOG.md](CHANGELOG.md), старые технические заметки в [docs/notes-1.6.md](docs/notes-1.6.md).

---

**Premium News** is an RSS reader for Android 15+ built to save data: a daily traffic limit, offline reading, five widgets and a two-pane layout for the Galaxy Fold. Optional AI summaries run through your own Cloudflare account. No ads, no analytics. The interface is in Russian.
