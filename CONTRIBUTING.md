# Contributing

Thank you. The most useful contributions, easiest first:

1. **Try it on your phone** and open an issue with the model and how long a summary takes (Settings, "Show the original and the timings").
2. **Report a wrong summary.** Give the original text and the summary, with the names changed. Never send a recording of people who did not agree to it.
3. **Improve the examples of a language** in [`Langs.kt`](app/src/main/java/app/sobremesa/Langs.kt). They decide the quality of the summaries more than the instructions do. Native speakers wanted.
4. **Add a language.** AssemblyAI lists the ones it hears. Write the six example conversations and their summaries, then check that the summaries stay true.
5. **Add a dictionary** for another pair. [`tools/build_dico.py`](tools/build_dico.py) builds the Spanish-French one from Wiktionary and UniMorph. Spanish-English would help the most people.

## Working on the code

```bash
./gradlew testDebugUnitTest assembleDebug
```

You can replay a recording instead of using the microphone, in a debug build (16 kHz, mono, 16-bit WAV):

```bash
adb push dinner.wav /data/local/tmp/ && adb shell run-as app.sobremesa cp /data/local/tmp/dinner.wav files/
adb shell am start -n app.sobremesa/.MainActivity --es do listen --es wav /data/data/app.sobremesa/files/dinner.wav
adb logcat -s Sobremesa
```

Add `--es direct on` for live mode. `--es earUrl ws://…` and `--es hostUrl http://…` replace the services with a server on your computer.

## Rules of the house

- No model on the phone: it must stay cool and light.
- A key never appears in a log, an error or a web address.
- Sound is never written to disk. What was said is kept only in the dinners and the notebook, on the phone, and the user can delete it.
- The meaning and the conjugation of a word come from a dictionary, not from a model. The sentences of the notebook are chosen and translated by a model, and the app says so.
- Every text of the interface goes through `t("français", "English", "español")`.
