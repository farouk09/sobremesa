# Installer Sobremesa sur le Galaxy S23 Ultra

1. **Télécharge l'APK sur le téléphone.** Le dépôt est privé : ouvre https://github.com/farouk09/sobremesa/releases/latest dans Chrome, connecte-toi à GitHub (compte `farouk09`), puis touche `sobremesa.apk`.
2. **Ouvre le fichier.** Android demande si Chrome peut installer des applications : touche *Paramètres*, active l'autorisation pour Chrome, puis reviens en arrière et touche *Installer*.
3. **Si l'installation est bloquée**, désactive un instant *Paramètres > Sécurité et confidentialité > Bloqueur automatique*, installe, puis réactive-le. Ce réglage protège le téléphone contre les applications venues d'ailleurs : ne le laisse pas coupé.
4. **Ouvre Sobremesa en Wi-Fi** et touche *Télécharger 3,2 Go*. C'est à faire une seule fois, et il faut environ 5 Go libres. Si ça coupe, touche de nouveau : le téléchargement reprend.
5. **Touche *Écouter*** et autorise le micro. Le premier démarrage peut prendre une minute.

## À table

- Pose le téléphone au milieu de la table, écran vers le haut, loin des enceintes et de la télé. Baisse la musique.
- Pour entendre les résumés, mets tes écouteurs et touche *Voix coupée* pour l'activer. Le micro utilisé reste celui du téléphone, pas celui des écouteurs.
- L'application attend une pause avant de résumer. *Résumer là* force un résumé tout de suite.
- Touche un résumé pour voir l'espagnol d'origine.
- Préviens tout le monde que le téléphone écoute. Le son n'est ni enregistré ni envoyé.

## Réglages utiles

| Problème | Réglage |
|---|---|
| Il coupe les histoires | Augmente *Silence avant de résumer* |
| Il parle trop | *Très court* |
| Il se trompe de sens | Moteur *Précis* (3,5 Go de plus) ou *Internet* |
| Tu veux savoir d'où vient une erreur | *Montrer l'espagnol et les temps* |

## Moteur Internet (facultatif)

Crée une clé sur https://aistudio.google.com/apikey, puis colle-la dans *Réglages > Internet (clé Gemini)*. Seul le texte espagnol part chez Google, jamais le son. L'offre gratuite a une limite quotidienne.
