# Sobremesa

Application Android qui écoute une conversation en espagnol et la résume en français, à l'écrit ou dans les écouteurs. Elle attend que les gens aient fini avant de résumer.

Installation : [INSTALLER.md](INSTALLER.md).

## Fonctionnement

```
micro du téléphone → détection de voix (Silero) → espagnol écrit (Parakeet Ultra, sur le téléphone)
                   → SummaryGate : est-ce le moment ? → résumé français (Gemma 4 E2B, E4B ou Gemini) → écran + voix
```

- `SummaryGate.kt` décide quand résumer : une pause après assez de mots, un long silence, ou un plafond si personne ne s'arrête.
- `Brain.kt` fait tourner Gemma dans un processus à part : s'il plante ou se fige, l'écoute continue et il redémarre.
- `Prompt.kt` contient la consigne. Le modèle peut répondre `RIEN` (banalités) ou `ATTENDRE` (histoire en cours).
- `Models.kt` télécharge les modèles depuis Hugging Face, à une version figée et avec contrôle d'empreinte.

## Compiler et publier

GitHub Actions compile chaque envoi. Une étiquette `v1.2` publie l'APK dans les *Releases*.

L'APK est signé avec la clé rangée dans `~/.android-signing/sobremesa` et dans les secrets du dépôt. Sans elle, une mise à jour ne s'installe pas par-dessus l'ancienne version.

## Modèles d'écoute comparés

Taux d'erreur par mot sur 60 phrases FLEURS en espagnol (voix réelles, texte lu). Le bruit est simulé : quatre voix en fond et de l'écho.

| Modèle | Propre | Bruit modéré (10 dB) | Bruit fort (3 dB) |
|---|---|---|---|
| **Parakeet Ultra 0.6b** | **3,2 %** | **11,2 %** | **47,2 %** |
| Parakeet v3 0.6b | 3,3 % | 14,8 % | 54,6 % |
| Canary 180m | 5,3 % | 21,9 % | 66,4 % |
| Fast Conformer es | 4,7 % | 28,1 % | 68,2 % |
| Nemotron 3.5 streaming | 4,9 % | 37,4 % | 83,5 % |
| Moonshine base es | 4,4 % | 47,1 % | 148,4 % |
| Parakeet Redux | 4,5 % | 64,6 % | 96,3 % |
