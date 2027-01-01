# Installer Sobremesa (exemple : Galaxy S23 Ultra)

1. **Télécharge l'APK sur le téléphone.** Ouvre https://github.com/farouk09/sobremesa/releases/latest dans Chrome et touche `sobremesa.apk`. Si la page est introuvable, le dépôt est encore privé : connecte-toi d'abord à GitHub.
2. **Ouvre le fichier.** Android demande si Chrome peut installer des applications : touche *Paramètres*, active l'autorisation pour Chrome, puis reviens en arrière et touche *Installer*.
3. **Si l'installation est bloquée**, désactive un instant *Paramètres > Sécurité et confidentialité > Bloqueur automatique*, installe, puis réactive-le. Ce réglage protège le téléphone contre les applications venues d'ailleurs : ne le laisse pas coupé.
4. **Crée tes deux clés gratuites** (voir ci-dessous), colle-les dans l'application et touche *Essayer mes clés*.
5. **Touche l'assiette *Écouter*** et autorise le micro.

## Les deux clés

Tout se calcule sur Internet : le téléphone ne chauffe pas et il n'y a rien à télécharger. En échange, **le son et le texte partent sur Internet**. Dis-le aux autres. Compte environ 115 Mo par heure d'écoute.

1. **Reconnaître la parole : AssemblyAI.** Crée un compte sur https://www.assemblyai.com et copie ta clé. Les 50 $ offerts couvrent environ 140 heures. Avec un compte gratuit, AssemblyAI peut utiliser le son pour entraîner ses modèles ; seul un compte payant permet de le refuser.
2. **Écrire les résumés : Cloudflare.** Crée un compte sur https://dash.cloudflare.com, ouvre *Workers AI > Use REST API*, crée le jeton proposé, puis copie le jeton et l'*Account ID*. Le quota gratuit de chaque jour couvre un long repas.

Tu peux ajouter une clé Groq ou Gemini : elle prend le relais si Cloudflare ne répond pas ou si son quota est épuisé. Le bouton *Essayer mes clés* dit si tout marche, et en combien de temps.

## Les langues

Au-dessus de l'assiette, choisis la langue qu'*ils parlent* et celle que *tu lis* : espagnol, français, anglais, allemand, italien, portugais ou néerlandais. Règle-les avant de toucher l'assiette.

Les textes de l'application existent en français, en anglais et en espagnol : *Réglages > Langue de l'application*. Par défaut, elle suit la langue du téléphone.

## À table

- Pose le téléphone au milieu de la table, loin des enceintes et de la télé. Plus il y a de bruit, plus il se trompe.
- L'assiette se remplit pendant qu'ils parlent. Le résumé arrive à la première pause, ou après 15 secondes si personne ne s'arrête, et elle continue d'écouter.
- *Résumer là* force un résumé tout de suite.
- Pour entendre les résumés, mets tes écouteurs et touche *Voix coupée* pour l'activer. Sans écouteurs, la voix reste muette. Le micro utilisé reste celui du téléphone.
- Quand quelqu'un te parle en disant ton prénom, le résumé arrive plus vite et s'affiche sur fond jaune. Si on te parle sans le dire, l'application ne peut pas le savoir.
- L'application garde l'écran allumé. Écran éteint, elle écoute toujours.
- Préviens tout le monde que le téléphone écoute. Le son n'est pas enregistré dans le téléphone, mais il part chez AssemblyAI.
- Un résumé peut se tromper, surtout sur qui a fait quoi. Pour une date, un prix ou un rendez-vous important, vérifie.

## Résumé ou Direct

En haut de l'écran, tu choisis, même pendant l'écoute :

- ***Résumé*** te dit l'essentiel.
- ***Direct*** affiche ce qu'ils disent au fur et à mesure, puis la traduction de chaque phrase dès qu'elle est finie. Avec *Voix activée* et des écouteurs, tu l'entends. Touche une phrase pour voir ses mots.

À l'essai : avec le réglage *Distinguer les voix*, *Direct* met une lettre (A, B, C) devant chaque voix, et « ? » quand il ne la reconnaît pas. Il se trompe souvent quand les gens parlent en même temps, et consomme un tiers de crédit AssemblyAI en plus.

*Direct* donne beaucoup plus à lire, et consomme plus vite le quota gratuit.

## Tes dîners

- Après quatre heures sans rien entendre, l'application ouvre toute seule un nouveau dîner. Pour le faire tout de suite, touche *Nouveau dîner*.
- *Mes dîners* les garde tous, avec la date, l'heure et un titre. Tu peux les relire, continuer l'un d'eux ou l'effacer.

Ils restent sur ton téléphone, avec le texte de ce qui a été dit. Le son n'est jamais enregistré sur le téléphone.

## Apprendre ce qu'ils ont dit

- Le *Carnet* se remplit tout seul : jusqu'à 8 phrases par dîner, choisies parce que tu pourras les redire. Les mots à retenir sont en jaune. Touche une phrase pour savoir quand on la dit, l'écouter ou la retirer.
- *Apprendre* te fait travailler chaque phrase en trois étapes : la comprendre, retrouver les mots qui manquent, puis la dire à voix haute. Elle revient le lendemain, puis 3, 7, 16, 35 et 90 jours plus tard.
- Touche un résumé pour voir toutes leurs phrases, les traduire, et garder toi-même celles que tu veux.
- En espagnol, touche un mot pour voir son sens et, si c'est un verbe, sa conjugaison.

Les mots et les conjugaisons viennent d'un vrai dictionnaire, seulement de l'espagnol vers le français. Les phrases sont choisies et traduites par une IA et peuvent contenir des erreurs.

## Réglages utiles

| Problème | Réglage |
|---|---|
| Les résumés arrivent trop tard | *Rythme des résumés* : *Rapide* |
| Ils sont trop nombreux | *Rythme des résumés* : *Patient* |
| Il parle trop | *Très court* |
| Il rate les voix lointaines | Pose le téléphone au milieu de la table |
| Plusieurs personnes parlent en même temps | Rapproche le téléphone de celle que tu veux suivre |
| Tu veux savoir d'où vient une erreur | *Montrer l'original et les temps* |
