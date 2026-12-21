# Feuille de route : texte de remplacement pour la partie Mobile (12/12/2026)

À coller dans `docs/Pot_of_Greed_Manager_-_Feuille_de_route_jusqu_au_printemps_2027.md` (le fichier est en français, ce texte aussi).
Chaque bloc dit quelle partie il remplace. Rien n'a été modifié dans le dépôt.

## 1. « Objectif et échéance » : remplace la liste « Périmètre minimal de la V1 mobile », la ligne « Hors V1 » et le paragraphe « Extension de périmètre »

Périmètre minimal de la V1 mobile :

- Import du **fichier OuicheList compact** écrit par le Desktop (`OuicheListCompact.txt`, format 2 ; transfert manuel, sens Desktop → Mobile
  uniquement). Le JSON de l'ancien export reste lu jusqu'à ce que le lecteur compact soit validé sur le téléphone.
- Scan et identification rapide de la carte (pas de l'édition : le PrintCode n'est pas lu).
- Affichage : carte voulue ou non, ×N restant, condition et rareté exigées (à vérifier à l'œil), ligne « à améliorer » pour les cartes
  de `#upgrade`, noms dans la langue de l'utilisateur (jusqu'à 2 langues) et images (carte, artwork voulu) issus de la **base de cartes
  que le téléphone construit lui-même** à partir des fichiers sources téléchargés. **Pas d'origine Deck/Collection, ni d'édition voulue, ni
  d'exemplaires possédés en V1** (le fichier compact ne les contient pas ; ils reviennent avec le fichier détaillé), à confirmer.
- Bouton **Valider** : décrémente le compte sur la copie locale ; un nouvel import remplace cet état.
- Hors ligne à l'usage, économe en batterie, bouton pour couper la caméra. Connexion nécessaire au premier lancement (modèles et base
  de cartes), pour les images non encore téléchargées et pour les mises à jour (modèles, base).
- Lignes du fichier sans passcode utilisable (code inconnu, texte `null`) ou illisibles : jamais perdues en silence, comptées à l'import et listées dans les réglages.

Hors V1 : journal ou export Mobile → Desktop, iPhone, serveur, lecture du PrintCode par OCR, repli de reconnaissance par le nom, lecture
du fichier OuicheList détaillé, de My Collection et de Decks and Collections, recalcul de l'OuicheList sur le téléphone. Les cartes achetées
sont toujours ajoutées à la collection via le Desktop.

**Base de cartes sur le mobile (décisions des 05-06/12, révisées les 11-12/12, `[S4-77]`)** : plus de pack ZIP ni d'export Desktop. Le téléphone
télécharge les mêmes fichiers que le Desktop (`cardinfo.json`, index de noms en 8 langues, index des PrintCodes, images par identifiant d'image),
construit sa base, et la met à jour quand la source en ligne a changé. Spécification : `docs/spec/mobile-card-database.md`.

## 2. « Mobile » (liste de tâches) : remplace les cases « Tester le pack », « Aligner le lecteur » et ajoute

- [x] ~~Tester le pack de cartes sur le téléphone~~ **Caduc (11/12, `[S4-77]`)**.
- [x] ~~Aligner le lecteur sur le brouillon 5 de l'export~~ **Caduc (12/12, `[S4-81]`)**.
- [x] **Lecteur du fichier compact** (`wanted/CompactList.kt`, `CompactListConverter.kt`) : grammaire `[Nx]code[,*N][|condition|rarité]`, deux sections,
  BOM, lignes vides, lignes `#` inconnues ignorées, ligne illisible signalée et non perdue ; 62 vérifications JVM
  (`tools/wanted_test/CompactListTest.kt`, passent côté assistant, y compris sur le vrai fichier du 12/12 : 2 028 lignes, 8 411 exemplaires,
  12 lignes avec artwork, 1 ligne `20xnull`). À valider sur le téléphone.
- [ ] **Spec de la base de cartes du mobile** : `docs/spec/mobile-card-database.md` (brouillon 1, 12/12). À vérifier par le propriétaire : `misc=yes`
  (identifiant Konami dans `cardinfo.json`), `image_url_small`, règles de débit de ygoprodeck ; à mesurer : taille de `cardinfo.json`, durée et mémoire de la construction.
- [ ] **Parité de l'ordre des artworks** : vérifiée par la lecture du code (`artNumber = j + 1`) ; `ArtworkDump` est facultatif (il est dans le dépôt Desktop, `src/test/java/tools/ArtworkDump.java`, car il lui faut le classpath du Desktop ; à lancer depuis IntelliJ) ; le vrai risque est la dérive de date (ligne `#card data` du fichier compact, à décider).
- [ ] **Premier essai sur les vrais fichiers (12/12)** : 14 234 jointures exactes, 11 normalisées, 5 par PrintCode, 461 non jointes (cartes très récentes inconnues de ygoresources), 93 identifiants Konami non atteints. À refaire avec `cardinfo.php?misc=yes` (identifiant Konami fourni par ygoprodeck ?).
- [x] **Construction de la base** (Kotlin pur : lecture en flux, jointure, table complète des PrintCodes, politique de mise à jour, débit) : `carddata/source/`, 72 vérifications JVM. À lancer sur les vrais fichiers (`cardinfo.json`, `en.json`, `ArtworkOrder.csv`).
- [x] **Orchestration de la mise à jour** (`CardDataUpdater`, `HttpUrlConnectionSource`, magasin SQLite `SqlCardStore`) : testée sur la JVM avec un faux serveur et un vrai serveur HTTP local (48 vérifications). Reste côté Android : service ou travail en arrière-plan, Wi-Fi seul, notifications, chargement de l'index au démarrage.
- [ ] **(ancienne case) Téléchargeur Android** (HttpURLConnection, stockage `files/carddata/` ou SQLite, version de cardinfo par `checkDBVer.php`, reprise, Wi-Fi seul par défaut, première construction longue : tous les fichiers de sets et les identifiants Konami restants) et branchement dans l'appli. Décision à prendre avant : magasin SQLite (spec section 13).
- [ ] Remplacer dans l'appli : `ZipCardPack`, `CardPackStore`, `PackCompatibility`, l'import du pack des réglages ; réglage « Card data ».
- [ ] Retouches d'interface issues des premiers essais (à lister par le propriétaire) ; seuils de balayage, taille des images, contenu de la bande en mode Binder.
- [ ] Question ouverte : origine et exemplaires possédés en V1 (réponse attendue), puis édition voulue dans le fichier compact.
- [ ] Licence : voir « Points à vérifier » ; le téléphone ne distribue rien (il télécharge pour l'usage du propriétaire) ; plus d'hébergement à décider pour les images ; reste celui des modèles ONNX.

La case « Téléchargement des modèles » : retirer la phrase sur le pack d'images ; le téléchargement des images fait maintenant partie de la V1 (à la demande, voir la spec).

## 3. « Appli mobile : état au 06/12/2026 » : remplace la puce « Pack de cartes » et les puces « Non testé » et « Non construit »

- **Données de cartes** : construites sur le téléphone (voir la spec), plus de pack ; langues choisies dans les réglages (français puis anglais par défaut) ;
  repli sur l'anglais puis sur le nom de l'étiquette. Le lecteur de pack et `card_data_version` disparaissent.
- **Non testé sur téléphone** : l'import du fichier compact, tout ce qui touche aux images et aux noms de la nouvelle base, le téléchargeur, la mise à jour, les conflits de balayage entre la zone de ligne et la rangée d'artworks.
- **Non construit** : constructeur de base, téléchargeur, candidats multiples, détection de l'artwork exposé, repli de reconnaissance, lecture du fichier détaillé, collection sur le téléphone.

## 4. « Cartes, images et étiquettes » : remplace le tableau et la première puce

Mesures du 05/12 (14 883 images, 14 711 cartes) conservées pour mémoire : image source 163 Ko en moyenne (2 429 Mo en tout) ; réduite 168 px en WebP 80 : 11,7 Ko (175 Mo).
Le téléphone ne télécharge plus tout : les images de la liste importée d'abord (une ligne = l'artwork voulu en taille réelle, environ 2 000 lignes aujourd'hui, à mesurer),
le reste à la demande ; option « tout télécharger » dans les réglages (le propriétaire a plus de 2 Go libres). Plus de limite de taille de ZIP.
Les puces sur les 750 cartes sans étiquette et sur le repli de reconnaissance restent valables (le repli par PrintCode s'appuie sur la table complète des PrintCodes construite avec la base).

## 5. « Calendrier » (ligne Déc. 2026, colonne Mobile) : remplace « Reste : essai du pack... »

Fait : spike, stack, squelette, réglage de scène, import, correspondance, Valider, écran de résultat v1, icône, lecteur du fichier compact. Reste : spec et construction de la base de cartes, téléchargeur,
parité des artworks, retouches d'interface, licence des modèles, spec du repli de reconnaissance.

## 6. « Points à vérifier et risques » : remplace les lignes « Pack de cartes (2,0 Go) », « Version du pack et de l'export », « Entrées fusionnées » ; ajoute

| Point | Risque | Parade |
|---|---|---|
| Construction de la base sur le téléphone | `cardinfo.json` est gros ; analyse trop lente ou trop gourmande en mémoire | Lecture en flux, index écrit sur disque, construction une fois après chaque téléchargement, en arrière-plan ; à mesurer sur le Redmi |
| Taille de la base et des images | Images téléchargées en quantité (jusqu'à 2,4 Go au maximum) | Téléchargement à la demande, liste importée d'abord, option « tout télécharger », espace libre vérifié |
| Parité de l'ordre des artworks | `*N` du Desktop ne désigne pas la même image sur le téléphone (deux téléchargements de dates différentes, ordre qui change) | `ArtworkDump` + test JVM ; date de la base dans le fichier compact (demande Desktop) ; repli `[S4-78]` : nom de fichier de l'image |
| Jointure des sources (`cardinfo` et index de noms par le nom anglais) | Carte renommée ou nom avec entité HTML : noms manquants sans erreur | Compter et lister les cartes non jointes ; `misc=yes` si disponible ; repli anglais |
| Débit vers ygoprodeck | Bannissement temporaire si trop de requêtes | 5 requêtes par seconde au plus, reprise, pas de chargement d'image sans la conserver |
| Fichier compact sans origine, édition ni exemplaires possédés | Affichage plus pauvre que le JSON | Décision à prendre (voir tâche) ; retour avec le fichier détaillé |
| Ligne `null` du fichier compact (20 exemplaires dans le vrai fichier) | Carte voulue jamais reconnue | Signalée à l'import ; cause côté Desktop (`[S4-63]`) |

Règle : un fichier présent sur le téléphone est utilisé tel quel et n'est jamais redemandé tant que sa source n'a pas changé ; les réponses « introuvable » sont conservées de la même façon (sans durée).

Les lignes « Export Desktop : reste à mesurer » et « Copie possédée des lignes substandard » ne concernent plus le mobile (bouton et JSON en voie de disparition).

## 7. Constats sur le Desktop (à transmettre à la conversation Desktop)

`DataBaseUpdate.updateCache()` n'est appelée nulle part dans l'application : `cardinfo.json` n'est donc jamais rafraîchi tant qu'on ne le supprime pas. Une erreur de lecture de la révision distante annule aussi toute la mise à jour. Le sémaphore de `FileFetcher` limite la concurrence, pas le débit. Détails : `docs/spec/mobile-card-database.md`, section 11.
