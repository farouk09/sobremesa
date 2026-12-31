# Which model hears best at a table?

Word error rate on 60 Spanish sentences of [FLEURS](https://huggingface.co/datasets/google/fleurs) (real voices, read text). The noise is simulated: four other voices and some echo. Lower is better.

| Model | Clean | Moderate noise (10 dB) | Strong noise (3 dB) |
|---|---|---|---|
| **Parakeet Ultra 0.6b** | **3.2 %** | **11.2 %** | **47.2 %** |
| Parakeet v3 0.6b | 3.3 % | 14.8 % | 54.6 % |
| Canary 180m | 5.3 % | 21.9 % | 66.4 % |
| Fast Conformer es | 4.7 % | 28.1 % | 68.2 % |
| Nemotron 3.5 streaming | 4.9 % | 37.4 % | 83.5 % |
| Moonshine base es | 4.4 % | 47.1 % | 148.4 % |
| Parakeet Redux | 4.5 % | 64.6 % | 96.3 % |

All models are the int8 versions that run in sherpa-onnx. A rate above 100 % means that the model added words nobody said.

## Parakeet Ultra in other languages

Clean speech, 22 to 30 FLEURS sentences each, so take these as an order of magnitude.

| Spanish | French | German | Italian | English | Portuguese | Polish | Dutch |
|---|---|---|---|---|---|---|---|
| 3.2 % | 3.6 % | 3.5 % | 3.8 % | 3.9 % | 4.7 % | 6.9 % | 7.6 % |

## One model or two for live translation?

Gemma 4 E2B can also listen by itself, and translate the sound directly. On one synthetic Spanish dinner of 105 seconds, given the prompt from Google's documentation, it misheard far more than Parakeet did and repeated itself without end on one passage. So the live mode keeps two models: Parakeet hears, Gemma translates the text. This is one recording, not a benchmark.

## Limits

People reading aloud are easier to understand than people laughing with their mouths full. A real dinner will be worse than these numbers.
