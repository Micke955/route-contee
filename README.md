# Route Contée — version 0.2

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
- **Simulation** : Paris → Lille sur un tracé approximatif de l'A1, accéléré ×3 (l'anticipation est calculée pour 130 km/h). Ne touche pas au GPS du téléphone et marche sans autorisation de localisation, mais il faut Internet pour les récits.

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

Mode hors ligne, réécriture des récits par IA, voix plus naturelle, Android Auto.

Contenu : Wikipédia, licence CC BY-SA 4.0.

## Correctifs de l’audit v0.2

Les fichiers `.github/workflows/build.yml` et `.github/workflows/create-key.yml` à copier dans le dépôt sont ceux de cette archive corrigée. Remplacez aussi l’ancien ZIP par celui-ci ; conservez exactement un ZIP à la racine. Si le dépôt contient déjà des sources extraites, le workflow les utilise en priorité : remplacez ces sources plutôt que de conserver une ancienne copie à côté du nouveau ZIP.

Les workflows présents dans un ZIP ne sont jamais exécutés directement par GitHub : ils doivent être créés séparément dans `.github/workflows/` du dépôt.

Le contrôle Lint bloque maintenant les erreurs. L’APK publié est exclusivement signé avec la clé permanente, après les tests et Lint debug/release. Les deux workflows partagent un groupe de concurrence pour éviter une compilation pendant la création de la clé. La release existante est actualisée sans suppression préalable.

La création de clé refuse tout remplacement si l’un des deux secrets existe déjà, et s’arrête si leur liste ne peut pas être consultée. Les deux écritures de secrets ne sont pas une transaction : si la création échoue au milieu, ne supprimez et ne recréez aucune clé déjà utilisée pour une application installée. Examinez d’abord l’erreur et l’état des deux secrets. Le build bloque tant que la paire est incomplète.

Après installation d’une voix française, arrêtez puis relancez la visite pour réinitialiser TTS. La simulation s’arrête automatiquement à Lille. Un GPS sans position récente suspend les nouvelles annonces. Les positions trop imprécises (plus de 250 mètres d’incertitude) sont ignorées ; privilégiez la position exacte. Un contrôle périodique maintient les tentatives réseau même à l’arrêt avec une position fraîche.

Limite connue : les écritures synchrones de l’historique peuvent ralentir l’interface si celui-ci devient très volumineux. Les identifiants anciens ne sont plus effacés automatiquement. Le numéro de version suit le compteur du workflow : conservez le même workflow lors des mises à jour ; changer son identité peut remettre le compteur à zéro. Les permissions Android, le moteur vocal, le routage Bluetooth et les interruptions téléphoniques nécessitent encore un essai sur appareil.

Correctifs complémentaires (relecture Claude) : le verrou de veille est renouvelé à chaque contrôle, avant son expiration, pour que la visite ne s'arrête pas écran éteint ; le récepteur de l'écran est déclaré avec le drapeau « non exporté » sur toutes les versions d'Android, pour éviter une erreur Lint bloquante.
