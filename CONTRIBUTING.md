# Contributing

Thank you. The most useful contributions, easiest first:

1. **Try it on your phone** and open an issue with the model, its memory, and how long a summary takes (Settings, "Show the original and the timings").
2. **Report a wrong summary.** Give the original text and the summary, with the names changed. Never send a recording of people who did not agree to it.
3. **Improve the examples of a language** in [`Langs.kt`](app/src/main/java/app/sobremesa/Langs.kt). They decide the quality of the summaries more than the instructions do. Native speakers wanted.
4. **Add a language.** Parakeet hears 25 European languages. Write the six example conversations and their summaries, then check that the small model follows them. Polish was left out because it invented details.
5. **Add a dictionary** for another pair. [`tools/build_dico.py`](tools/build_dico.py) builds the Spanish-French one from Wiktionary and UniMorph. Spanish-English would help the most people.

## Working on the code

```bash
scripts/fetch-libs.sh      # sherpa-onnx, with a checksum
./gradlew testDebugUnitTest assembleDebug
```

You can replay a recording instead of using the microphone, in a debug build (16 kHz, mono, 16-bit WAV):

```bash
adb push dinner.wav /data/local/tmp/ && adb shell run-as app.sobremesa cp /data/local/tmp/dinner.wav files/
adb shell am start -n app.sobremesa/.MainActivity --es do listen --es wav /data/data/app.sobremesa/files/dinner.wav
adb logcat -s Sobremesa
```

The emulator cannot run Gemma. Add `--es fake 1` to replace it with a stand-in that answers after 1.2 seconds, and `--es direct on` for live mode.

## Rules of the house

- The engines of the phone work offline. Nothing leaves the phone unless the user chose the Internet engine.
- Conversations are never written to disk.
- What the app teaches comes from a dictionary, not from a model.
- Every text of the interface goes through `t("français", "English", "español")`.
