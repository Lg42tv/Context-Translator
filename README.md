<h1 align="center">Context Translator</h1>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="130">
</p>

## Overview

Context Translator is a small Android app with four ways to translate in three tabs:

- **Context**: how words and short expressions are really used, with example sentences, expressions, synonyms, antonyms, images and pronunciation (Reverso Context)
- **Translation**: words, phrases and whole texts (Google Translate)
- **Wikipedia**: the title of an article in another language (a chip next to Reverso in the Context tab)
- **Images**: the text in a photo, translated

It also works from other apps: select text and choose Context, Translation or Wikipedia in the selection menu, or use the Quick Settings tile.

- Requires Android 8.0 (API 26) or newer
- Needs only the `INTERNET` permission (plus the notification permission, asked only if you switch the notification on), with no account, ads or analytics

<br>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="32%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="32%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="32%">
</p>

## Download

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="70" width="200">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Lg42tv/Context-Translator)
<p align="left">
  <a href="https://github.com/lg42tv/Context-Translator/releases/latest">
    <img src="https://img.shields.io/badge/Download-181717?style=for-the-badge&logo=github&logoColor=white" height="70" width="200">
  </a>
</p>

## Features

- **Context** tab: up to 2 words in 22 languages, with translations by part of speech, examples, expressions, synonyms, antonyms, images and transcriptions (US/UK, Merriam-Webster, Cambridge)
- **Translation** tab: texts up to 5000 characters in about 250 languages, with language detection, transcription and more translations for words
- **Wikipedia** chip in the Context tab: find an article and get its title in any of about 340 Wikipedia languages
- **Images** tab: pick a photo, see it translated, download it and copy or listen to the text
- Pronunciation with online voices (US/UK English) or your phone's voice, which also works offline
- Automatic search while you type, a text selection menu (Context, Translation, Wikipedia), a Quick Settings tile and an optional notification
- History and favourites stored on your device and readable offline
- Reorderable tabs and result sections, optional last open tab, themes (incl. Black), palettes, Material You colors, layout size, 7 app languages

## Things to know

- **Unofficial and fragile.** The app reads public Reverso, Google Translate, Wikipedia, Merriam-Webster and Cambridge pages. If a site changes, that part can stop working until the app is updated.
- **Your searches leave the device.** Words and text you look up (and photos in the Images tab) are sent to the sites above; English words also go to merriam-webster.com and dictionary.cambridge.org for transcriptions. Turn off online pronunciation in Settings to use only your phone's voice.
- **Internet is required for new searches.** There is no offline dictionary yet.
- Context looks up at most 2 words. Not every language pair exists on Reverso.
- Settings, history (last 300 searches) and favourites are stored only on the device.

## Credits

Unofficial app; all content belongs to its owners and the app is not affiliated with any of them: [Reverso](https://www.reverso.net), [Google Translate](https://translate.google.com), [Wikipedia](https://www.wikipedia.org) and [Wikidata](https://www.wikidata.org) (text under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) and [CC0](https://creativecommons.org/publicdomain/zero/1.0/)), [Merriam-Webster](https://www.merriam-webster.com), [Cambridge Dictionary](https://dictionary.cambridge.org), [Material Design 3](https://m3.material.io), [Jetpack Compose](https://developer.android.com/jetpack/compose) and [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) (Apache 2.0).

## Libraries

Jetpack Compose, AndroidX Activity and Lifecycle (Apache 2.0), Kotlin Coroutines (Apache 2.0), [OkHttp](https://github.com/lysine-dev/okhttp) (Apache 2.0), [jsoup](https://jsoup.org) (MIT).

## License

[Licensed under GPL v3](LICENSE)
