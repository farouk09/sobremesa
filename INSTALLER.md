# Installer Sobremesa (exemple : Galaxy S23 Ultra)

1. **Télécharge l'APK sur le téléphone.** Ouvre https://github.com/farouk09/sobremesa/releases/latest dans Chrome et touche `sobremesa.apk`. Si la page est introuvable, le dépôt est encore privé : connecte-toi d'abord à GitHub.
2. **Ouvre le fichier.** Android demande si Chrome peut installer des applications : touche *Paramètres*, active l'autorisation pour Chrome, puis reviens en arrière et touche *Installer*.
3. **Si l'installation est bloquée**, désactive un instant *Paramètres > Sécurité et confidentialité > Bloqueur automatique*, installe, puis réactive-le. Ce réglage protège le téléphone contre les applications venues d'ailleurs : ne le laisse pas coupé.
4. **Ouvre Sobremesa en Wi-Fi**, écris ton prénom et touche *Télécharger 3,2 Go*. C'est à faire une seule fois, et il faut environ 5 Go libres. Si ça coupe, touche de nouveau : le téléchargement reprend.
5. **Touche l'assiette *Écouter*** et autorise le micro. La première fois, le démarrage peut prendre une minute.

## Les langues

Au-dessus de l'assiette, choisis la langue qu'*ils parlent* et celle que *tu lis* : espagnol, français, anglais, allemand, italien, portugais ou néerlandais. Règle-les avant de toucher l'assiette.

Les textes de l'application existent en français, en anglais et en espagnol : *Réglages > Langue de l'application*. Par défaut, elle suit la langue du téléphone.

## À table

- Pose le téléphone au milieu de la table, loin des enceintes et de la télé. Plus il y a de bruit, plus il se trompe.
- L'assiette se remplit pendant qu'ils parlent. Elle attend une pause, puis sert le résumé.
- *Résumer là* force un résumé tout de suite.
- Pour entendre les résumés, mets tes écouteurs et touche *Voix coupée* pour l'activer. Sans écouteurs, la voix reste muette. Le micro utilisé reste celui du téléphone.
- Quand on dit ton prénom, le résumé arrive plus vite et s'affiche sur fond jaune.
- **Garde l'écran allumé** (l'application s'en charge) et le téléphone branché si le repas est long. Écran éteint, elle écoute toujours, mais les résumés mettent deux à trois fois plus de temps.
- Préviens tout le monde que le téléphone écoute. Le son n'est ni enregistré ni envoyé.
- Un résumé peut se tromper, surtout sur qui a fait quoi. Pour une date, un prix ou un rendez-vous important, vérifie.

## Résumé ou Direct

En haut de l'écran, tu choisis, même pendant l'écoute :

- ***Résumé*** attend une pause et te dit l'essentiel.
- ***Direct*** affiche ce qu'ils disent au fur et à mesure, puis la traduction de chaque phrase dès qu'elle est finie. Avec *Voix activée* et des écouteurs, tu l'entends. Touche une phrase pour voir ses mots.

*Direct* donne beaucoup plus à lire, et le téléphone travaille sans arrêt : branche-le si le repas est long.

## Apprendre avec ce qu'ils disent

- En mode *Résumé*, active *J'apprends* : deux ou trois mots utiles apparaissent sous chaque résumé, avec leur sens. Touche *Garder* pour ceux qui te plaisent.
- Touche un résumé pour voir toutes leurs phrases. *Traduire les phrases* donne la traduction de chacune ; *Écouter* la prononce (avec des écouteurs si l'application écoute encore).
- Touche n'importe quel mot espagnol pour voir son sens et, si c'est un verbe, sa conjugaison.
- *Carnet* te fait réviser ce que tu as gardé : le lendemain, puis 3, 7, 16, 35 et 90 jours plus tard.

Les mots et les conjugaisons viennent d'un vrai dictionnaire, seulement de l'espagnol vers le français. Les phrases sont traduites par une IA et peuvent contenir des erreurs. Le téléphone garde ton carnet et la liste des mots déjà montrés, jamais les conversations.

## Réglages utiles

| Problème | Réglage |
|---|---|
| Les résumés arrivent trop tard | *Rythme des résumés* : *Rapide* |
| Il coupe les histoires | *Rythme des résumés* : *Patient* |
| Il parle trop | *Très court* |
| Il se trompe de sens | Moteur *Internet*, ou *Précis* sur un téléphone de 12 Go de mémoire |
| Tu veux savoir d'où vient une erreur | *Montrer l'original et les temps* |

## Moteur Internet

Plus rapide, plus juste, et le téléphone ne chauffe pas : tout se calcule ailleurs. En échange, **le son et le texte partent sur Internet**. Dis-le aux autres. Compte environ 115 Mo par heure d'écoute.

Il faut deux clés, à coller dans *Réglages > Moteur de résumé > Internet* :

1. **Reconnaître la parole : AssemblyAI.** Crée un compte sur https://www.assemblyai.com et copie ta clé. Les 50 $ offerts couvrent environ 140 heures. Avec un compte gratuit, AssemblyAI peut utiliser le son pour entraîner ses modèles ; seul un compte payant permet de le refuser.
2. **Écrire les résumés : Cloudflare.** Crée un compte sur https://dash.cloudflare.com, ouvre *Workers AI > Use REST API*, crée le jeton proposé, puis copie le jeton et l'*Account ID*. Le quota gratuit de chaque jour couvre un long repas.

Tu peux ajouter une clé Groq ou Gemini : elle prend le relais si Cloudflare ne répond pas ou si son quota est épuisé. Le bouton *Essayer mes clés* dit si tout marche, et en combien de temps.
