# Alien Breed 3D, en Java

*[English version](README.md)*

Le jeu Amiga **Alien Breed 3D** (Team17 / Ocean, 1995) en Java, pour PC, lancé **à partir des fichiers du jeu
d'origine**. Le dépôt ne contient aucune donnée du jeu.

Le moteur suit routine par routine le code source que Team17 a publié : même logique de jeu, mêmes calculs
entiers, même ordre de dessin. jMonkeyEngine ouvre seulement la fenêtre, lit le clavier et affiche l'image que le
moteur a calculée.

## Captures d'écran

| | |
|---|---|
| ![Le menu](docs/images/menu.png) | ![Le niveau 1](docs/images/level_a.png) |
| ![Le niveau 3](docs/images/level_c.png) | ![Le niveau 4](docs/images/level_d.png) |

*Ces images sont tirées de ce portage en fonctionnement. Le nom, le titre, les graphismes et tous les éléments
d'origine d'Alien Breed 3D restent la propriété de leurs auteurs et ayants droit respectifs (Team17).*

## Les données du jeu

Le portage a besoin des **deux disquettes de la version d'origine**, que vous devez posséder. Il est développé et
testé sur les images **IPF** des disquettes d'origine non modifiées (le format de préservation de la Software
Preservation Society) ; des images ADF tirées des mêmes disquettes conviennent aussi. Les versions modifiées ou
crackées ne sont pas prises en charge.

| Disquette | Numéro SPS | Fichier IPF | Édition |
|---|---|---|---|
| Disk 1 (volume `ab3d1`, le programme) | SPS 0624 | `AlienBreed3D_Disk1of2.ipf` | 1995, Team17 / Ocean, AGA |
| Disk 2 (volume `ab3d2`, les niveaux) | SPS 0624 | `AlienBreed3D_Disk2of2.ipf` | 1995, Team17 / Ocean, AGA |

Les images peuvent être fournies en `.ipf`, `.adf`, `.adz` ou `.zip` : elles sont reconnues à leur contenu, quel
que soit leur nom. Au lancement, le lanceur d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit)
les cherche dans `-Dab3d.adf=<dossier>`, `~/.amiga-ports/ab3d/adf`, `./adf` et `../adf` ; s'il ne les trouve pas,
il propose de les **importer**. Le portage ne télécharge jamais le jeu.

Rien n'est extrait sur le disque : les disquettes sont lues en mémoire. Elles portent les seize niveaux, les sons,
les sprites, les textures et l'écran-titre ; le reste (palettes, police, modèles 3D, fiches des armes…) est lu
dans le programme de la disquette 1, aux places notées dans `src/main/resources/ab3d/abd-pk.properties`.

## Construire et lancer

```
./gradlew run                      # disquettes dans ../adf, ~/.amiga-ports/ab3d/adf, ou -Dab3d.adf=<dossier>
./gradlew jpackage                 # application autonome dans build/dist/ (-Ppackage=msi, deb ou dmg : installeur)
```

Java 17 ou plus récent. L'écran de démarrage, la lecture des disquettes et l'import viennent
d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).

Options de lancement :

| Option | Effet |
|---|---|
| `-Dab3d.res=N` (1 à 12) | finesse de la vue : 1 donne l'image d'origine (96×80), 6 le mode étendu par défaut (576×480) |
| `-Dab3d.pace=N` (1 à 15) | cinquantièmes de seconde entre deux mises à jour du monde (3 par défaut) |

## Manuel

### Le but

Vous êtes un marine largué dans une base envahie. Chaque niveau se termine quand vous atteignez **la salle de
sortie** ; il n'y a pas d'autre condition, ni nombre d'ennemis à abattre. Le niveau suivant donne un **mot de
passe**, inscrit sur la ligne PASSWORD du menu ; mourir ne fait rien gagner.

### Le menu

- **PLAY GAME** lance le niveau courant.
- **PASSWORD** : taper un mot de passe pour reprendre plus loin.
- **CONTROL OPTIONS** : changer les touches.
- **GRAPHICS** : **EXTENDED** (vue six fois plus fine) ou **ORIGINAL** (l'image d'origine, au pixel près). Le
  choix est retenu, et le jeu se déroule exactement pareil dans les deux cas.

### Les commandes

Ce sont celles du jeu d'origine, reconfigurables dans CONTROL OPTIONS.

| Touche | Action |
|---|---|
| Flèches ← → | tourner |
| Flèches ↑ ↓ | avancer, reculer |
| `.` `/` | pas de côté |
| Maj droite | courir |
| Alt droit | tirer |
| Espace | ouvrir une porte, appeler un ascenseur, actionner un interrupteur |
| `D` | s'accroupir |
| `L` | regarder derrière soi |
| `1` à `5` | choisir l'arme |

Le marine a de l'élan : il accélère, glisse un peu à l'arrêt et tourne avec un temps de retard.

### Les portes

Il y a deux sortes de portes dans les niveaux :

- **les portes automatiques** s'ouvrent dès qu'on marche dedans ;
- **les autres** s'ouvrent avec **Espace**, en se tenant **contre** la porte. Il faut être en train de pousser
  dedans, ou juste après : appuyer sur Espace à un pas de distance ne fait rien.

Certaines portes sont **verrouillées** : elles ne s'ouvrent qu'une fois la bonne **clé** ramassée, ou le bon
**interrupteur** actionné (Espace, tout près de l'interrupteur). Les icônes des clés possédées s'allument dans le
bandeau. Les **ascenseurs** s'appellent et se prennent de la même façon que les portes.

### Les armes

| Touche | Arme |
|---|---|
| `1` | fusil à impulsion |
| `2` | fusil à pompe |
| `3` | fusil à plasma |
| `4` | lance-grenades |
| `5` | lance-roquettes |

Les armes et leurs munitions se ramassent dans les niveaux. La visée en hauteur est automatique : le tir monte
ou descend vers l'ennemi qu'on a devant soi. Grenades et roquettes explosent et leur souffle blesse tout ce
qu'il atteint ; les barils explosent aussi quand on leur tire dessus.

### Le bandeau

Il montre l'énergie, les munitions de l'arme en main et les clés. Les trousses de soin rendent de l'énergie, les
chargeurs des munitions.

### Les ennemis

Aliens, marines mutants, créatures volantes, vers, arbres qui sèment des yeux, conduites de gaz enflammées,
robot… Un ennemi qui ne vous a pas encore vu rôde ; une fois repéré, il vous poursuit, mord ou tire. Les murs et
les marches arrêtent leur regard comme leurs tirs.

## Organisation du code

Le code du jeu (`src/main/java/ab3d`) suit le découpage des sources d'origine : une classe par routine ou par
fichier source, sous le nom de la routine qu'elle reprend, et du Java ordinaire (ni registres ni émulation du
processeur).

| Paquet | Contenu | Sources d'origine correspondantes |
|---|---|---|
| `ab3d` | `Ab3dGame` : boucle principale, interruption des cinquantièmes de seconde, fenêtre | `jg.s`, `plr1control.s` |
| `ab3d.data` | lecture des disquettes et des données : niveaux (`Level`, `Zone`, `FloorLine`, `ZoneGraph`), textures, sprites, modèles 3D, sons, modules, menus, tables du programme | `loadlevel.s`, `loadfromdisk.s`, `wallchunk.s`, `controlloop.s`, `defs.s` |
| `ab3d.engine` | le moteur : rendu (`WallDraw`, `FloorDraw`, `BitMapObj`, `PolyObj`, `PointRotation`, `OrderZones`), déplacement et collisions (`MoveObject`, `Collision`), objets et ennemis (`ObjectHandler`, `Enemy`, `AlienControl`, `Robot`, `Bullets`, `PlayerShot`), portes, ascenseurs, interrupteurs, lumières, son | `objectmove`, `orderzones`, `aliencontrol.s`, `normalalien.s`, `robot.s`, `halfworm.s`, `tree.s`, `bigredthing.s`, `playershoot.s`, `anims`, le fichier de rendu inclus par `jg.s` |
| `ab3d.game` | le joueur et la partie : `Player` (contrôles, élan), `Shell` et `OptionScreen` (menu), `Password`, `Hud` (bandeau), `ModPlayer` (musique) | `plr1control.s`, `controlloop.s`, `titlecop.s`, `jg.s` |
| `ab3d.render` | conversion de l'image du moteur vers l'écran | `chunkyconvert.s` |

`HdView`, dans `ab3d.engine`, calcule la vue en mode étendu à partir de la même géométrie que le rendu d'origine ;
en mode ORIGINAL, ce sont les routines d'origine qui dessinent.

Le reste du dépôt n'est pas livré avec le jeu :

- `src/tools/java` : programmes de vérification, sans fenêtre (`./gradlew tool -Ptool=<Nom>`), qui comparent le
  portage aux sources et rejouent les seize niveaux ;
- `src/oracle/java` : outils de développement qui font tourner le jeu d'origine pour comparer son comportement à
  celui du portage ;
- `docs/` : [notes techniques](docs/NOTES.md), [audit](docs/AUDIT.md) des écarts avec l'original,
  [plan](docs/PLAN.md) de travail.

Les tables du jeu (fiches des armes, animations, touches, noms des niveaux, palettes…) ne sont pas recopiées
dans le dépôt : elles sont lues dans le programme de la disquette du joueur.

## Ce qui manque

Le mode deux joueurs, et le grand alien (`biguglyalien.s`), présent dans les sources mais qu'aucun niveau ne fait
apparaître. La musique de fond ne joue pas, comme dans le jeu d'origine ; seuls les jingles de fin de niveau
sonnent.

## Mentions légales et données du jeu

### Implémentation indépendante du moteur

Ce projet est une réimplémentation indépendante du moteur d'*Alien Breed 3D*, conçue pour reproduire le
comportement du jeu d'origine sur les plateformes modernes.

Le moteur a été écrit à partir du code source d'origine (assembleur 68000), publié avec celui d'*Alien Breed 3D
II* et repris dans [mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg). Ce code source n'est pas inclus dans
ce dépôt, et le portage n'inclut ni ne redistribue les exécutables du jeu d'origine.

### Fichiers du jeu d'origine

Ce projet nécessite des fichiers du jeu d'origine pour fonctionner.

**Les fichiers du jeu d'origine ne sont pas inclus dans ce projet.**

Chaque utilisateur doit se procurer et fournir ses propres fichiers de jeu auprès d'une source légalement
autorisée. Avant de télécharger ou d'utiliser ce moteur, l'utilisateur doit confirmer qu'il possède une copie du
jeu d'origine obtenue légalement.

Le portage est développé et testé uniquement sur des images de préservation de la version d'origine non modifiée
(images IPF de la Software Preservation Society, avec leur numéro SPS officiel). Il ne repose sur aucune version
crackée ou modifiée du jeu, et ne les prend pas en charge.

Ni le dépôt ni le paquet PC ne contiennent de données du jeu, et le portage ne les télécharge jamais. Les tables
que le programme d'origine contenait sont lues sur la disquette du joueur ; le dépôt ne note que leur position
(`abd-pk.properties`), sans aucun de leurs octets.

Eloane Studio n'héberge, ne distribue ni ne fournit de copies non autorisées de données de jeu protégées par le
droit d'auteur.

### Captures d'écran

Les captures d'écran de ce README sont tirées de ce portage en fonctionnement, seulement pour illustrer le
projet. Le nom, le titre, les graphismes et tous les éléments d'origine du jeu qui y figurent restent la
propriété de leurs auteurs et ayants droit respectifs.

### Droits d'auteur et marques

Les noms, marques, graphismes, musiques et autres éléments propriétaires d'*Alien Breed 3D* restent la propriété
de leurs titulaires respectifs (Team17).

Ce projet est une implémentation indépendante et non officielle ; il n'est ni affilié, ni approuvé, ni soutenu
par les développeurs ou les éditeurs du jeu d'origine.

Ce projet est strictement non commercial. Si un ayant droit souhaite son retrait, il suffit d'ouvrir une *issue*
ou de contacter l'auteur.

### Préservation

Ce projet a pour but de préserver le comportement technique et l'expérience de jeu des jeux vidéo classiques,
tout en les rendant accessibles sur les systèmes modernes.

Le moteur est fourni à des fins de compatibilité, de préservation et d'éducation.

## Crédits

Jeu d'origine : **Team17** (1995), Andy Clitheroe et al. Sources de référence :
[mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg). Version Java : **Guillaume Monet**,
[Eloane Studio](https://studio.eloane.fr/). Écran de démarrage et lecture des données :
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).
