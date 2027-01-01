<div align="center">

<a href="https://youtu.be/DCunhI7z3Eo"><img src="docs/media/demo.gif" width="800" alt="People talk in Spanish around a table. The phone listens while they talk, then shows a short summary in English."></a>

# Sobremesa

**Everyone at the table is laughing. Now you know why.**

Put your phone on the table. It listens to a conversation in a language you don't speak and tells you every few seconds, in one or two sentences, what it is about.

[Download for Android](https://github.com/farouk09/sobremesa/releases/latest) · [Watch the film](https://youtu.be/DCunhI7z3Eo) · [Français](README.fr.md) · [Español](README.es.md)

![Version](https://img.shields.io/github/v/release/farouk09/sobremesa?color=17329B&label=version) ![Android 13+](https://img.shields.io/badge/Android-13%2B-17329B) ![Licence](https://img.shields.io/badge/licence-Apache--2.0-17329B)

</div>

## Why

My in-laws are Spanish. At the table they speak Spanish, fast and all at once, and I don't. My wife can't translate everything.

Translation apps give you every word, one after the other. At a table, that means reading subtitles instead of looking at people. I wanted something closer to a friend who leans over and whispers: *"they're going to the beach on Saturday, leaving at ten, and somebody has to bring the cooler."*

*Sobremesa* is the Spanish word for the time you spend talking at the table after the meal.

## What it does

| | |
|---|---|
| **Keeps up with the table** | A summary every 15 seconds at the latest, even if nobody stops talking, and sooner at a pause. It never stops listening while it writes, and it remembers its last summary, so the story goes on. |
| **Sums up, doesn't translate** | One or two sentences: the point, the dates, the prices, the punchline. "Pass the salt" is left out. |
| **Or translates live** | Switch to *Live* and read every sentence with its translation, while they are still talking. |
| **Tells you when they talk to you** | Give the app your first name. When somebody says it to you, the summary comes faster and turns yellow. |
| **Whispers** | With earphones in, it reads the summaries to you. |
| **Teaches you what they said** | The notebook fills itself with a few sentences heard at the table that you could say yourself. First you understand them, then you find the missing words, then you say them aloud, just before you would forget. |
| **Remembers every dinner** | Each one has its date and a title, so you can read it again. They stay on your phone, and you can delete them. |
| **Spares the phone** | No model on the phone: nothing to download. Speech and summaries are computed on the Internet, with two free keys of your own. |

It understands and writes **Spanish, English, French, German, Italian, Portuguese and Dutch**, in any combination. Learning Spanish from French also gets you a dictionary and conjugations for every word; [other pairs are welcome](CONTRIBUTING.md). The app itself is in English, Spanish and French. An experimental setting puts a letter in front of each voice in *Live*.

## Get it

You need Android 13, an Internet connection, and two free keys. Count about 115 MB for an hour of listening.

1. On Samsung, *Auto Blocker* may stop apps from outside the store: switch it off in *Settings > Security and privacy*, install, switch it back on.
2. Download `sobremesa.apk` from the [latest release](https://github.com/farouk09/sobremesa/releases/latest) and open it.
3. Create a key on [AssemblyAI](https://www.assemblyai.com), which recognises the speech, and one on [Cloudflare](https://dash.cloudflare.com) (*Workers AI > Use REST API*), which writes the summaries. Paste them in the app and tap *Try my keys*.
4. Put the phone in the middle of the table and tap the plate.

To get new versions without coming back here, add `https://github.com/farouk09/sobremesa` to [Obtainium](https://github.com/ImranR98/Obtainium).

| Phone tried | First words of a summary | Whole summary |
|---|---|---|
| Galaxy S23 Ultra, on Wi-Fi in Spain | 0.2 to 0.9 seconds | 0.5 to 2.2 seconds |

Measured from the moment the text leaves, on a recorded Spanish dinner, with Cloudflare's free quota.

Tried another one? [Tell us how it went](https://github.com/farouk09/sobremesa/issues/new), it is the most useful thing you can do.

## How it works

- **Hearing:** [`OnlineEar.kt`](app/src/main/java/app/sobremesa/OnlineEar.kt) sends the sound to [AssemblyAI](https://www.assemblyai.com/docs/streaming) without a break and receives the text while people talk. After a cut it connects again and sends what it kept.
- **Choosing the moment:** [`Flow.kt`](app/src/main/java/app/sobremesa/Flow.kt) cuts at a pause, at the end of a sentence, or after 15 seconds.
- **Summing up and translating:** [`OnlineBrain.kt`](app/src/main/java/app/sobremesa/OnlineBrain.kt) asks Gemma 4 26B on [Cloudflare Workers AI](https://developers.cloudflare.com/workers-ai/), and shows the answer while it is being written. If you also give a Groq or Gemini key, they take over when Cloudflare does not answer or its free quota is used up. Adding another service is adding a line.

Until version 1.2 everything ran on the phone. It worked, but it heated the phone and was slower: that code is still in the [v1.2 tag](https://github.com/farouk09/sobremesa/tree/v1.2).

## What it can't do

- **A loud restaurant beats it.** With strong background noise, or far from the people, it misses words and guesses others.
- **It can mix up who did what.** When several people talk at the same time, one microphone hears a mix, and words get lost. Check anything that matters: a price, a time, a promise.
- **Nothing works without the Internet.**
- **The free quota has an end.** At the normal pace, Cloudflare's lasts a long meal; live mode uses it faster.

**Be a good guest:** tell people the phone is listening. In many countries you must, and it is a nicer dinner. [What the app keeps and sends](docs/privacy.md).

## Build it

```bash
./gradlew assembleDebug
```

JDK 17 or later. [CONTRIBUTING.md](CONTRIBUTING.md) has good first issues, such as adding a language or a dictionary.

## Licence

The code is [Apache-2.0](LICENSE). The dictionary comes from [Wiktionary](https://kaikki.org) and [UniMorph](https://github.com/unimorph/spa), and word frequencies from [FrequencyWords](https://github.com/hermitdave/FrequencyWords): CC BY-SA. The typeface is [Bricolage Grotesque](https://github.com/ateliertriay/bricolage), under the [Open Font License](app/src/main/assets/OFL-bricolage.txt).
