<h1 align="center">Context Translator</h1>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="130">
</p>

## Overview

Context Translator is a small Android app that shows how words and phrases are really used. Type a word or a short expression (up to 2 words), pick two languages, and get translations together with real example sentences, expressions, synonyms, antonyms, images and pronunciation.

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

**Looking things up**
- 22 languages
- Translations in context, underlined in a color by part of speech (noun, verb, adjective, adverb) with tap-to-filter chips
- Real example sentences with the searched word highlighted, and common expressions and idioms
- Synonyms and antonyms for 13 languages
- Images for words that have them
- A **Translation** tab (in the middle of the bottom bar): type a word, a phrase or a text of up to 5000 characters and get its translation from Google Translate, in about 250 languages. The source can be **Detect language**, and for words Google's **more translations** are listed by part of speech
- A **Wikipedia** tab : search for an article in one language, pick the one you meant, and get its title in any other Wikipedia language (about 340)

**Pronunciation**
- Online: Reverso's own voices, including separate American (US) and British (UK) English buttons
- Local: your phone's built-in text-to-speech, which also works offline
- Audio is cached on the device, and if the online voice fails the app falls back to the phone's voice

**Fast to use**
- Automatic translation: results appear when you stop typing, without pressing Search. It can be switched off, and its delay set from 200 to 2500 ms, in Settings
- Select text in any app and choose **Context** in the selection menu: a small popup shows the translations
- Or choose **Translation**: a small popup translates the selected text with Google Translate (the language is detected, unless you chose one in the tab) and lists more translations of a word
- Or choose **Wikipedia**: pick the matching Wikipedia article and see its title in the other language, with the first sentences of both articles and an icon to open each in the browser. Wikidata matches are listed below the Wikipedia ones. Both entries can be switched off in Settings
- A **Quick Settings tile** ("Translate"): add it from the tile editor and a popup opens with a text box. It has the same Context / Translation / Wikipedia switch as the app.
- A persistent **notification** (Settings, off by default) opens the same popup when pressed, and comes back if you dismiss it. The notification permission is asked only when you switch it on
- **Save last open state** (Settings, off by default): the app and the Quick Settings popup reopen on the tab you used last (Context, Translation, Wikipedia or, in the app only, Images). When off, you choose which tab they always open on (Context by default; the popup has no Images tab and opens on Context if you choose it). The same list in Settings has a handle on each tab: drag it to reorder the bottom bar and the popup's switch.
- Long press a word, transcription, translation, synonym, example or expression to copy it
- Search history stored only on your device, with remove-one and **Clear all**. Each saved search keeps its result, so opening it from the history needs no internet.
- **Favourites**: tap the heart on a result to save it with all its data. Favourites (menu, above About) open without internet and stay when the history is cleared
- History and favourites hold all kinds of searches (Context, Translation and Wikipedia), with three chips at the top to filter them

**Your layout and look**
- Sections (Transcription, Translation, Synonyms, Antonyms, Images, Examples, Expressions) can be pressed, held and dragged to a new position, and collapsed or expanded; the order and your choices are remembered
- Themes: System default, Light, Dark and Black (pure black for OLED screens)
- **Layout size** (Settings): automatic by default, or a size from 70% to 150%
- **App language** (Settings, first entry): follows your system language by default, or choose English, Arabic, German, Spanish, French, Portuguese or Russian
- Color palettes, plus Material You dynamic colors from your wallpaper on Android 12 and newer

## Things to know

- **Unofficial and fragile.** The app reads public Reverso pages and APIs. If Reverso changes its website, parts of the app can stop working until it is updated. Reverso has no public API for this.
- **Your searches reach Reverso.** The words you look up, and the text you play with online pronunciation, are sent to Reverso's servers. This is how it works. The online voice setting can be turned off in Settings to use only your phone's voice.
- **Transcriptions are optional.** In Settings you can choose Reverso, Merriam-Webster and Cambridge, any combination or none; only the chosen ones are loaded. Reverso's transcription is shown for every language where its page has one; Merriam-Webster and Cambridge are only asked when English is the source language.
- **For English words, the word is also sent to merriam-webster.com and dictionary.cambridge.org** to show their transcriptions (nothing else is taken from those sites; the app is not affiliated with Merriam-Webster or Cambridge University Press & Assessment)
- **Wikipedia tab.** The words you type are sent to the chosen language's wikipedia.org, and the article you pick is looked up on wikidata.org. The list of Wikipedia languages is downloaded from wikipedia.org the first time you open the tab. The app is not affiliated with Wikipedia or the Wikimedia Foundation.
- **Translation tab and popup.** The text you type is sent to translate.google.com (its basic mobile page), and for the detected language, the more translations and the transcriptions also to translate.googleapis.com (long texts get their translation from there too). In the **Images** tab the photo you pick is handed to Google Translate's own image-translation page (translate.google.com, loaded in a hidden WebView) exactly as on the website, and the translated picture and its text are read back; the app does no text recognition itself. The speaker buttons play Google's voice, so the text (200 characters at a time) is also requested from translate.google.com. Up to 5000 characters; short texts travel in the page address, long ones are sent by POST. Google may show its consent page or an "unusual traffic" check first; the app then shows a **Verify in browser** button, the same as for Reverso. The app is not affiliated with Google.
- **Internet required for new searches.** History items open from their saved result, but there is no general offline dictionary yet (images and online voices still need internet). The phone's text-to-speech works offline.
- **Words and short expressions only.** Reverso Context looks up at most 2 words at a time; for longer text the app shows a short message instead of searching. Online pronunciation reads about the first 180 characters, like the website. Not every language pair exists on Reverso, and some combinations return nothing.
- **Voices.** Catalan, Danish, Thai and Vietnamese have no online voice, so the phone's voice is used. For the phone's voice, the language's voice data must be installed in Android's text-to-speech settings.
- **Blocked requests.** If Reverso refuses a normal request, the app retries through a hidden web view. It can still fail if a captcha is required.
- **Storage.** Language choice, settings, section layout, history and favourites are stored on the device. History keeps the last 300 searches (or nothing, if you turn it off in Settings), and the saved result of a search is deleted together with its history item. Favourites have no limit and keep their own saved result until you remove the heart.

## Credits

Context Translator is an unofficial app and shows content from these sources. All of it belongs to the respective owners, and the app is not affiliated with, endorsed by or sponsored by any of them.

- **[Reverso](https://www.reverso.net)** (Reverso Context) for the translations, examples, expressions, synonyms, antonyms, images, transcriptions and online voices. *Reverso* and *Reverso Context* are products of Reverso Technologies Inc.
- **[Wikipedia](https://www.wikipedia.org)** and **[Wikidata](https://www.wikidata.org)** (Wikimedia Foundation) for the article search, article titles, short descriptions and language list in the Wikipedia tab. Wikipedia text is available under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) and Wikidata under [CC0](https://creativecommons.org/publicdomain/zero/1.0/).
- **[Google Translate](https://translate.google.com)** for the translations in the Translation tab. Content belongs to Google LLC. *Google* and *Google Translate* are trademarks of Google LLC.
- **[Merriam-Webster](https://www.merriam-webster.com)** for the transcriptions of English words. Content belongs to Merriam-Webster, Incorporated.
- **[Cambridge Dictionary](https://dictionary.cambridge.org)** for the IPA transcriptions of English words. Content belongs to Cambridge University Press & Assessment.
- **[Material Design 3](https://m3.material.io)** and **[Jetpack Compose](https://developer.android.com/jetpack/compose)** for the design system and UI toolkit.
- **[Material Color Utilities](https://github.com/material-foundation/material-color-utilities)** by Google for the color algorithm behind the palettes (Kotlin version, Apache 2.0).
- The open source libraries listed below.

## Libraries

| Library | Used for | License |
|---|---|---|
| [Jetpack Compose](https://developer.android.com/jetpack/compose) (UI, Foundation, Material 3, Material icons core) | User interface | Apache 2.0 |
| [AndroidX Activity Compose](https://developer.android.com/jetpack/androidx/releases/activity) | Activity integration, edge-to-edge, back handling | Apache 2.0 |
| [AndroidX Lifecycle ViewModel Compose](https://developer.android.com/jetpack/androidx/releases/lifecycle) | State holders | Apache 2.0 |
| [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Background work | Apache 2.0 |
| [OkHttp](https://github.com/lysine-dev/okhttp) | Network requests, audio and image downloads | Apache 2.0 |
| [jsoup](https://jsoup.org) | Parsing the result pages (Reverso, Google Translate) | MIT |
| [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) (Kotlin version, in `app/src/main/kotlin/`) | Color palettes | Apache 2.0 |

## License

[Licensed under GPL v3](LICENSE)