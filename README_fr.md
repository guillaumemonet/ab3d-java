# Alien Breed 3D, en Java

*[English version](README.md)*

Le jeu Amiga **Alien Breed 3D** (Team17 / Ocean, 1995) en Java, pour PC, lancé **à partir des fichiers du jeu
d'origine**. Le dépôt ne contient aucune donnée du jeu.

Le moteur suit routine par routine le code source que Team17 a publié en 1997 (voir
[Origine des sources](#origine-des-sources)) : même logique de jeu, mêmes calculs entiers, même ordre de dessin.
L'image est calculée par le moteur lui-même ; la fenêtre d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit)
(LWJGL) l'affiche, calée sur l'écran à 50 images par seconde, et lit le clavier.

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

Le jeu est de nouveau vendu par Team17 dans l'**Alien Breed 35th Anniversary Collection** (2026, Steam et autres
boutiques) ; on peut aussi utiliser des disquettes d'origine d'occasion.

Rien n'est extrait sur le disque : les disquettes sont lues en mémoire. Elles portent les seize niveaux, les sons,
les sprites, les textures et l'écran-titre ; le reste (palettes, police, modèles 3D, fiches des armes…) est lu
dans le programme de la disquette 1, aux places notées dans `src/main/resources/ab3d/abd-pk.properties`.

## Construire et lancer

```
./gradlew run                      # disquettes dans ../adf, ~/.amiga-ports/ab3d/adf, ou -Dab3d.adf=<dossier>
./gradlew jpackage                 # application autonome dans build/dist/ (-Ppackage=msi, deb ou dmg : installeur)
```

Java 21. L'écran de démarrage, la lecture des disquettes, l'import et la fenêtre viennent
d'[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit). Dans la fenêtre : **F11** (ou Alt+Entrée)
pour le plein écran, **F12** pour changer de rendu (net, lissé, scanlines, CRT).

Options de lancement :

| Option | Effet |
|---|---|
| `-Dab3d.res=N` (1 à 12) | finesse de la vue : 1 donne l'image d'origine (96×80), 6 le mode étendu par défaut (576×480) |
| `-Dab3d.pace=N` (1 à 15) | cinquantièmes de seconde entre deux passages de la boucle du jeu (3 par défaut) |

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
| `ab3d` | `Ab3dGame` : boucle principale, interruption des cinquantièmes de seconde, branchement sur la fenêtre du kit | `jg.s`, `plr1control.s` |
| `ab3d.data` | lecture des disquettes et des données : niveaux (`Level`, `Zone`, `FloorLine`, `ZoneGraph`), textures, sprites, modèles 3D, sons, modules, menus, tables du programme | `loadlevel.s`, `loadfromdisk.s`, `wallchunk.s`, `controlloop.s`, `defs.s` |
| `ab3d.engine` | le moteur : rendu (`WallDraw`, `FloorDraw`, `BitMapObj`, `PolyObj`, `PointRotation`, `OrderZones`), déplacement et collisions (`MoveObject`, `Collision`), objets et ennemis (`ObjectHandler`, `Enemy`, `AlienControl`, `Robot`, `Bullets`, `PlayerShot`), portes, ascenseurs, interrupteurs, lumières, son | `objectmove`, `orderzones`, `aliencontrol.s`, `normalalien.s`, `robot.s`, `halfworm.s`, `tree.s`, `bigredthing.s`, `playershoot.s`, `anims`, le fichier de rendu inclus par `jg.s` |
| `ab3d.game` | le joueur et la partie : `Player` (contrôles, élan), `Shell` et `OptionScreen` (menu), `Password`, `Hud` (bandeau), `ModPlayer` (musique) | `plr1control.s`, `controlloop.s`, `titlecop.s`, `jg.s` |
| `ab3d.render` | conversion de l'image du moteur | `chunkyconvert.s` |

`HdView`, dans `ab3d.engine`, calcule la vue en mode étendu à partir de la même géométrie que le rendu d'origine ;
en mode ORIGINAL, ce sont les routines d'origine qui dessinent.

Les tables du jeu (fiches des armes, animations, touches, noms des niveaux, palettes…) ne sont pas recopiées
dans le dépôt : elles sont lues dans le programme de la disquette du joueur.

## Origine des sources

Le code source d'Alien Breed 3D (assembleur 68000, écrit par Andy Clitheroe chez Team17) a été publié par Team17
en **mars 1997** sur le CD de couverture du magazine **Amiga Format** (AFCD11, numéro 95), dans l'archive des
sources d'*Alien Breed 3D II*. Le texte qui accompagnait le CD le présentait ainsi : *« the code's freeware […]
the only thing you can't do with it is release your own commercial game based on this code »*.

Ces sources ont ensuite été reprises par John Girvin (AB3D-RTG), puis rassemblées dans le dépôt
[mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg), qui ne déclare pas de licence. C'est cet arbre qui a
servi de référence ; le portage suit le programme principal `jg.s` et les fichiers qu'il inclut. Le code source
d'origine n'est pas inclus dans ce dépôt.

Là où les sources publiées et le jeu vendu sur disquette ne concordent pas (quelques tables, l'écran des
crédits), le portage suit le jeu vendu, qu'il lit sur la disquette du joueur.

## En développement

Ce portage est **toujours en développement**, et il le restera : il y aura toujours un bug, ou un détail qui ne
colle pas avec le jeu d'origine.

C'est la conséquence de la manière dont il est fait. Le jeu n'est pas refait « à l'œil » d'après ce qu'on voit à
l'écran : son code d'origine, écrit pour le processeur et les puces de l'Amiga, est recopié routine par routine
en Java. Chaque routine recopiée peut porter une petite erreur — un calcul arrondi autrement, un test inversé, un
débordement que l'Amiga faisait et que Java ne fait pas, une table mal lue — et une seule suffit pour qu'un ennemi
prenne un autre chemin, qu'une porte réagisse en retard ou qu'une image clignote. Ces erreurs-là ne se voient
souvent qu'en jouant, à un endroit précis, dans un enchaînement précis.

Pour les limiter, le comportement du portage est régulièrement comparé à celui du jeu d'origine, image par image
et routine par routine, sur des parties rejouées à l'identique : les déplacements du joueur et les portes coïncident aujourd'hui avec l'original sur
les parcours comparés, les ennemis et les tirs en grande partie. Mais une comparaison ne couvre que ce qu'elle
rejoue : le reste du jeu n'est vérifié qu'en y jouant.

Il faut aussi distinguer deux cas :

- **ce qui est un défaut du portage** : à signaler, pour qu'il soit corrigé ;
- **ce qui est une bizarrerie du jeu d'origine** : le portage la garde volontairement, même quand elle ressemble à
  un bug, parce que corriger le jeu n'est pas son but. Ces cas sont signalés dans le code là où ils se trouvent.
  Par exemple : un mot de passe ne rend jamais qu'une seule des armes possédées, le souffle des explosions ne
  faiblit pas avec la distance, et la musique de fond ne joue pas ; tout cela vient du jeu d'origine.

Si vous voyez quelque chose qui ne ressemble pas au jeu d'origine, ouvrez une *issue* en indiquant le niveau,
l'endroit, ce que vous faisiez, ce que vous avez vu et ce que le jeu d'origine fait à la place ; une capture
d'écran ou une courte vidéo aide beaucoup. La liste des écarts connus est tenue à jour dans
[Ce qui manque](#ce-qui-manque).

## Ce qui manque

Le mode deux joueurs, et le grand alien (`biguglyalien.s`), présent dans les sources mais qu'aucun niveau ne fait
apparaître. La musique de fond ne joue pas, comme dans le jeu d'origine ; seuls les jingles de fin de niveau
sonnent.

## Mentions légales et données du jeu

### Implémentation indépendante du moteur

Ce projet est une réimplémentation indépendante du moteur d'*Alien Breed 3D*, conçue pour reproduire le
comportement du jeu d'origine sur les plateformes modernes.

Le moteur a été écrit à partir du code source d'origine publié par Team17 (voir
[Origine des sources](#origine-des-sources)). Ce code source n'est pas inclus dans ce dépôt, et le portage
n'inclut ni ne redistribue les exécutables du jeu d'origine.

### Ayants droit

Une recherche des titulaires des droits a été menée en décembre 2026 (ce n'est pas un avis juridique) :

- *Alien Breed 3D* a été développé par **Team17 Software Limited** et édité en 1995 par **Ocean Software** ; les
  termes du contrat d'édition ne sont pas publics.
- La société Team17 s'appelle aujourd'hui **Team 17 Digital Limited** (Companies House n° 02621976), filiale
  d'**everplay group plc** (anciennement Team17 Group plc). Elle est titulaire de la marque *Alien Breed* et
  republie le jeu en 2026 dans l'*Alien Breed 35th Anniversary Collection* : c'est le titulaire probable des
  droits sur le jeu.
- Aucune trace d'un droit conservé par Ocean ou par ses successeurs (Infogrames, Atari) n'a été trouvée.
- Le texte d'Amiga Format de 1997 autorise l'usage non commercial du code, mais c'est un texte de la rédaction du
  magazine, qui ne parle pas des données du jeu ; ce projet ne s'en contente pas.

Une demande d'autorisation pour ce portage non commercial, sans aucune donnée du jeu, doit être adressée à
Team 17 Digital Limited ; ce README sera mis à jour avec sa réponse. D'ici là, toute demande de retrait sera
suivie sans discussion.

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
[mheyer32/ab3d-rtg](https://github.com/mheyer32/ab3d-rtg). Version Java : **[Guillaume Monet](https://github.com/guillaumemonet)**,
[Eloane Studio](https://studio.eloane.fr/). Écran de démarrage et lecture des données :
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).
