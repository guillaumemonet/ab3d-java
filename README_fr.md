# Alien Breed 3D — portage Java

*[English version](README.md)*

Portage en Java du moteur d'**Alien Breed 3D** (Team17, 1995), transcrit
ligne à ligne depuis l'assembleur 68000 d'origine.

![Le niveau 4](docs/images/level_d.png)

Le rendu est un rasteriseur logiciel qui reproduit l'arithmétique du 68000 :
mêmes divisions entières, mêmes débordements, même ordre de dessin.
jMonkeyEngine n'ouvre que la fenêtre, lit le clavier et affiche une texture ;
il ne dessine rien lui-même. Les données du jeu d'origine sont lues telles
quelles à l'exécution — aucune conversion hors ligne.

| | |
|---|---|
| ![Le menu](docs/images/menu.png) | ![Le niveau 1](docs/images/level_a.png) |

## Ce qui tourne

Écran-titre en fondu, menu avec mot de passe et reconfiguration des touches,
rendu logiciel complet (murs, sols, plafonds, sprites, arme en main, fond de
ciel, eau), bandeau et jauges, portes, ascenseurs, interrupteurs, clés et
conditions, ramassages, tous les ennemis que posent les seize niveaux — qui
rôdent, repèrent, poursuivent, mordent, tirent, sèment ou crachent du feu —, six
armes dont trois à projectiles, explosions avec souffle et éclats, barils, le son, la fin de niveau avec son mot de passe, et le
lecteur de modules ProTracker.

Un niveau se termine quand le joueur entre dans une salle précise — `ENDZONES`
en donne une par niveau, et c'est là toute la condition de victoire. Gagner
ajoute un au niveau maximum et écrit le mot de passe suivant sur la ligne du
menu ; perdre laisse cette ligne intacte, ce qui interdit de gagner un mot de
passe en mourant.

## Faire tourner

Il faut **les deux disquettes du jeu d'origine**, et rien d'autre.

Le portage est développé et testé sur les images **IPF** des disquettes d'origine non modifiées, le format de
préservation de la Software Preservation Society ; des images ADF tirées des mêmes disquettes conviennent aussi.
Les versions modifiées ou crackées ne sont pas prises en charge.

| Disquette | Numéro SPS | Fichier IPF | Édition |
|---|---|---|---|
| Disk 1 (volume `ab3d1`, l'exécutable) | SPS 0624 | `AlienBreed3D_Disk1of2.ipf` | 1995, Team17 / Ocean, AGA |
| Disk 2 (volume `ab3d2`, les niveaux) | SPS 0624 | `AlienBreed3D_Disk2of2.ipf` | 1995, Team17 / Ocean, AGA |

Les images peuvent être fournies en `.ipf`, `.adf`, `.adz` ou `.zip` : elles sont reconnues à leur contenu
(`config_adf.json`), quel que soit leur nom. Au lancement, le lanceur d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit)
les cherche dans `-Dab3d.adf=<dossier>`, `~/.amiga-ports/ab3d/adf`, `./adf` et `../adf` ; s'il ne les trouve pas,
il propose de les **importer**. Le portage ne télécharge jamais le jeu.

Rien n'est extrait sur le disque : les deux disquettes sont montées en mémoire et lues comme un dossier. Elles
portent les seize niveaux, les sons, les feuilles de sprites, les textures des murs, les carreaux du sol et
l'écran-titre. Le reste — table des sinus, fond de ciel, bandeau et ses bordures, police du menu, palettes,
tables d'ombrage et d'eau, icônes des clés, jingles, et les dix modèles 3D — n'a jamais été sur une disquette en
fichier séparé : l'exécutable l'avait compilé en lui. Le portage le relit dans cet exécutable (`abd.pk`,
compacté en Crunch-Mania, dépacké par le kit) ; où se trouve chaque table est noté dans
`src/main/resources/ab3d/abd-pk.properties`.

L'arbre des sources publié par Team17 n'est pas nécessaire pour jouer, et le jeu ne le lit jamais. Il ne sert
qu'aux contrôles de conformité, qui comparent le portage à l'assembleur ; les tâches d'outils le désignent par
`-Dab3d.root` (par défaut `../ab3d-rtg`).

Depuis un checkout :

```
./gradlew run                      # disquettes dans ../adf, ~/.amiga-ports/ab3d/adf, ou -Dab3d.adf=<dossier>
```

### Résolution

La dernière ligne du menu principal, **GRAPHICS**, choisit entre **EXTENDED** et
**ORIGINAL** ; le choix est retenu. Extended calcule la vue à 576×480, six fois
plus fin que les 96×80 de l'original ; original rend son image, au pixel près.
`-Dab3d.res=N` (de 1 à 12) change ce facteur, et décide alors lequel des deux
est actif au lancement (1 pour l'original). Le jeu se déroule exactement pareil dans les deux cas.
L'image suit la taille de la fenêtre ; agrandie en plein écran, N = 8 ou plus
profite des pixels en plus.

### Cadence

L'original fait avancer ennemis, tirs et explosions une fois par image dessinée,
et il en dessinait une tous les quelques cinquantièmes de seconde. Le portage le
fait tous les trois cinquantièmes, et montre les choses en chemin entre deux.
`-Dab3d.pace=N` (de 1 à 15) change cette durée.

### Application autonome

```
gradle jpackage
```

produit dans `build/dist/` une application avec sa propre JVM, qui n'exige rien
d'installé. Au premier lancement, le lanceur du kit cherche les deux disquettes
et propose de les importer ; elles sont rangées dans `~/.amiga-ports/ab3d/adf`
et les lancements suivants démarrent directement.

`-Ppackage=msi` (ou `deb`, `dmg`) produit un installeur natif à la place, si les
outils correspondants sont présents.

### Commandes

Ce sont celles de `CONTROLBUFFER`, pas un schéma moderne, et elles sont
reconfigurables depuis **CONTROL OPTIONS**.

| Touche | Action |
|---|---|
| Flèches ← → | tourner |
| Flèches ↑ ↓ | avancer, reculer |
| `.` `/` | pas de côté |
| Maj droite | courir |
| Alt droit | tirer |
| Espace | portes, ascenseurs, interrupteurs |
| `D` | s'accroupir |
| `L` | regarder derrière |
| `1`–`5` | fusil à impulsion, à pompe, plasma, grenades, roquettes |

Le joueur a l'inertie de l'original : `PLR1_keyboard_control` tourne dans
l'interruption verticale, cinquante fois par seconde, où les touches poussent
une vitesse qui perd un huitième d'elle-même à chaque tic — on accélère, on
glisse, on tourne avec du jeu. La boucle principale prend ce qui s'est
accumulé et le fait passer dans les murs ; une image sans tic ne fait que
redessiner, et les autres donnent leur nombre de tics comme `TempFrames`. Une
porte s'ouvre quand on tape Espace pendant que le joueur la touche, c'est-à-dire
en marchant dedans ou dans le court élan qui suit.

Pour changer de niveau, **PASSWORD** dans le menu. Les disquettes portent les
**seize** niveaux, et tous se chargent :

| | | | |
|---|---|---|---|
| 1 The Gate `KLLKFFFFFFFFFFFF` | 2 Storage Bay `KOLKFNFFFFFFFFFF` | 3 Sewer Network `OKLKFHFFFFFFFFFF` | 4 The Courtyard `KPLKFPFFFFFFFFFF` |
| 5 System Purge `PLOPNFFFFFFFFFFF` | 6 The Mines `POOPNNFFFFFFFFFF` | 7 The Furnace `KKLKNHFFFFFFFFFF` | 8 Test Arena Gamma `PPOPNPFFFFFFFFFF` |
| 9 Surface Zone `LLLKHFFFFFFFFFFF` | 10 Training Area `LOLKHNFFFFFFFFFF` | 11 Admin Block `PKLKHHFFFFFFFFFF` | 12 The Pit `LPLKHPFFFFFFFFFF` |
| 13 Strata `OLLKPFFFFFFFFFFF` | 14 Reactor Core `OOLKPNFFFFFFFFFF` | 15 Cooling Tower `LKLKPHFFFFFFFFFF` | 16 Command Centre `OPLKPPFFFFFFFFFF` |

![Le niveau 3](docs/images/level_c.png)

## Le build visé

Le main est **`source/jg.s`**, pas `master.s`. La distinction a compté : sur
les 778 routines que les deux fichiers partagent, 183 diffèrent, et une
quarantaine touchaient au portage — décalages de tuiles, tests de bits contre
comparaisons, sol de Gouraud présent dans l'un et absent de l'autre. Tout ce qui
est transcrit vient de l'arbre d'inclusion de `jg.s`.

## Comment le code est écrit

Chaque routine porte le nom de son original et cite les instructions qui
décident quelque chose, mais le code est du Java ordinaire : pas de registres,
pas d'émulation du processeur. Il n'en reste que l'arithmétique dont l'image
dépend, dans `Fixed` — surtout la division, qui rend le dividende tel quel en
cas de débordement.

`Engine` parcourt les pièces et décide quoi dessiner. À la résolution d'origine,
ce sont `WallDraw`, `FloorDraw`, `BitMapObj` et `PolyObj` qui dessinent, avec les
arrondis de l'original ; au-dessus, c'est `HdView`, qui calcule chaque pixel
depuis la géométrie. `HdCheck` compare les deux sur tous les niveaux.

`GoldenRun` joue les seize niveaux depuis une graine fixe et écrit des sommes de
contrôle de l'image et du jeu : deux versions qui donnent le même fichier
dessinent et jouent pareil. C'est le contrôle à passer avant et après toute
réécriture.

Les tables ne sont pas recopiées à la main, et aucune n'est gardée dans le
dépôt : elles sont **lues dans l'exécutable livré**. Fiches et animations des
armes, table des collisions, animations des tirs, écrans du menu, noms des
niveaux, noms des sons, touches par défaut et noms des touches, salles de fin,
tables d'images et palettes des sprites — chacune est à une place notée dans
`abd-pk.properties`, et les pointeurs qui les relient sont suivis grâce à la
table de relocation de l'exécutable lui-même.

`TableCheck` relit chacune dans l'assembleur (`AsmTables`, un outil de
développement) et compare. Elles concordent, à deux exceptions connues où le jeu
livré n'est pas ce que les sources publiées assemblent : l'écran des crédits a
une ligne de plus, et la palette du monstre absent du jeu diffère. Le portage
suit le jeu livré.

Deux choses de plus sont **calculées au lieu d'être lues**, et chacune a son
contrôle qui la tient à l'octet près contre le fichier d'origine :

| ce qui n'est plus livré | la règle | le contrôle |
| --- | --- | --- |
| `xtocopx` (192 o) | `(colonne + colonne/32) × 4` — la copper list saute une paire `$106` toutes les 32 couleurs | `BuiltTableCheck` |
| `iterfile` (2 Ko) | la plus petite puissance de deux ≥ n, et son masque | `BuiltTableCheck` |

`ShadeCheck` garde aussi la règle que suivent les quatorze rangées sombres des
palettes de sprites (`v × (15 − nuance) / 15`, la dernière au noir) : 6 720
échantillons et **aucun ne contredit un autre**. Le jeu n'en a plus besoin — les
palettes sont lues entières dans l'exécutable — mais elle dit comment elles ont
été faites.

## Les contrôles de conformité

`src/tools/java/ab3d/tools/` (un jeu de sources à part, non livré avec le jeu) contient une cinquantaine de programmes qui vérifient
le portage contre la source, sans ouvrir de fenêtre :

```
gradle tool -Ptool=EnemyCheck
gradle tool -Ptool=PasswordCheck
```

Ils cherchent des accords entre deux endroits écrits séparément. Les douze
touches par défaut existent deux fois dans l'original — comme octets dans
`CONTROLBUFFER` et comme libellés imprimés sur l'écran des contrôles — et les
douze concordent. Les huit listes d'animation d'armes font chacune exactement un
de plus que le compte annoncé ailleurs dans la table. Vingt-sept des vingt-huit
échantillons ont la longueur que la table leur donne.

Le même travail a servi à savoir quoi **ne pas** porter : il n'y a aucun mur
transparent dans les seize niveaux ; le visage animé du bandeau a ses données
commentées et sa routine jamais appelée.

Il a aussi servi à se tromper, et c'est instructif. Le recensement des ennemis
ne regardait que les quatre premiers niveaux, et concluait que six types sur
douze n'étaient posés nulle part. Sur les seize, `EnemyCensus` en trouve
onze : 49 vers, 34 conduites de gaz, 10 arbres, un robot (niveau 8) et la
grosse chose rouge, seule, au bout du niveau 16. Seul l'œil n'est jamais posé —
ce sont les arbres qui le sèment.

Les contrôles de `tools/` prennent donc désormais par défaut tous les niveaux
des disquettes (`Levels.all()`). Repassés sur les seize, ils tiennent : aucun
point ne sort de sa salle, les 40 clés se ramassent et ouvrent chacune une
porte, chaque condition qu'une porte attend sans qu'un interrupteur la donne est
un bit de clé — le niveau 16 attend le bit 3, et c'est la grosse chose rouge
qui le donne en mourant. Trois contrôles se trompaient eux-mêmes et ont été
corrigés : l'un mettait toujours le joueur au rez-de-chaussée (une clé du
niveau 8 est à l'étage), un autre ignorait l'armure des nouveaux ennemis, le
troisième lisait la taille d'un enregistrement de sol avant qu'elle soit
renseignée. Une seule bizarrerie vient des données : au niveau 12, dix listes
de découpage nomment le point 0, que la salle ne fait pas tourner — l'original
lit alors une position restée de l'image précédente, et le portage aussi.

### Les ennemis des niveaux 5 à 16

| type | fichier | ce qu'il fait |
| --- | --- | --- |
| 13 ver | `halfworm.s` | se tourne vers le joueur sans bouger, quatre tirs de plasma depuis sa gueule (`SHOTOFFMULT` 700), une armure qui divise chaque coup par quatre ; laisse toujours son corps |
| 16 arbre | `tree.s` | ne tire pas : prend un enregistrement libre de `OtherNastyData` et y fait naître un œil ; les coups de moins de quatre ne comptent pas mais s'additionnent ; disparaît à sa mort |
| 17 œil | `EyeBall.s` | `FlyingScalyBall.s` dessiné depuis la planche de l'arbre ; éclate en dix morceaux quoi qu'il arrive |
| 14 grosse chose rouge | `bigredthing.s` | roquettes deux par deux depuis son bras ; tuée, elle **devient une clé** (condition bit 3) dans son propre enregistrement |
| 20 conduite de gaz | `anims` | ni vue ni blessable : cinq bouffées de flamme à dix images d'écart, puis le repos que `ObjTimer` donne à chaque conduite |
| 6 robot | `robot.s` | un modèle 3D qui garde un cap et braque vers lui, grenades par deux face au joueur, armure de quatre bits ; explose et devient une clé |

`OtherNastyData` est une troisième réserve de vingt enregistrements que l'en-tête
du niveau ne nomme pas : `jg.s` la trouve par `add.l #64*20,a2` après les tirs
ennemis. `PoolProbe` montre qu'elle est, dans les seize niveaux, à l'intérieur de
la liste d'objets, juste avant les deux joueurs. `NewEnemyCheck` fait vivre
chacun de ces types devant le joueur et vérifie ce qu'il laisse en mourant.

## Les bizarreries de l'original, gardées et signalées

Le code note ce qu'il trouve plutôt que de le lisser.

- `CALCPASSWORD` teste quatre armes avec quatre `sne d0` de suite, et `sne`
  écrit l'octet entier : chaque test efface le précédent. Un mot de passe donné
  par le jeu ne peut jamais restituer plus que la dernière arme, alors que
  `GETSTATS` en relit quatre.
- `ComputeBlast` écrit `add.w 32,d3` sans `#` : lu à la lettre, c'est le mot à
  l'adresse absolue 32, `$00F8` sur une machine dont la ROM est en `$F80000`, et
  l'atténuation du souffle disparaît : pleine force jusqu'au bord. Le portage fait
  de même.
- Le bloc qui calcule la hauteur au franchissement d'une ligne soustrait `a4`,
  qui est le pointeur de la zone de destination depuis le haut de la boucle.
- La musique de fond ne démarre jamais : la boucle n'appelle le lecteur que si
  l'octet 3 de `Prefsfile` vaut `'b'`, et il s'assemble à `'k4nx'`. Les deux
  jingles de fin de niveau ne sont pas conditionnés, et sont donc la seule
  musique que ce build joue.

## Ce que le jeu montrait de travers, et pourquoi

Une partie jouée de bout en bout a montré quatre défauts que les contrôles ne
voyaient pas. `FlickerHunt` fait maintenant marcher le joueur dans un niveau et
signale les images qui jurent avec leurs voisines.

- **Les murs vus de biais en peigne.** `CalcAndDraw` lit la luminosité d'une
  extrémité par `sub.w #300,d5 / ext.w d5` : l'octet bas seulement. La
  subdivision fait la moyenne de la colonne de texture et de la luminosité en
  un seul mot long, si bien qu'une somme de colonnes impaire laisse tomber son
  bit dans le bit quinze de la luminosité ; le `ext.w` le jette. Le portage
  avait la soustraction sans le `ext.w`, et le dégradé faisait le tour du
  nuancier toutes les deux ou trois colonnes.
- **L'écran qui disparaît une image.** Un point presque à la hauteur de l'œil
  et loin sur le côté fait déborder `divs` ; le 68000 laisse alors le dividende
  tel quel, la colonne devient un reste sans rapport, et le mur qui y touche est
  jeté entier. **L'original le fait aussi** ; le portage pousse désormais la
  colonne du côté où est le point (`PointRotation.CLAMP_OVERFLOW`).
- **Les barils blancs.** `BARREL.pal` s'appelle `barrel.pal-0` dans l'arbre
  source, et une couleur absente s'écrivait `$fff`.
- **Les ennemis qui ne meurent pas.** `Collision` n'était pas portée : rien ne
  tenait un alien à distance, et à moins de quatre-vingts unités la visée
  l'écarte (l'écart de hauteur sur quarante-quatre dépasse le double de la
  distance). Il venait mordre là où on ne pouvait pas le toucher. Avec
  `Collision`, une salle de quatre aliens tombe en douze tirs, tous au but, au
  lieu de quatre-vingts tirs pour deux touches. Les ennemis prenaient aussi
  leurs marches avec la hauteur du joueur au lieu de la leur.

- **Des murs aux mauvaises textures, un peu partout.** La table des textures
  de murs n'était connue que pour ses six premières entrées, celles que
  `master.s` déclare ; les suivantes avaient été devinées d'après les fichiers
  assez grands pour les bandes que les niveaux demandent. Or `jg.s` inclut
  `wallchunk.s`, qui donne la liste entière : quatre devinettes étaient fausses
  (6, 8, 9 et 13), et une texture de la mauvaise taille sort en bouillie.
- **Le mouvement saccadé.** Le jeu avance cinquante fois par seconde, l'écran
  en affiche soixante : une image sur six ne bougeait pas. L'affichage place
  maintenant l'œil entre les deux derniers tics ; tout ce qui décide de quelque
  chose garde les positions des tics.
- **Le rectangle rayé multicolore (indicateurs de clé), l'eau, le menu.**
  L'exécutable de la disquette un, `abd.pk`, comparé octet par octet aux
  sources une fois décompressé, contient les mêmes modèles et presque les mêmes
  tables, sauf trois : `Texturemaps` (les textures des objets 3D ; celle des
  sources est une version antérieure, bruitée, et le boîtier des indicateurs y
  est une bouillie rayée), `brightentab` (le jeu a celle que les sources
  appellent `oldbrightenfile`, des couleurs douze bits ; `brightenfile` est une
  table d'octets d'une autre version, et lue en mots elle teintait l'eau
  n'importe comment) et `optcop` (le texte du menu est doré dans le jeu, gris
  dans les sources). `data/ShippedExe` transcrit le décompresseur de
  l'exécutable et y lit ces trois tables ; `tools/ShippedExeCheck` vérifie que
  leurs voisines sont bien identiques aux fichiers des sources, ce qui garantit
  les adresses. Sans la disquette, le portage retombe sur les sources et le dit.
- **Les objets 3D qui flottent, le fusil à pompe trop haut.** Le centre
  horizontal d'un modèle se lit dans `ObjRotated` au long de l'octet quatre (x
  déjà multiplié par 128) ; le portage prenait le mot de l'octet zéro (x brut),
  si bien que chaque modèle se dessinait presque au milieu de la vue au lieu
  d'être sur son mur. Et `GUNYOFFS` avait été recopié avec un zéro pour le
  fusil à pompe au lieu de vingt : il est désormais lu dans `jg.s`.

Et deux tremblements venaient du glissement contre les murs : pressé dans un
coin, le joueur était renvoyé en arrière une image sur deux. Un déplacement qui
finit derrière son point de départ est désormais refusé
(`Player.REFUSE_BACKSLIDE`), comme l'est déjà celui qui sort de toute salle.

Les tirs et les explosions, eux, étaient invisibles : un objet était jugé en jeu
ou non une seule fois, au chargement du niveau, et un tir ne l'est pas encore à ce
moment-là. L'explosion et les deux marines suivants empruntent en outre les images
d'un autre sprite, mais ont leur propre palette.

Les combats aussi sonnaient faux : les ennemis voyaient à travers murs et marches,
tous avançaient en tirant alors que deux espèces seulement le font, les volants
marchaient, et une grenade en fin de vie disparaissait au lieu d'exploser. Les
armes instantanées marquent désormais leur impact, les explosions projettent leurs
boules de feu et éclairent les salles, les murs les arrêtent, et les ennemis visent
devant le joueur. `CombatCheck` surveille tout cela.

Enfin, les aliens rouges ne mordaient pas et échappaient à la visée : la liste des
salles visibles était lue dans la mauvaise table, un ennemi ne voyait donc le joueur
que depuis la même salle, et ce qui n'a pas vu le joueur n'attaque pas et n'est pas
visé. Et trois tests de `MoveObject` oubliaient l'écart au mur : le bout de chaque
mur dépassait et accrochait ce qui passait la porte voisine.

## Ce qui manque

Le mode deux joueurs, et le grand alien laid (`BigUglyAlien.s`), inclus mais
qu'aucun type ne fait appeler.

Trois écarts assumés subsistent dans le moteur, tous commentés à l'endroit
où ils sont : un refus de déplacement qui n'existe pas dans l'original, parce que
le glissement transcrit laisse un résidu que le sien n'a pas ; les ennemis qui tirent sans avancer, qui gardent la salle où
ils sont — l'original appelle `MoveObject`, remet l'ancienne position, mais
garde la salle d'arrivée ; et `FindCloseRoom` (`CloseRoom`), qui choisit dans
quelle salle dessiner un grand sprite à cheval sur deux, et qui lance sa seconde
sonde depuis la salle de la créature et non depuis celle où la première s'est
arrêtée.

## Mentions légales et données du jeu

### Implémentation indépendante du moteur

Ce projet est une réimplémentation indépendante du moteur d'*Alien Breed 3D*, conçue pour reproduire le comportement du jeu d'origine sur les plateformes modernes.

Le moteur a été développé à partir du code source d'origine (assembleur 68000), publié avec celui d'*Alien Breed 3D II* et repris dans [mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg), par analyse technique et tests de compatibilité. Ce code source n'est pas inclus dans ce dépôt.

### Fichiers du jeu d'origine

Ce projet nécessite des fichiers du jeu d'origine, les deux disquettes Amiga (images IPF de la SPS, ou ADF tirées des mêmes disquettes), pour fonctionner.

**Les fichiers du jeu d'origine ne sont pas inclus dans ce projet.** Les niveaux, les sons, les sprites et les textures n'y sont pas : il faut posséder une copie d'Alien Breed 3D pour faire tourner ce portage.

Chaque utilisateur doit se procurer et fournir ses propres fichiers de jeu auprès d'une source légalement autorisée. Avant de télécharger ou d'utiliser ce moteur, l'utilisateur doit confirmer qu'il possède une copie du jeu d'origine obtenue légalement.

Les tables que l'exécutable Amiga avait compilées en lui sont lues dans l'exécutable de la disquette du joueur (`abd.pk`) ; le dépôt ne note que leur position (`abd-pk.properties`), sans aucun de leurs octets.

Eloane Studio n'héberge, ne distribue ni ne fournit de copies non autorisées de données de jeu protégées par le droit d'auteur.

### Droits d'auteur et marques

Les noms, marques, graphismes, musiques et autres éléments propriétaires d'*Alien Breed 3D* restent la propriété de leurs titulaires respectifs (Team17).

Ce projet est une implémentation indépendante et non officielle ; il n'est ni affilié, ni approuvé, ni soutenu par les développeurs ou les éditeurs du jeu d'origine.

### Préservation

Ce projet a pour but de préserver le comportement technique et l'expérience de jeu des jeux vidéo classiques, tout en les rendant accessibles sur les systèmes modernes.

Le moteur est fourni à des fins de compatibilité, de préservation et d'éducation.

### Licence et crédits

Le code de ce dépôt est publié tel quel. Projet **non commercial**, à but d'étude et de préservation. Moteur d'origine : Team17 (Andy Clitheroe et al.). Sources de référence : [mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg). Portage Java : **Guillaume Monet**.
