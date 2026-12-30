# Route Contée — visite libre

**Aucun itinéraire imposé.** Démarrez une visite où vous vous trouvez, sans
Google Maps ni destination obligatoire. La sélection des récits dépend du GPS,
du cap et de la vitesse, et non d’un parcours de démonstration. La bibliothèque
nationale reste disponible pour écouter ou télécharger des récits.

Les 49 récits originaux et leurs enregistrements restent inclus dans l’APK :
**Explorer → Récits inclus**, à écouter hors ligne, sans itinéraire prédéfini.
Certains textes originaux décrivent un départ ou une arrivée : ils ne sont donc
pas utilisés comme annonces automatiques d’une visite libre.

L’écran Trajet représente les positions effectivement parcourues durant la
visite en cours. Hors visite, il affiche seulement un trajet préparé par
l’utilisateur, si disponible. La préparation ne préremplit aucune ville.

[Installer l’APK signé](https://github.com/Micke955/route-contee/releases/latest).
Le workflow Construire l’APK conserve les tests, Lint et la signature permanente.

## Atlas du voyageur

L’écran Trajet affiche les véritables routes, villes, eaux et zones boisées sur
un fond illustré original. Les symboles de village, château et église sont
génériques : ce ne sont pas des représentations exactes des bâtiments.
La voiture suit le GPS et le trait ambre représente le parcours réellement
effectué ; il ne s’agit pas d’un GPS de guidage routier. Le suivi GPS adapte
progressivement le zoom à la vitesse (vue rapprochée en ville, plus large à
vitesse élevée). Le nord fixe et l'orientation dans le sens
de la marche sont interchangeables grâce à la boussole ; à l'arrêt, le dernier
cap fiable est conservé. Le pincement zoome autour des doigts, le double-tap
rapproche, le glissement permet d'explorer librement. Le recentrage réactive le
suivi et le zoom automatique. Le zoom de rue affiche les noms de voies fournis
par les données cartographiques, sans inventer des détails absents.
La carte ne calcule aucun itinéraire automatique.
En attente du GPS, la carte affiche la dernière position connue, une position
réseau approximative ou, à défaut, une vue générale de la France. Ces repères
de secours sont distincts de la position réelle et ne déclenchent aucun récit.
En cas de perte du signal, la caméra reste sur la dernière carte ; les récits
automatiques attendent une position valide. Les mises à jour GPS restent
demandées même quand la voiture est immobile.

Fond vectoriel OpenFreeMap / OpenMapTiles, données © contributeurs
[OpenStreetMap](https://www.openstreetmap.org/copyright). Les seules requêtes
cartographiques sont celles des tuiles visibles, sans compte ni clé API.
Un cache temporaire de 64 Mo conserve les tuiles consultées : une carte jamais
chargée n’est pas garantie hors connexion. Les récits hors ligne continuent
à fonctionner indépendamment de la carte.

## Mascotte du conteur

La voiture au fond transparent apparaît à côté de la direction à regarder et de
la commande d’écoute des fiches de récits. Le GIF original sert de planche de
poses : un décodage PCM indépendant mesure l’énergie de la voix enregistrée et
la position du lecteur choisit l’ouverture de la bouche. La musique, les pauses
et l’attente ne déclenchent pas les mouvements. La synthèse Android ou un codec
non exploitable utilise une animation approximative pendant la parole.
Aucun accès au microphone, aucune voix modifiée. Le réglage « Mascotte du
conteur » permet de revenir à l’affichage fixe.

## Historique des versions précédentes

Les notes ci-dessous décrivent des versions anciennes. Les mentions du parcours
pilote, de la simulation intégrée et de leur tracé ne décrivent plus le
fonctionnement actuel.

### Route Contée — description initiale

Guide audio automatique pour la voiture. L'application suit votre position, repère les lieux
intéressants devant vous sur Wikipédia (en français) et les raconte à voix haute, avec le côté
et la distance : « Sur votre droite, à environ 3 kilomètres : Senlis. »

## Fonctionnement

- **Arrière-plan** : service au premier plan (localisation + lecture audio), notification avec bouton « Arrêter ». Fonctionne écran éteint.
- **Recherche** : Wikipédia, rayon de 10 km autour d'un point situé 4 km devant la voiture, relancée tous les 2 km. Pagination de l'API gérée, requêtes hors du thread principal, délais de 10 à 15 s, nouvelle tentative après 20 s sans réseau.
- **Filtrage** : gares, échangeurs, aires, écoles, rues, listes, cantons, élections, hôpitaux, etc. sont écartés. La longueur de l'article sert d'indice de notoriété (pas parfait : un petit monument très connu peut avoir un article court).
- **Déclenchement** : environ 75 s avant le lieu, entre 1,2 et 4 km selon la vitesse. Lieux devant la voiture ou à moins de 1,5 km seulement. Un récit à la fois, 15 s minimum entre deux. Les lieux dépassés sont retirés après chaque récit.
- **Son** : synthèse vocale du téléphone en français. La musique baisse pendant le récit puis reprend. Un appel coupe le récit ; s'il y a un appel en cours, le récit est reporté.
- **Historique** : conservé entre les sessions, un lieu n'est jamais raconté deux fois (même si le récit a été interrompu). Chaque lieu ouvre son article Wikipédia. Remise à zéro avec confirmation.
- **Simulation** : Morillon → Sainte-Hermine en lecture continue : les récits s’enchaînent dans l’ordre du parcours, sans vitesse ni durée imposée. Ne touche pas au GPS du téléphone et marche sans autorisation de localisation ni Internet : ses récits sont inclus dans l’application.

## Écrans

Style « Horizon Automobile », en sombre (par défaut) ou « Plein soleil », en portrait et en paysage.

- **Accueil** : le trajet du conteur, « Démarrer la visite » (GPS) et « Écouter sans rouler » (simulation).
- **Trajet** : tracé dessiné sans fond de carte ni réseau, arrêts numérotés, liste des récits.
- **Conduite** : flèche et distance mises à jour en roulant, nom du lieu, avancement, Réécouter / Pause / Passer. Entre deux récits, le prochain lieu et sa distance.
- **Compte à rebours** avant le prochain récit : le plus long du trajet restant (à la vitesse actuelle), du calcul Qwen en cours et de la pause choisie. Masqué à l'arrêt.
- **Fiche** : texte et position d'un récit, qu'on peut écouter seul.
- **Réglages** : affichage, pause entre les récits, Wikipédia, autres trajets, voix Qwen, historique.

`noms-recits.txt` donne le nom court et la durée (en secondes) de chaque récit, dans l'ordre de `recits-morillon-sainte-hermine.txt`.
`blagues.txt` contient les blagues glissées au hasard entre deux récits (« mise en place | chute »), avec leurs enregistrements dans `voix/`. Une ligne modifiée doit être réenregistrée.
`voix/musique.ogg` est la petite musique jouée avant chaque récit, composée par `outils/musique.py` (synthèse originale, sans enregistrement extérieur).
Polices Barlow Condensed et Plus Jakarta Sans (SIL OFL 1.1, voir `licences-polices.txt`).

## Bibliothèque du conteur

Récits enregistrés d'avance, par département, pour ne rien calculer en voiture. L'application lit `departements.tsv` et `NN.tsv` sur la branche `bibliotheque`, puis télécharge les voix depuis la version `voix-NN`. Tout reste ensuite sur le téléphone. Les textes sont écrits d'après Wikipédia (CC BY-SA 4.0, liens dans `SOURCES-NN.md`). Les outils sont dans la branche `essai-voix`, dossier `bibliotheque/` : `choisir.py` recense les lieux, `recits-NN.txt` contient les textes, `generer.py` les enregistre.

## Installation depuis le téléphone (Chrome sur Android)

### 1. Mettre le projet sur GitHub

1. Créez un dépôt privé vide nommé `route-contee` sur github.com/new.
2. **Plus simple** : demandez à Claude d'y envoyer le projet.
3. **Sinon, à la main** :
   - Dans le dépôt : **Add file › Upload files**, envoyez le fichier `RouteContee-v0.2.zip` tel quel (gardez exactement un ZIP à la racine ; le workflow refuse de choisir entre plusieurs archives), puis **Commit changes**.
   - Puis **Add file › Create new file**, nommez-le `.github/workflows/build.yml` et collez-y le contenu du fichier du même nom (dans le zip). Faites pareil pour `.github/workflows/create-key.yml`.

Le workflow sait compiler un projet resté dans le .zip.

### 2. Créer la clé de signature (une seule fois, AVANT la première installation)

La compilation exige maintenant la clé permanente et son mot de passe. Sans ces deux secrets, elle s’arrête au lieu de publier un APK avec une signature temporaire incompatible.

1. Sur GitHub : photo de profil › **Settings › Developer settings › Personal access tokens › Fine-grained tokens › Generate new token**.
   - Repository access : *Only select repositories* › `route-contee`.
   - Permissions › Repository › **Secrets : Read and write**.
   - Expiration : 1 jour suffit. Copiez le jeton.
2. Dans le dépôt : **Settings › Secrets and variables › Actions › New repository secret**, nom `SECRETS_PAT`, collez le jeton.
3. Onglet **Actions › Créer la clé de signature › Run workflow**.
4. Une fois terminé, supprimez le secret `SECRETS_PAT` et le jeton (ils ne servent plus).

La clé reste dans les secrets du dépôt, chiffrée, et n'est jamais publiée.
**Ne supprimez pas le dépôt** : la clé serait perdue et les mises à jour deviendraient impossibles.

### 3. Compiler et installer

1. Onglet **Actions › Construire l'APK › Run workflow** (ou automatiquement à chaque envoi).
2. Après 4 à 6 minutes, ouvrez **Releases › apk-latest** et téléchargez `RouteContee.apk`.
3. Ouvrez le fichier, autorisez l'installation depuis Chrome si Android le demande, puis **Installer**.
4. Pour les mises à jour : même chose, Android propose de mettre à jour sans rien perdre.

Si la compilation échoue : ouvrez l'exécution en rouge dans **Actions** et copiez le message d'erreur.
Le rapport Lint est dans l'artefact « RouteContee » de chaque exécution.

## Avant le premier trajet

- Lancez la **simulation** à la maison pour vérifier la voix.
- Si un bouton « Installer la voix française » apparaît, touchez-le.
- Autorisez la **position exacte** (l'approximative fonctionne, mais annonce moins bien).

## Hors de cette version

Réécriture des récits par IA et Android Auto. Les versions ci-dessous ajoutent les textes hors ligne et la voix Qwen locale.

Contenu : Wikipédia, licence CC BY-SA 4.0.

## Correctifs de l’audit v0.2

Les fichiers `.github/workflows/build.yml` et `.github/workflows/create-key.yml` à copier dans le dépôt sont ceux de cette archive corrigée. Remplacez aussi l’ancien ZIP par celui-ci ; conservez exactement un ZIP à la racine. Si le dépôt contient déjà des sources extraites, le workflow les utilise en priorité : remplacez ces sources plutôt que de conserver une ancienne copie à côté du nouveau ZIP.

Les workflows présents dans un ZIP ne sont jamais exécutés directement par GitHub : ils doivent être créés séparément dans `.github/workflows/` du dépôt.

Le contrôle Lint bloque maintenant les erreurs. L’APK publié est exclusivement signé avec la clé permanente, après les tests et Lint debug/release. Les deux workflows partagent un groupe de concurrence pour éviter une compilation pendant la création de la clé. La release existante est actualisée sans suppression préalable.

La création de clé refuse tout remplacement si l’un des deux secrets existe déjà, et s’arrête si leur liste ne peut pas être consultée. Les deux écritures de secrets ne sont pas une transaction : si la création échoue au milieu, ne supprimez et ne recréez aucune clé déjà utilisée pour une application installée. Examinez d’abord l’erreur et l’état des deux secrets. Le build bloque tant que la paire est incomplète.

Après installation d’une voix française, arrêtez puis relancez la visite pour réinitialiser TTS. La simulation s’arrête automatiquement à Sainte-Hermine. Un GPS sans position récente suspend les nouvelles annonces. Les positions trop imprécises (plus de 250 mètres d’incertitude) sont ignorées ; privilégiez la position exacte. Un contrôle périodique maintient les tentatives réseau même à l’arrêt avec une position fraîche.

Limite connue : les écritures synchrones de l’historique peuvent ralentir l’interface si celui-ci devient très volumineux. Les identifiants anciens ne sont plus effacés automatiquement. Le numéro de version suit le compteur du workflow : conservez le même workflow lors des mises à jour ; changer son identité peut remettre le compteur à zéro. Les permissions Android, le moteur vocal, le routage Bluetooth et les interruptions téléphoniques nécessitent encore un essai sur appareil.

Correctifs complémentaires (relecture Claude) : le verrou de veille est renouvelé à chaque contrôle, avant son expiration, pour que la visite ne s'arrête pas écran éteint ; le récepteur de l'écran est déclaré avec le drapeau « non exporté » sur toutes les versions d'Android, pour éviter une erreur Lint bloquante.

## Où allez-vous ? — destination et GPS

**Où allez-vous ?**, sur l’accueil : écrire ou dicter une destination, puis **Y aller avec Maps** ou **Y aller avec Waze**. La visite démarre et le GPS s’ouvre sur la même destination. Un lieu peut aussi être envoyé depuis Maps ou Waze avec **Partager → Route Contée**.

- Les récits du conteur à moins de 15 km de la route et de 25 km de l’arrivée sont téléchargés d’avance, dans l’ordre du voyage. La marge couvre une route voisine choisie par Maps ou Waze. Le téléchargement continue pendant la visite et reprend après une coupure.
- La carte affiche la durée, la distance et l’heure d’arrivée estimées, sans les bouchons (OSRM / FOSSGIS). À plus de 3 km de la route prévue, elle est recalculée.
- Android ne permet pas de lire la destination dans Maps ou Waze : rien n’est lu dans ces applications. Seuls les liens de Google et de Waze sont ouverts pour retrouver un lieu partagé.
- La destination s’efface à l’arrivée, à l’arrêt de la visite ou après 24 heures.

## Récits au loin

Après cinq minutes sans récit, le conteur choisit le lieu enregistré le plus proche à l’écart de la route, jusqu’à 15 km, et l’annonce : « Plus loin, sur votre droite, à une dizaine de kilomètres. » Jamais derrière la voiture, jamais à l’arrêt ou en dessous de 20 km/h, jamais si un lieu tout proche arrive dans les deux minutes. Un lieu situé sur le chemin est gardé pour le bon moment. Réglages → Récits au loin.

## Histoires du pays

Une légende, un plat, un métier disparu, un personnage : ces récits courts valent partout dans un département. Ils passent en dernier, après cinq minutes de silence, quand aucun lieu n’est à raconter. Réglages → Histoires du pays quand la route est calme. Cinq histoires par département, dans toute la France.

Leur liste est dans `regions.tsv` (branche `bibliotheque`), à part de `departements.tsv` pour que les anciennes versions de l’application n’en soient pas gênées. Codes `R18`, numéros de 910000000 à 919999999.

Quand une histoire du pays raconte la même chose qu’un récit de lieu, les deux numéros figurent dans `jumeaux.tsv` : qui a entendu l’un n’entendra pas l’autre.

Le bouton **Raconte-moi quelque chose**, sur l’écran de conduite, lance tout de suite le meilleur récit prêt : lieu à portée, sinon lieu à moins de 15 km, sinon histoire du pays. Il marche aussi à l’arrêt.

## v0.3 — préparer les récits d’un trajet

Depuis l’accueil, **Préparer / gérer mon trajet** permet de saisir une ville de départ et une destination (préciser le pays). Choisir les résultats de localisation, puis confirmer le téléchargement. Il est également possible de saisir des coordonnées `latitude,longitude`, notamment si le téléphone n’a pas de service de recherche de villes. La préparation ne demande pas la permission GPS.

L’itinéraire voiture est calculé par **OSRM sur le service public FOSSGIS**. Ce n’est pas une navigation : pas d’instructions de conduite, de trafic ou de choix de variantes. Les coordonnées de départ/arrivée sont transmises à ce service. Les recherches de villes passent par le service de géocodage Android du téléphone. Les points recherchés le long de la route sont transmis à Wikipédia. Aucun compte ou abonnement supplémentaire n’est requis pour cette version personnelle ; la disponibilité des services publics n’est pas garantie.

Le téléchargement parcourt la vraie géométrie routière par étapes de 8 km, cherche les articles dans un rayon de 10 km et retient les lieux à moins de 4 km du tracé. Jusqu’à 50 résultats par zone, avec pagination des introductions ; il s’agit d’une sélection, pas d’un inventaire exhaustif. Les lieux sont dédupliqués par identifiant Wikipédia. Le nombre affiché est celui des récits enregistrés, pas une promesse de tous les entendre : la direction, la vitesse, le temps de lecture et l’historique continuent de décider des annonces.

Un seul trajet est conservé à la fois, jusqu’à 1 500 km. Le téléchargement continue écran éteint via une notification **Annuler**. Il peut prendre plusieurs minutes selon la distance et le réseau. La sauvegarde du fichier est atomique : une erreur sur une zone, une annulation ou un résultat vide ne remplace pas le trajet précédent par un fichier partiel. Un trajet terminé avant un arrêt du processus peut néanmoins avoir été sauvegardé intégralement. Les téléchargements interrompus ne reprennent pas automatiquement.

Les récits sont lisibles sur l’écran **Voir les récits téléchargés**, même sans réseau ; le bouton source ouvre l’article et l’historique des auteurs lorsque le réseau est disponible. Les textes Wikipédia abrégés conservent leur licence CC BY-SA 4.0 et leur attribution par page. Supprimer le trajet n’efface pas l’historique des lieux déjà racontés.

### Visite avec ou sans réseau

- **Utiliser les récits de ce trajet** : activé après un téléchargement réussi. Les récits locaux sont chargés au démarrage de la prochaine visite (ou simulation). Ils sont réévalués selon la position GPS ; aucun recalcul routier automatique n’est effectué.
- **Hors ligne uniquement** : aucune requête Wikipédia n’est envoyée par la visite ; seuls les récits téléchargés sont utilisés. Si vous quittez le couloir préparé, aucun nouveau récit ne peut être téléchargé sans désactiver ce choix puis relancer la visite.
- Si **Hors ligne uniquement** est décoché : les récits locaux sont utilisés et les recherches existantes tous les 2 km ajoutent les lieux proches du déplacement réel, y compris si vous changez de route. Le téléchargement initial reste inchangé.
- Sans trajet actif : la visite conserve son fonctionnement en ligne précédent.

**Les textes sont téléchargés, pas les fichiers audio.** Le mode Android utilise la synthèse vocale du téléphone ; les modes Qwen décrits ci-dessous ajoutent la génération audio locale. Pour écouter sans Internet, installer les données d’une voix française locale dans les paramètres de synthèse vocale Android. L’application sélectionne une voix locale disponible ; en mode strictement hors ligne, elle refuse de commencer la lecture si elle n’en trouve pas et indique quoi installer. Après installation d’une voix, arrêter et relancer la visite.

La simulation suit désormais Morillon → Sainte-Hermine, via la N145 près de Guéret et la D942 près du Dorat, comme le parcours pilote. Le tracé embarqué est simplifié à 100 m et mesure environ 754 km entre des points publics des communes ; il ne dépend pas du réseau pour les positions simulées. Depuis la v0.7, ce tracé sert à classer les récits : la simulation n’impose plus de vitesse ni de durée. Préparez le parcours pilote pour tester ses récits locaux. Les extrémités choisies par le géocodeur et les évolutions du réseau routier peuvent différer du tracé embarqué. Source du tracé : OSRM / FOSSGIS, données © contributeurs OpenStreetMap (ODbL).

Attribution du routage : OSRM / FOSSGIS, données © contributeurs OpenStreetMap (ODbL).
- https://routing.openstreetmap.de/about.html
- https://www.openstreetmap.org/copyright
- https://www.openstreetmap.org (consultation et correction de la carte)

### Vérification de cette évolution

Les tests JUnit couvrent la géométrie du couloir (distance aux segments, virages, échantillonnage cumulatif, extrémités, segments nuls) en plus des tests de narration existants. La validation GitHub vérifie toujours les tests, Lint debug/release et l’assemblage release signé avant publication. Recette sur téléphone : préparation Paris → Lille, résultat et consultation des textes, annulation et conservation de l’ancien trajet, relance de l’application, voix locale absente puis installée, simulation avec mode hors ligne puis GPS en passager, coupure réseau, complément en ligne hors parcours. Les essais sur appareil sont distincts des tests et de la compilation.

## v0.4 — Qwen entièrement sur le téléphone

L’accueil propose **Voix Qwen · préparer sur ce téléphone**. Ce mode utilise le moteur natif CPU `qwen3-tts.cpp` et **Qwen3-TTS 0.6B CustomVoice Q4_K_M**, avec son décodeur Q4_K_M. Le portage est communautaire, distinct de l’implémentation Python officielle. Le modèle prend en charge le français ; Ryan et Serena sont proposés comme timbres. Aucun serveur de génération, compte ou abonnement n’est utilisé. La première installation télécharge environ **860 Mo** depuis Hugging Face, puis les textes sont traités localement. Les liens de modèles sont fixés à une révision et les fichiers sont vérifiés par taille et SHA-256 avant validation.

1. Préparer d’abord le trajet et ses textes avec le mode de téléchargement habituel.
2. Ouvrir **Voix Qwen**, télécharger le modèle (Wi-Fi conseillé).
3. Choisir Ryan ou Serena et **Générer un essai court**, puis **Écouter l’essai**. Cette étape permet de mesurer le délai et de vérifier la qualité sur votre appareil.
4. **Générer / reprendre les voix du trajet**. Le calcul peut être très long : il est effectué avant de rouler, pas à l’approche d’un lieu. Les audios terminés sont réutilisés pour le même texte et le même timbre. Un changement de texte ou de voix entraîne un autre fichier audio.
5. Cocher **Utiliser les récits Qwen déjà prêts pendant la visite**. Les indications GPS de côté/distance utilisent toujours la voix Android, suivies du récit enregistré en Qwen. Un récit non préparé ou un audio illisible utilise la voix Android. Une voix Android française locale reste nécessaire pour les annonces GPS sans réseau.

Le modèle nécessite un appareil **arm64-v8a**. Cette version conserve minSdk 26, compile/targetSdk 34 et Java 17 ; elle ajoute une bibliothèque C++ via JNI, sans AndroidX ni bibliothèque Java d’exécution supplémentaire. Le workflow `build.yml` conserve son identité, la clé de signature permanente et les étapes bloquantes tests/Lint. Il installe en plus NDK 27.2.12479018 et CMake 3.22.1, puis récupère récursivement les sous-modules à des commits fixés. Pour compiler localement : `git submodule update --init --recursive` avant Gradle.

### Calcul, mémoire et interruptions

- Le calcul s’exécute dans le processus Android séparé `:qwen`, avec un service au premier plan et un bouton d’arrêt. L’arrêt termine ce processus, y compris si le code natif est en cours de chargement ou de génération ; il ne termine pas le processus principal de Route Contée.
- Le seuil fixe initial de 2,4 Go a été remplacé par le contrôle de pression Android décrit dans le correctif mémoire ci-dessous. Les textes sont traités par segments de 96 caractères, sur trois threads CPU ; la génération vérifie un budget de 2,2 Go de mémoire résidente au chargement et entre les trames. Ce n’est pas une garantie contre un arrêt par Android entre ces contrôles. Un processus tué ou une interruption laisse les fichiers audio déjà terminés disponibles ; reprenez depuis l’écran Qwen.
- Tiède (Android 10+), le calcul respire 45 secondes entre deux passages ; trop chaud, il attend puis reprend seul deux minutes après être redescendu (`QwenCooling`). Il ne s’arrête qu’à l’état critique. Le téléphone peut tout de même devenir chaud ; il faut mesurer la vitesse et la stabilité sur le modèle de téléphone utilisé.
- Le téléchargement du modèle se reprend depuis un fichier partiel avec Range HTTP si le serveur le permet. Les modèles et fichiers audio restent dans le stockage privé de l’app. Supprimer le modèle et les audios n’efface ni les textes ni l’historique.
- Dans ce mode de préparation manuelle, le calcul est séparé de la visite et du téléchargement des textes. Le mode automatique v0.6 décrit ci-dessous permet le calcul pendant le suivi GPS. Les récits Qwen sont stockés en WAV mono 24 kHz ; prévoir de l’espace supplémentaire selon le nombre de lieux.
- Le cache audio est lié au texte, au timbre et à la version du modèle. Après une interruption, les récits incomplets sont régénérés, les récits terminés sont conservés.

Les licences MIT du moteur/du code de build et de GGML, ainsi que la licence Apache 2.0 des modèles, sont intégrées dans **Licences du moteur et du modèle**. Les textes Wikipédia conservent leurs obligations d’attribution et leur licence propre.

La compilation ne mesure pas les performances sur un S20 FE. Le premier essai court sur appareil est indispensable ; ne pas annoncer une génération en temps réel sur la seule base du build réussi.

## v0.5 — communes référencées et trajet pilote

La préparation utilise aussi le **référentiel national de l’API Géo** : noms, codes INSEE, départements et centres des communes actuelles. Une copie est conservée sur le téléphone, renouvelée après 30 jours lors d’une préparation ; si le renouvellement est indisponible, la dernière copie lisible est utilisée et sa date est conservée. Le premier téléchargement du référentiel requiert du réseau (environ 5,7 Mo pour le relevé vérifié pendant le développement).

Le calcul repère les communes dont le centre fourni par cette base est à moins de 4 km de la géométrie routière. **Ce critère n’est pas une intersection des limites administratives** : une commune dont la route traverse seulement un bord et dont le centre est plus loin peut ne pas apparaître. Inversement, une commune voisine peut apparaître sans être traversée. Les communes associées/déléguées et anciennes communes ne sont pas ajoutées comme communes actuelles distinctes ; elles peuvent toujours apparaître comme lieux Wikipédia.

La vue **Voir les communes repérées** distingue une référence administrative et un récit réellement associé. Les articles sont cherchés par nom et département, puis reliés à la commune par la propriété code INSEE (P374) de Wikidata. Les homonymes d’un autre département sont rejetés par ce contrôle. Un article court peut désormais être retenu pour une commune officielle s’il contient une phrase complète exploitable d’au moins 80 caractères, même sans géotag Wikipédia ; le centre administratif sert alors de position de repli. Aucun récit ni anecdote n’est inventé pour une commune qui n’en a pas.

Le nombre de communes repérées, le nombre de récits téléchargés et le nombre d’histoires effectivement entendues restent différents. Wikipédia et Wikidata peuvent être incomplets ou en retard sur une fusion de communes. Le complément ciblé peut être signalé comme indisponible ; dans ce cas la préparation conserve la sélection par proximité et affiche cette limite. La recherche Wikipédia habituelle des monuments, sites et paysages est conservée.

### Adapter le parcours à sa route

L’écran de préparation accepte **jusqu’à six étapes facultatives**, séparées par un point-virgule. Les étapes peuvent être des noms de villes ou des coordonnées `latitude,longitude`, chacune confirmée par l’utilisateur. Une étape saisie comme ville peut imposer un détour dans le centre : ce n’est pas une simple préférence de passage à proximité. Les étapes sont transmises à OSRM avec le départ et l’arrivée et conservées dans le résumé du trajet.

Le choix **Parcours pilote Morillon → Sainte-Hermine, par la N145 et la D942** remplit les villes et impose deux passages routiers publics près de Guéret et du Dorat. Ils ont été vérifiés sur un itinéraire OSRM et ne demandent pas de traverser ces centres-villes. Le test de référence a donné environ **747 km**, par A40/A406/N79/A79/A71/A714/N145/D942/N147/A10/A83, contre 836 km par A85 sans ces passages. Il s’agit d’un rapprochement des grands axes du parcours Maps fourni, **pas d’une importation du tracé Google ni d’une garantie de route identique**. Le calcul peut évoluer avec les données routières ; l’application n’affiche pas le trafic Google et n’effectue pas de guidage routier.

Sur le test de référence, 312 centres de communes ont été trouvés dans le couloir de 4 km du tracé. Ce nombre dépend du départ/arrivée retenus, du routage et du millésime des données. Les points privés du départ et de l’arrivée utilisés pour la vérification ne sont pas intégrés au dépôt ni au préréglage : celui-ci utilise les villes choisies dans l’application.

### Garder des moments de silence

L’accueil permet de choisir une pause minimale **15 secondes, 1 minute ou 3 minutes** entre deux récits. Le réglage prend effet à la prochaine visite et est désactivé pendant celle-ci. Les 15 secondes restent le défaut pour conserver le comportement antérieur. Le temps de lecture vient s’ajouter à cette pause ; elle ne garantit pas une annonce à intervalle régulier.

Les anciens trajets téléchargés sont conservés à la mise à jour. Pour bénéficier de la liste de communes, refaire la préparation du trajet ; les audios Qwen du même texte et du même timbre restent réutilisables.

Sources et attribution :
- API Découpage administratif : https://geo.api.gouv.fr/decoupage-administratif/communes — données ouvertes Insee / géographie issue notamment d’OpenStreetMap ; source et date du référentiel sont conservées dans le trajet.
- Correspondances INSEE : Wikidata (CC0), https://www.wikidata.org/wiki/Property:P374
- Récits : Wikipédia FR (CC BY-SA 4.0), lien vers chaque article et ses auteurs dans l’application.
- Routage : OSRM / FOSSGIS et données © contributeurs OpenStreetMap (ODbL).


## v0.6 — Qwen automatique avec anticipation

Dans **Voix Qwen**, après téléchargement du modèle, cocher **Qwen automatique · calculer en route ce qui manque, sans voix Android**, puis revenir à l’accueil et lancer une visite ou la simulation. Les récits locaux téléchargés sont utilisés en priorité quand le trajet est activé ; la recherche en ligne complète les lieux si le mode hors ligne strict est désactivé. Il n’est plus obligatoire de générer tout le trajet à la main. Le mode classique reste disponible en décochant cette option.

- L’avance visée commence à **5 minutes**, puis augmente avec le temps de génération par caractère mesuré sur ce téléphone (marge de 50 % et 90 secondes), jusqu’à 30 minutes. Cette anticipation concerne les visites réelles ; la simulation v0.7 attend chaque audio sans délai de passage.
- Les candidats sont sélectionnés devant la position courante, triés par proximité ; après chaque calcul le prochain lieu est choisi à nouveau. Il y a au maximum **un calcul en cours**, sans accumulation de travaux périmés. Un audio arrivé après le passage est conservé dans le cache mais n’est pas raconté comme si le lieu était encore devant. Les lieux encore très proches restent éligibles.
- Au plus quatre récits prêts d'avance devant la voiture : au-delà, le calcul attend, pour ne pas chauffer inutilement.
- Huit fragments Qwen réutilisables couvrent gauche/droite/devant, distances et proximité. Ils sont générés une fois par timbre avant les premiers récits. Le premier démarrage peut donc être long et silencieux. Le côté et la distance sont choisis au démarrage de la lecture, puis les fragments et le récit sont enchaînés sous le même focus audio. Tout est Qwen dans ce mode : ni annonce de bienvenue ni voix Android de secours.
- Les fichiers terminés sont publiés par renommage et réutilisés. Le GPS et l’interface tournent dans le processus principal ; le calcul est dans un service **lié** à la visite au premier plan, dans `:qwen`. Ce service de calcul ne démarre pas son propre foreground service depuis l’arrière-plan. Arrêter la visite délie le service et termine le processus natif sans libérer son contexte en concurrence avec l’inférence.
- La recherche Wikipédia garde sa fenêtre proche et ajoute une recherche plus loin devant (centre limité à 20 km, rayon 10 km). Sans trajet téléchargé, la couverture dépend de ces fenêtres et du réseau ; l’anticipation demandée n’est donc pas garantie, surtout à grande vitesse ou en simulation. La direction instantanée ne permet pas de prédire une bifurcation : préparer le trajet reste préférable.
- Si Qwen ne suit pas le déplacement, certains lieux restent silencieux. Pas de lecture tardive forcée, de superposition ou d’annonce de côté calculée plusieurs minutes plus tôt. Une erreur de calcul, un processus arrêté ou la chaleur met la génération en pause avec un message ; elle reprend toute seule et les audios terminés continuent d’être lus.

Tests unitaires : anticipation initiale/adaptative/bornée, mesures invalides, ralentissement du calcul, déplacement de simulation, éligibilité devant et ordre par distance, choix des fragments au moment de lecture. La compilation et Lint ne remplacent pas un essai sur téléphone : vérifier démarrage sans voix Android, premières introductions, génération pendant GPS écran éteint, appels/focus audio, arrêt au milieu d’un calcul, manque de mémoire, chauffe et parcours dépassé avant la fin d’un audio.


## Correctif mémoire Qwen — S20 FE

Le blocage « Qwen demande au moins 2,4 Go de mémoire disponible » provenait d’un seuil fixe de l’application, avant toute tentative de chargement. Ce seuil est supprimé dans les deux services Qwen. L’application consulte désormais `ActivityManager.MemoryInfo` : elle refuse ou interrompt le calcul si Android indique `lowMemory`, ou si la mémoire disponible descend à moins de 128 Mio au-dessus du seuil de pression du système. La marge de 128 Mio est une réserve de fonctionnement, pas une estimation de la taille du modèle ni une garantie de compatibilité. La protection de pic mémoire native de 2,2 Gio et les protections thermiques sont conservées. La RAM disponible est affichée dans l’écran Qwen.

Le pont natif active `QWEN3_TTS_LOW_MEM=1`. Le talker est déchargé avant le vocodeur ; le vocodeur est déchargé après chaque segment. Dans la révision du moteur utilisée ici, une deuxième synthèse CustomVoice en mode mémoire réduite échoue lors de la résolution du timbre, effectuée avant le rechargement différé du talker. L’adaptateur `low_memory_tts.h` recharge donc le modèle au début de la synthèse suivante. Le moteur amont et les modèles téléchargés restent aux mêmes révisions. Ce rechargement et les segments de 96 caractères peuvent ralentir la génération et rendre les raccords plus audibles, en échange d’un besoin mémoire réduit.

Mesure reproductible sur machine Linux CPU avec les mêmes GGUF et paramètres français (`ryan`, seed 42, 3 threads, max 384 tokens), pour « Bonjour. Bienvenue dans Route Contée. » : pic processus 1 219 Mio en mode précédent, 872 Mio avec le mode mémoire réduite, soit environ 28 % de moins. Les données PCM obtenues sont identiques pour cet essai. Ces chiffres ne prédisent ni la mémoire totale d’Android ni la vitesse du S20 FE. Un essai natif supplémentaire vérifie les générations successives avec rechargement, les introductions, des segments de récit et les timbres Ryan/Serena ; les tests Java vérifient les seuils Android, les réserves et la conservation des mots lors du découpage.

Installer la mise à jour sans désinstaller : les modèles, textes, préférences et audios terminés sont conservés. Arrêter puis relancer la simulation ou utiliser l’essai court de l’écran Qwen. Si Android manque réellement de mémoire, le calcul peut encore s’arrêter : relever alors la RAM disponible et le message affichés. L’essai réel sur téléphone reste nécessaire.


## v0.7 — simulation en lecture continue

Le bouton de simulation ne rejoue plus une horloge à vitesse ×3. Il lit les lieux l’un après l’autre dans l’ordre de leur projection sur le tracé Morillon → Sainte-Hermine. Un texte en cours de génération reste en tête de liste jusqu’à ce que son audio soit prêt : aucune limite de cinq minutes, aucun lieu dépassé pendant l’attente, aucune pause de 15 secondes/1 minute/3 minutes. La lecture suivante démarre après la fin de la précédente (hors disponibilité de l’audio et du focus sonore). Les lieux déjà présents dans l’historique restent ignorés ; le bouton de remise à zéro permet de les réécouter.

Si le trajet téléchargé contient des récits proches du tracé pilote, ils constituent la liste de simulation. Sinon, les lieux sont recherchés progressivement le long du tracé, par fenêtres de 8 km (rayon Wikipédia de 10 km et couloir de 4 km). Les doublons et les nouveaux résultats situés avant le dernier récit lu sont ignorés. Une panne réseau est réessayée sans avancer la fenêtre ; les textes téléchargés permettent de se passer du réseau. Les conditions de recherche ne garantissent pas la couverture de tous les lieux.

Quand Qwen est activé pour les récits, la simulation génère les audios manquants et attend leur disponibilité, même si le mode d’anticipation automatique de la visite réelle est décoché. Les indications « à droite » et les distances ne sont pas annoncées en simulation, puisque le téléphone n’avance pas pendant le récit. Le suivi GPS réel et son anticipation restent distincts et conservent leurs réglages.

### Référence vocale française : recherche, non intégrée à cet APK

Le modèle officiel Qwen3-TTS 0.6B CustomVoice prend en charge le français, mais Ryan a l’anglais comme langue native et Serena le chinois. La liste officielle ne propose pas de timbre français natif : https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice

L’utilisateur a choisi de conserver Qwen et de chercher une référence française. Une source identifiée est la banque Kyutai TTS voices : les enregistrements français `cml-tts/fr/` sont annoncés CC BY 4.0, les dons de voix `voice-donations/` CC0, et les enregistrements propres `unmute-prod-website/` CC0 sous réserve des exceptions nommées dans le README. Sources : https://huggingface.co/kyutai/tts-voices et https://huggingface.co/kyutai/tts-voices/tree/main/cml-tts/fr

Les fichiers d’embedding Kyutai ne sont pas des voix Qwen directement interchangeables. La voie documentée par Qwen pour utiliser un échantillon vocal est le modèle Base : https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-Base . L’intégration devra inclure sélection et écoute d’une référence avec accent de France, prise en compte de sa licence et test de l’adaptation sur le moteur mobile. Cet APK conserve les voix actuelles ; il n’annonce pas un accent de France corrigé sans validation à l’écoute. Aucun basculement automatique vers la voix Android n’est ajouté.

## Correctif — coupures sur les abréviations

Un récit long pouvait s’arrêter sur « M. », « av. » ou une initiale, prises pour une fin de phrase. Ces points sont maintenant ignorés, dans la sélection du texte comme dans son découpage pour Qwen. Les textes déjà téléchargés gardent leur ancienne coupure : refaire la préparation du trajet pour les corriger. Seuls les audios Qwen dont le texte change sont à régénérer.

## v0.8 — récits originaux pour la simulation

La simulation Morillon → Sainte-Hermine lit désormais 49 récits écrits pour l’écoute (environ 50 minutes), embarqués dans `app/src/main/assets/recits-morillon-sainte-hermine.txt`. Elle ne dépend plus de Wikipédia, du réseau ni du trajet téléchargé. Les visites réelles gardent les textes Wikipédia.

Format du fichier : une ligne `## titre | latitude | longitude`, puis le texte. L’ordre du fichier est l’ordre de lecture. La simulation reprend après le dernier récit entendu et recommence au début quand tout a été lu. Certains lieux sont à plus de 4 km de la route, jusqu’à 15 km.

Les légendes sont présentées comme telles. Les textes sont originaux ; ils ne reprennent pas d’article Wikipédia. Cette section remplace la description v0.7 de la liste de lecture de la simulation.

## v0.9 — voix enregistrées pour la simulation

Les 49 récits de la simulation sont lus par une voix de conteur générée à l’avance, incluse dans l’APK (`app/src/main/assets/voix`, Ogg Opus). La lecture démarre sans attente, sans Internet, sans modèle Qwen à télécharger et sans calcul sur le téléphone, quels que soient les réglages Voix Qwen. Les visites réelles ne changent pas.

La voix est synthétique : elle a été créée avec Qwen3-TTS 1.7B VoiceDesign, puis appliquée à chaque récit avec Qwen3-TTS 1.7B Base (licence Apache 2.0). La génération s’exécute dans GitHub Actions sur la branche `essai-voix` ; chaque passage est retranscrit par Whisper et refait s’il s’écarte du texte. L’extrait de référence de la voix est conservé dans la branche `essai-voix-audio`.

Chaque fichier porte l’empreinte de son texte. Après modification d’un récit, il faut donc régénérer son enregistrement : un test bloque la compilation s’il en manque un.

## v0.10 — récits du conteur pendant la vraie visite

« Démarrer la visite » lit maintenant les 49 récits enregistrés sur le trajet Morillon ↔ Sainte-Hermine. La voiture est repérée sur l’itinéraire (écart toléré : 5 km) et chaque récit se déclenche à son kilomètre, y compris pour les lieux éloignés de la route. Un récit peut commencer jusqu’à 6 km en retard quand plusieurs lieux se suivent. Hors itinéraire, un récit se déclenche à l’approche du lieu lui-même.

Au retour, les récits de départ (Morillon) et d’arrivée (Sainte-Hermine) sont omis. Les récits du conteur passent avant les lieux Wikipédia, et l’article de la même commune n’est pas lu en double. Une case permet de n’écouter que les récits du conteur, sans Internet ni voix de synthèse.

L’historique de la simulation est séparé de celui des vraies visites : écouter la simulation ne retire aucun récit du trajet.

## v0.11 — pause automatique et commandes

Quand Maps annonce une direction ou qu’un appel arrive, le récit se met en pause puis reprend deux secondes en arrière (au début de la phrase pour la voix Android). Boutons Pause / Reprendre, Réécouter et Passer sur l’écran et dans la notification ; les touches multimédia (volant, casque) fonctionnent pendant un récit et reviennent à la musique ensuite. Si une musique est lancée pendant un récit, la visite réelle continue et la simulation se met en pause.

Ces comportements sont vérifiés sur un émulateur Android par la branche `essai-android`.

## v0.12 — où regarder

Avant chaque récit, le conteur annonce de quel côté se trouve le lieu et à combien de kilomètres (« Sur votre gauche, dans environ deux kilomètres. »), puis le nomme et décrit ce qu’il faut chercher. Le côté est calculé d’après l’itinéraire et le sens de marche : droite et gauche s’inversent au retour. Un lieu déjà dépassé est annoncé « Derrière vous ». Quand un lieu est trop éloigné pour être visible, l’annonce le dit.

Dans le fichier des récits, l’en-tête devient `## titre | latitude | longitude | mode | annonce`, avec les modes `cote`, `traverse` (la route passe dans le lieu) et `libre` (annonce sans direction). Chaque phrase d’annonce a son enregistrement ; `voix/generer_reperes.py`, sur la branche `essai-voix`, les produit.

## Interface « Le salon du conteur »

L’accueil donne accès à la France entière, à la bibliothèque, à l’écoute sans rouler et à la préparation d’un trajet. Explorer propose une carte locale des 96 départements, une liste accessible et les téléchargements présents. Chaque département ouvre ses récits réels, leur fiche et la lecture de leur enregistrement. Les contrôles de conduite gardent trois emplacements de 96 dp, y compris entre deux récits, sans photo ni menu. Les détails Qwen sont rangés dans « Avancé ».

La liste des enregistrements **publiés** fait foi : le catalogue de travail de 96 départements ne signifie pas que toutes les voix sont déjà en ligne. L’interface indique « Enregistrements à venir » pour les autres départements. Un instantané des 39 départements publiés (1 078 récits à la date d’intégration) et leurs crédits sont inclus pour consulter les textes hors ligne ; les listes peuvent se rafraîchir depuis la branche `bibliotheque`. Les enregistrements restent téléchargés depuis les releases existantes, sans changement de voix ni de texte.

Les illustrations sont symboliques et originales. L’atlas raster est dessiné par Android Canvas, sans bibliothèque externe. Les contours départementaux simplifiés viennent d’IGN/INSEE 2018 via france-geojson, sous Licence ouverte Etalab. Crédits détaillés : `app/src/main/assets/design-credits.txt`. Les trois photos du projet restent inchangées.
