<div align="center">

<a href="docs/media/sobremesa.mp4"><img src="docs/media/demo.gif" width="800" alt="People talk in Spanish around a table. The phone waits until they finish, then shows a short summary in English."></a>

# Sobremesa

**Everyone at the table is laughing. Now you know why.**

Put your phone on the table. It listens to a conversation in a language you don't speak, lets people finish their story, then tells you in one or two sentences what it was about. No cloud, no account, no subscription.

[Download for Android](https://github.com/farouk09/sobremesa/releases/latest) · [Watch the film](docs/media/sobremesa.mp4) · [Français](README.fr.md) · [Español](README.es.md)

![Version](https://img.shields.io/github/v/release/farouk09/sobremesa?color=17329B&label=version) ![Android 13+](https://img.shields.io/badge/Android-13%2B-17329B) ![Licence](https://img.shields.io/badge/licence-Apache--2.0-17329B)

</div>

## Why

My in-laws are Spanish. At the table they speak Spanish, fast and all at once, and I don't. My wife can't translate everything.

Translation apps give you every word, one after the other. At a table, that means reading subtitles instead of looking at people. I wanted something closer to a friend who leans over and whispers: *"they're going to the beach on Saturday, leaving at ten, and somebody has to bring the cooler."*

*Sobremesa* is the Spanish word for the time you spend talking at the table after the meal.

## What it does

| | |
|---|---|
| **Waits for the end of the story** | It sums up at a real pause, not in the middle of a sentence. You choose how patient it is: fast, balanced or patient. |
| **Sums up, doesn't translate** | One or two sentences: the point, the dates, the prices, the punchline. "Pass the salt" is left out. |
| **Or translates live** | Switch to *Live* and read every sentence with its translation, while they are still talking. New, and less tested than the summaries. |
| **Tells you when it's about you** | Say your first name once in the app. When they talk to you, the summary comes faster and turns yellow. |
| **Whispers** | With earphones in, it reads the summaries to you. |
| **Teaches you** | Tap a summary to see every sentence with its translation, hear it, and keep it in a notebook that asks you again just before you forget. |
| **Two ways to run** | On the phone: offline, free, nothing leaves the device. Or on the Internet with your own free keys: faster, more accurate, and the phone stays cool, but the sound and the text go to the services you choose. |

It understands and writes **Spanish, English, French, German, Italian, Portuguese and Dutch**, in any combination. Learning Spanish from French also gets you a dictionary and conjugations for every word; [other pairs are welcome](CONTRIBUTING.md). The app itself is in English, Spanish and French.

<div align="center"><img src="docs/media/screens.png" width="900" alt="Three screens: the summaries, the sentences with their translation, the notebook"></div>

## Get it

You need Android 13, about **8 GB of memory** and 5 GB of free space.

1. On Samsung, *Auto Blocker* may stop apps from outside the store: switch it off in *Settings > Security and privacy*, install, switch it back on.
2. Download `sobremesa.apk` from the [latest release](https://github.com/farouk09/sobremesa/releases/latest) and open it.
3. In the app, download the models once, on Wi-Fi: 3.2 GB.
4. Put the phone in the middle of the table and tap the plate.

| Phone tried | Memory | Summary after a pause | Live, once a sentence is recognised |
|---|---|---|---|
| Galaxy S23 Ultra (Android 17) | 8 GB | 2 to 5 seconds | first words after 1.5 seconds, the rest within 4 |

Tried another one? [Tell us how it went](https://github.com/farouk09/sobremesa/issues/new), it is the most useful thing you can do.

## How it works

<img src="docs/media/how-it-works.png" alt="They talk; the phone hears with Parakeet, waits for a pause, sums up with Gemma 4; you read or hear the summary">

- **Hearing:** [Parakeet Ultra](https://huggingface.co/moondream/parakeet-ultra) by Moondream, based on NVIDIA's Parakeet, through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). It won against six other models on Spanish with people talking in the background: [the numbers](docs/benchmarks.md).
- **Waiting:** [`SummaryGate.kt`](app/src/main/java/app/sobremesa/SummaryGate.kt) decides when a story is over. The model itself can answer "wait, there is more".
- **Live mode:** [`Direct.kt`](app/src/main/java/app/sobremesa/Direct.kt) reads the open sentence again and again. Once a sentence has been read twice the same way and people have moved on, it is translated.
- **Summing up and translating:** [Gemma 4 E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) on the GPU with [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), in its own process: if it crashes, the app keeps listening and starts it again.

## What it can't do

- **A loud restaurant beats it.** With strong background noise, about half the words are wrong. At home, close to the people, it does well.
- **It mixes up who did what.** It hears words, not faces. Check anything that matters: a price, a time, a promise.
- **It is slower with the screen off.** Android gives it fewer processor cores: count two to three times longer.
- **Live mode works the phone harder.** It hears and translates without a break: expect more heat and more battery.

**Be a good guest:** tell people the phone is listening. In many countries you must, and it is a nicer dinner. [What the app keeps and sends](docs/privacy.md).

## Build it

```bash
scripts/fetch-libs.sh && ./gradlew assembleDebug
```

JDK 17 or later. [CONTRIBUTING.md](CONTRIBUTING.md) has good first issues, such as adding a language or a dictionary.

## Licence

The code is [Apache-2.0](LICENSE). [Parakeet Ultra](https://huggingface.co/moondream/parakeet-ultra) (Moondream, from NVIDIA's Parakeet TDT, [int8 version](https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8)) is CC BY 4.0, Gemma 4 is Apache-2.0. The dictionary comes from [Wiktionary](https://kaikki.org) and [UniMorph](https://github.com/unimorph/spa), and word frequencies from [FrequencyWords](https://github.com/hermitdave/FrequencyWords): CC BY-SA.
