# Empilement et traitement d'images astronomiques — revue algorithmique et bibliographique

**Périmètre.** Alignement (motif, zone, étoiles, disque), empilement, réduction de bruit,
retrait de gradient, dominante verte, étalonnage colorimétrique, séparation étoiles/fond,
traitement des étoiles. Avec un focus sur les données **ZWO Seestar S30 / S30 Pro / S50**.

**Méthode.** Pour chaque thème : le principe, la formulation, ce qui existe en open source,
les limites connues, et la recommandation pratique. Les références numérotées renvoient à la
bibliographie en fin de document.

---

## Table des matières

1. [Panorama de l'existant open source](#1-panorama-de-lexistant-open-source)
2. [Ordre canonique de la chaîne de traitement](#2-ordre-canonique-de-la-chaîne-de-traitement)
3. [Calibration et dématriçage](#3-calibration-et-dématriçage)
4. [Recalage](#4-recalage)
5. [Empilement](#5-empilement)
6. [Réduction de bruit](#6-réduction-de-bruit)
7. [Gradient et fond de ciel](#7-gradient-et-fond-de-ciel)
8. [Dominante verte](#8-dominante-verte)
9. [Étalonnage colorimétrique](#9-étalonnage-colorimétrique)
10. [Séparation étoiles / fond](#10-séparation-étoiles--fond)
11. [Traitement des étoiles](#11-traitement-des-étoiles)
12. [Étirement d'histogramme](#12-étirement-dhistogramme)
13. [Planétaire, lunaire, solaire, transits](#13-planétaire-lunaire-solaire-transits)
14. [Spécificités Seestar S30 / S30 Pro / S50](#14-spécificités-seestar-s30--s30-pro--s50)
15. [Synthèse : quel algorithme pour quel cas](#15-synthèse--quel-algorithme-pour-quel-cas)
16. [Bibliographie](#16-bibliographie)

---

## 1. Panorama de l'existant open source

### 1.1 Suites complètes

| Logiciel | Licence | Ce qu'il apporte algorithmiquement | Limite |
|---|---|---|---|
| **Siril** | GPLv3 | Chaîne complète : calibration, recalage global par triangles + RANSAC, empilement avec 6 algorithmes de rejet, drizzle vrai (1.4+), extraction de fond RBF, PCC/SPCC, GHS, intégration StarNet/GraXpert | Pas de multi-points ; scriptable mais pas conçu pour le mobile |
| **DeepSkyStacker** | BSD | Détection d'étoiles + alignement sous-pixel, rejet médian/kappa-sigma, mode « live » | Windows uniquement, développement lent, pas de traitement post-empilement |
| **ASTAP** | GPLv3 | Résolution astrométrique « five ratios » très rapide, empilement, photométrie | Interface datée |
| **GraXpert** | GPLv3 | Extraction de fond RBF/kriging/splines **et** modèle IA (ONNX) ; débruitage IA depuis la 3.0 | Deux tâches seulement, mais les meilleures de leur catégorie |
| **StarNet v1** | Open source | Retrait d'étoiles par réseau convolutif résiduel encodeur-décodeur (pertes L1 + adversariale + perceptuelle) | v2 et StarXTerminator sont **fermés** |
| **Cosmic Clarity** (Seti Astro) | Open source | Déconvolution + débruitage + retrait d'étoiles par réseaux, alternative libre à la suite RC-Astro | Moins mature que les équivalents propriétaires |
| **OpenLiveStacker** | Open source | Live stacking **sur Android** et Linux, corrélation de phase + moyenne, planétaire, plate solving | UI web, pas de post-traitement avancé |
| **ccdproc / photutils / astropy** | BSD | Briques scientifiques de référence : calibration, `Combiner` avec sigma-clipping, détection DAOStarFinder/SourceFinder, `Background2D` | Bibliothèques, pas une application |
| **astroalign** | MIT | Recalage par astérismes à 3 points, sans WCS — l'implémentation de référence de l'appariement par triangles [12] | Recalage seul |
| **astrometry.net** | GPL | Résolution astrométrique « lost in space » par hachage géométrique de quadruplets [13] | Fichiers d'index volumineux |
| **tetra3** | Apache/MIT | Résolution astrométrique embarquée (star trackers), hachage de motifs à 4 étoiles, recherche en largeur du plus brillant | Champs restreints |
| **astroscrappy** | BSD | L.A.Cosmic (van Dokkum 2001 [14]) porté en Cython — rejet de rayons cosmiques par détection de bords laplacienne | Une seule tâche |
| **ProperImage** | BSD | Implémentation de la coaddition optimale de Zackay & Ofek [10][11] | Usage scientifique, peu diffusé chez les amateurs |

### 1.2 Planétaire / lunaire / solaire

| Logiciel | Statut | Algorithme clé |
|---|---|---|
| **AutoStakkert!** (2/3/4) | Gratuit, fermé | Imagerie chanceuse + **alignement multi-points (MAP)** : grille de points d'alignement analysés indépendamment, puis recomposition |
| **PIPP** | Gratuit, fermé | Prétraitement vidéo : centrage, recadrage, tri qualité, conversion |
| **RegiStax** | Gratuit, fermé | Ondelettes multi-échelles pour l'accentuation |
| **LuckyStackWorker** | Open source | Post-traitement lunaire/solaire après AutoStakkert |
| **PlanetarySystemStacker** | Open source (Python) | Alternative libre à AutoStakkert, MAP inclus |
| **Firecapture / SharpCap** | Gratuit | Acquisition + live stacking |

### 1.3 Écosystème Seestar spécifiquement

| Projet | Rôle |
|---|---|
| **Siril — tutoriel + scripts Seestar** | Script officiel de prétraitement, gère aussi le mode mosaïque depuis 1.4 |
| **lancepickens/Seestar-Siril-Scripts** | Scripts Python via `sirilpy` : détection auto des calibrations, paramètres YAML, nettoyage |
| **smart-underworld/seestar_alp**, **seestar_run**, **IZA165/SeestarPi** | Contrôle et automatisation du télescope (pas du traitement) |
| **Naztronomy — script unifié** | Un seul script pour images normales **et** mosaïques |

**Constat.** Il n'existe pas, à ma connaissance, de suite libre couvrant *à la fois* ciel profond,
planétaire, solaire/lunaire et transits, avec séparation étoiles/fond, sur plateforme mobile.
Chaque brique existe, mais dispersée sur 5 à 8 outils de bureau.

---

## 2. Ordre canonique de la chaîne de traitement

L'ordre n'est pas cosmétique : chaque étape suppose des propriétés statistiques que la
précédente établit et que la suivante détruit.

```
[LINÉAIRE — les statistiques du bruit sont exploitables]
 1. Lecture, tri, contrôle qualité (FWHM, excentricité, fond, nuages)
 2. Calibration          bias → dark (avec optimisation) → flat
 3. Cosmétique           pixels chauds/froids, rayons cosmiques, banding
    ⟵ obligatoirement AVANT recalage : ces défauts sont fixes dans le repère capteur
 4. Dématriçage          (ou pas du tout, si drizzle Bayer)
 5. Recalage             détection d'étoiles → appariement → modèle → warp
 6. Normalisation        fond + dispersion, sinon le rejet devient absurde
 7. Empilement           combinaison + rejet + pondération
 8. Retrait de gradient  ⟵ après empilement : le gradient varie d'une pose à l'autre
 9. Étalonnage couleur   ⟵ IMPÉRATIVEMENT en linéaire, l'étirement détruit les rapports de flux
10. Déconvolution        ⟵ en linéaire, sous masque de luminance
11. Débruitage           ⟵ en linéaire, le modèle de bruit n'est valide qu'ici
[NON LINÉAIRE]
12. Étirement            MTF / asinh / GHS
13. Séparation étoiles/fond
14. Traitements séparés  nébulosité : contraste, saturation ; étoiles : réduction, couleur
15. Recombinaison        formule « screen »
16. SCNR, saturation, courbes finales
```

Trois erreurs d'ordre fréquentes et leurs conséquences :

- **Étalonner la couleur après étirement** : l'étirement est non linéaire, les rapports R/G/B
  mesurés ne correspondent plus à des rapports de flux. L'étalonnage devient arbitraire.
- **Débruiter après étirement** : le bruit n'est plus ni gaussien ni de variance connue ;
  tout seuillage à k·σ perd son sens.
- **SCNR avant neutralisation du fond** : le SCNR travaille alors sur un simple décalage
  d'offset et non sur une vraie dominante, et creuse le canal vert inutilement.

---

## 3. Calibration et dématriçage

### 3.1 Modèle de formation de l'image

```
brut = offset + courant_obscurité·t + (signal_ciel + signal_objet) · réponse_pixel
```
d'où la calibration :
```
calibré = (brut − offset − k·dark) / flat_normalisé
```

### 3.2 Optimisation du dark (`k`)

Sur un capteur **non régulé en température** — c'est le cas de tous les capteurs mobiles et
du Seestar — un master dark pris à une autre température ne se soustrait pas à l'identique.
Siril et PixInsight cherchent donc le facteur `k` minimisant le **bruit résiduel** de
`brut − k·dark`, mesuré par la MAD du laplacien.

C'est bien un critère de *bruit*, pas de moindres carrés : un ajustement par moindres carrés
serait dominé par le signal astronomique, pas par le motif de courant d'obscurité.
Recherche par section dorée sur `k ∈ [0.2, 3]`, une vingtaine d'évaluations sur image binnée.

### 3.3 Cosmétique

- **Pixels chauds/froids** : écart au médian 3×3 supérieur à k·σ. Sur CFA, le voisinage doit
  être échantillonné avec un pas de 2 pour rester dans la même couleur.
- **Carte de défauts issue du master dark** : plus fiable qu'une détection image par image,
  car réutilisable sur toute la session.
- **Rayons cosmiques — L.A.Cosmic** (van Dokkum 2001 [14]) : détection de bords par laplacien
  sur image suréchantillonnée ×2, puis rapport `L⁺/bruit` comparé à une image médiane fine.
  Discrimine correctement un cosmique d'une étoile mal échantillonnée, ce qu'un simple seuil
  ne fait pas. Implémentation de référence : `astroscrappy`.
- **Banding** : médiane robuste par ligne/colonne ramenée à la médiane globale, avec
  protection des hautes lumières (sinon une ligne traversant M42 se retrouve creusée).

### 3.4 Dématriçage

| Méthode | Principe | Quand |
|---|---|---|
| **Super-pixel** | 1 pixel RGB par quadruplet Bayer | Image suréchantillonnée, fidélité couleur maximale, résolution ÷2 |
| **Bilinéaire** | Interpolation linéaire par canal | Rapide, mais artefacts de fermeture éclair sur les étoiles |
| **VNG** | Interpolation dirigée par gradient variable | Compromis |
| **Malvar-He-Cutler** [15] | Interpolation linéaire **corrigée par le laplacien du canal connu**, noyaux 5×5 | Le meilleur rapport qualité/coût, défaut recommandé |
| **AHD / RCD** | Dirigés par gradients, analyse de cohérence | Meilleurs mais lents |
| **Bayer drizzle** | Pas de dématriçage : chaque photosite n'alimente que son canal, directement dans la grille de sortie | **Le choix supérieur en ciel profond** dès qu'il y a du dithering |

Noyaux Malvar pour G sur pixel R/B (÷8) :

```
       0   0  -1   0   0
       0   0   2   0   0
      -1   2   4   2  -1
       0   0   2   0   0
       0   0  -1   0   0
```

Le **Bayer drizzle** est le point important : Siril 1.4 l'a implémenté et note deux gains —
meilleure qualité qu'un dématriçage classique, et volume de données intermédiaires divisé
par trois puisque les opérations de séquence travaillent directement sur du CFA non dématricé.

---

## 4. Recalage

### 4.1 Détection d'étoiles

Schéma commun à DAOPHOT [16], SExtractor [17] et `findstar` de Siril :

1. **Fond local** : médiane par tuile (typiquement 64×64) puis interpolation bilinéaire.
   Une convolution box serait biaisée par les étoiles elles-mêmes — c'est le point clé de
   l'approche SExtractor (maillage + médiane σ-clippée par maille).
2. **Seuillage** à `fond + k·σ`, avec σ estimé par MAD ou par le laplacien.
3. **Composantes connexes** 8-voisins, avec bornes de taille.
4. **Filtrage morphologique** : rondeur (moments de second ordre), saturation, élongation.
   La rondeur écarte les traînées de satellites et les cosmiques.
5. **Centroïde** pondéré par le flux, après soustraction du fond → précision sous-pixel
   typique de 0,05 à 0,2 px sur une étoile à SNR 20.
6. **Ajustement de PSF** : gaussienne (rapide) ou **Moffat** `(1 + (r/α)²)^−β` [18], qui
   reproduit bien mieux les ailes réelles d'une étoile vue à travers l'atmosphère —
   décroissance en loi de puissance et non exponentielle.

Métriques dérivées, utilisées ensuite pour le tri et la pondération :
`FWHM = 2√(2 ln2)·σ ≈ 2,3548·σ`, excentricité `√(1 − (b/a)²)`, SNR.

### 4.2 Appariement d'étoiles — similarité de triangles

C'est **l'algorithme central du ciel profond**, et le seul qui fonctionne sans aucune
hypothèse initiale, même avec des dizaines de degrés de rotation de champ.

**Principe** (Groth 1986 [19], Valdes et al. 1995 [20], `match` de M. Richmond, repris par
Siril et par astroalign [12]) : les **rapports de longueurs des côtés d'un triangle** sont
invariants par translation, rotation et homothétie.

```
Pour chaque image :
  prendre les N étoiles les plus brillantes (N ≈ 40–60)
  construire tous les triangles C(N,3)
  pour chacun : trier les côtés a ≥ b ≥ c
                invariants (b/a, c/a), plus le signe d'orientation (détecte le miroir)
  rejeter les triangles dégénérés (c/a trop petit)

Appariement :
  indexer les triangles de la référence par b/a
  pour chaque triangle de l'image courante : fenêtre par dichotomie sur b/a,
  puis test sur c/a et sur l'orientation
  → chaque triangle apparié fait voter 3 appariements d'étoiles

Consolidation :
  ne garder que les appariements mutuellement optimaux (meilleur vote dans les deux sens)
  → liste de paires candidates
```

**Estimation robuste — RANSAC** (Fischler & Bolles 1981 [21]) : tirage d'un échantillon
minimal, ajustement, comptage des inliers sous un seuil de reprojection (≈ 2 px), avec
**arrêt adaptatif** — le nombre d'itérations nécessaire est réestimé à chaque amélioration :

```
N = log(1 − p) / log(1 − wⁱ)     p ≈ 0,999, w = taux d'inliers, i = taille de l'échantillon
```

Puis réajustement sur l'ensemble des inliers, deux passes.

**Modèles géométriques** et nombre minimal de paires :

| Modèle | Paires min | DDL | Quand |
|---|---|---|---|
| Translation | 1 | 2 | Monture équatoriale bien suivie |
| **Similitude** | 2 | 4 | **Monture azimutale (Seestar) — rotation de champ** |
| Affine | 3 | 6 | Dérive différentielle, réfraction |
| Homographie | 4 | 8 | Mosaïques, champs très larges |

L'ajustement de similitude a une **forme fermée** (procédure de type Umeyama [22]) ; l'affine
se ramène à deux systèmes 3×3 indépendants ; l'homographie s'obtient par DLT avec
normalisation isotrope de Hartley.

**Deuxième passe** : une fois la solution grossière connue, réapparier au **plus proche
voisin** dans un rayon de 3–5 px ramène typiquement 5 à 10× plus de paires que les triangles
seuls, et divise le RMS résiduel par 2 à 3. Siril fait de même, et choisit en outre l'image
de référence à partir des statistiques d'étoiles plutôt que de prendre la première.

### 4.3 Corrélation de phase

Pour les sujets **sans étoiles exploitables** : planétaire, lunaire, solaire, nightscape.

```
R = (F(a) · conj(F(b))) / |F(a) · conj(F(b))|
corrélation = F⁻¹(R)   →  pic à la position du décalage
```

Points d'implémentation qui font la différence :

- **Fenêtre de Hann obligatoire.** Sans elle, la discontinuité aux bords crée une croix
  parasite dans le spectre qui domine le pic réel.
- **Filtre passe-haut** (Butterworth d'ordre 2, coupure ≈ 3 % de Nyquist) : sinon le gradient
  de fond pèse davantage que la structure à aligner.
- **Sous-pixel par ajustement parabolique** sur les 3 échantillons entourant le pic →
  précision de l'ordre de 0,1–0,3 px, largement suffisante en imagerie chanceuse.
- **Confiance** = (pic − moyenne)/σ de la carte de corrélation. En dessous de ~3–4 σ, le
  résultat est à rejeter.

**Extension log-polaire** (Reddy & Chatterji 1996 [23]) : le module du spectre est invariant
par translation ; en coordonnées log-polaires, une rotation devient une translation en angle
et une homothétie une translation en log-rayon. Une seconde corrélation de phase donne donc
rotation + échelle avant de revenir à la translation. Utile pour un premier alignement
grossier lunaire en monture azimutale.

### 4.4 Alignement multi-points (MAP)

**Motivation physique** : la turbulence atmosphérique ne déforme pas l'image uniformément.
Chaque **zone isoplanétique** subit un déplacement propre. Un recalage global fige la moyenne
de ces déplacements et laisse un flou résiduel.

C'est la fonctionnalité la plus déterminante d'AutoStakkert : une grille de points
d'alignement (AP) est posée sur l'image, chaque point est analysé et aligné indépendamment,
puis les morceaux sont recousus. Le gain est majeur sur champ large (Lune, Soleil) mais
significatif même sur Jupiter.

Implémentation :

```
grille d'AP, pas ≈ patch/2 (recouvrement 50 %)
pour chaque AP : corrélation de phase locale sur un patch 32–128 px
rejet des AP à faible contraste (ciel vide) ou à faible confiance
comblement des trous par diffusion depuis les AP valides
lissage médian du champ de déplacement (sinon effet de mosaïque visible)
warp final par interpolation bilinéaire du champ + rééchantillonnage bicubique
```

AutoStakkert distingue deux modes de qualité : **globale** (toutes les AP empilent le même
jeu de trames) et **locale/AP** (chaque AP choisit ses propres meilleures trames) — le second
est plus performant mais peut créer des discontinuités si la sélection est trop stricte.

### 4.5 Alignement sur disque — le mode correct pour les transits

Pour un **transit** (ISS, Mercure, Vénus, avion devant le Soleil ou la Lune) ou une éclipse,
il faut aligner sur le **centre du disque**, pas sur le motif : un alignement sur motif
suivrait la granulation ou les cratères et ferait dériver l'objet en transit d'une trame à
l'autre, détruisant précisément ce qu'on veut mesurer.

```
1. seuil d'Otsu → masque du disque → centroïde grossier, rayon approché √(N/π)
2. détection du limbe : parcours radial sur 360 directions, transition à mi-hauteur
   entre le plateau intérieur et le fond
3. ajustement de cercle de Kasa (linéaire : x² + y² = ax + by + c)
4. deux passes de rejet des points aberrants (montagnes lunaires, protubérances)
5. translation pure entre disques — surtout pas de mise à l'échelle,
   qui dégraderait la résolution
```

Cas particulier : si le disque **déborde du champ** (gros plan lunaire), l'ajustement de
cercle est mal conditionné et il faut se rabattre sur le centroïde ou sur la corrélation de
phase.

### 4.6 Mode cométaire

Deux jeux de transformations : recalage sur les étoiles, **plus** une dérive linéaire imposée
`(vx·Δt, vy·Δt)` mesurée sur le noyau entre la première et la dernière pose. On produit
généralement deux empilements (étoiles fixes / noyau fixe) que l'on combine par masque.

### 4.7 Résolution astrométrique

Nécessaire pour l'étalonnage photométrique (PCC/SPCC) et les annotations.

- **astrometry.net** [13] : extraction de motifs de 4 étoiles, calcul d'un code de hachage
  invariant, recherche dans des index multi-échelles (Tycho-2, 2MASS). Robuste, mais index
  volumineux.
- **ASTAP** : méthode des « cinq rapports », invariante par rotation, échelle et miroir,
  avec détection d'aberrants par la « plus grande distance ». Très rapide.
- **tetra3** : hachage géométrique de motifs à 4 étoiles, recherche en largeur du plus
  brillant. Conçu pour l'embarqué (star trackers satellitaires) — c'est l'option pertinente
  pour un appareil contraint en mémoire.

### 4.8 Métriques de qualité pour le tri des trames

| Métrique | Formule | Domaine |
|---|---|---|
| Énergie de gradient (Sobel) | `√⟨‖∇I‖²⟩` | Référence AutoStakkert, planétaire/lunaire |
| Variance du laplacien | `Var(∇²I)` | Très discriminante, plus sensible au bruit |
| Contraste local RMS | `⟨(max−min)/(max+min)⟩` | Surfaces peu texturées (Soleil en lumière blanche) |
| FWHM médiane | ajustement PSF | Ciel profond (score inversé) |
| Excentricité médiane | `√(1−(b/a)²)` | Détecte suivi défectueux et rotation de champ |
| Niveau de fond | médiane robuste | Écarte crépuscule, Lune, nuages éclairés |

En imagerie chanceuse, la pratique établie est de ne conserver que **5 à 30 %** des trames.
Le fondement théorique remonte à Fried et aux travaux sur le lucky imaging [24] : la
probabilité qu'une trame courte soit peu affectée décroît exponentiellement avec `(D/r₀)²`.

---

## 5. Empilement

### 5.1 Normalisation — le prérequis absolu

Sans normalisation, le rejet statistique devient **contre-productif** : une pose prise plus
tard dans la nuit, avec un fond plus clair, verrait la totalité de ses pixels classée comme
aberrante.

```
v' = (v − b_i) · (s_ref / s_i) + b_ref
```
`b` = médiane robuste du fond, `s` = dispersion (MAD × 1,4826). C'est la normalisation
« additive + multiplicative » de PixInsight et de Siril.

### 5.2 Fonctions de combinaison

| Combinaison | SNR relatif | Usage |
|---|---|---|
| **Moyenne pondérée** | **1,00** (optimal) | Le défaut |
| Médiane | ≈ 0,80 | Robuste sans rejet explicite, mais on perd ~20–25 % de SNR |
| Somme | = moyenne | Conserve la photométrie |
| Maximum | — | Filés d'étoiles, météores |
| Minimum | — | Élimination d'objets mobiles, extraction du fond |

### 5.3 Algorithmes de rejet

La règle empirique bien établie (PixInsight, reprise partout) lie le choix au **nombre de
poses** :

| Nombre de poses | Algorithme recommandé |
|---|---|
| < 5 | Aucun, ou min/max |
| 5 – 8 | **Percentile clipping** |
| 8 – 15 | **Sigma clipping** |
| 15 – 25 | **Winsorized sigma clipping** |
| > 25 | **Linear fit clipping** |

**Percentile clipping.** Rejette ce qui s'écarte de la médiane de plus d'une fraction donnée.
Robuste avec très peu de poses, là où toute estimation d'écart-type serait absurde.

**Sigma clipping.** Itératif : centre (moyenne ou médiane) et σ, rejet à ±k·σ, réitération.
Défaut connu : plusieurs valeurs aberrantes du même côté gonflent σ et l'algorithme ne rejette
plus rien.

**Winsorized sigma clipping** (d'après Huber [25]). Corrige exactement ce défaut : au lieu
d'écarter les extrêmes pour estimer la dispersion, on les **remplace** par les valeurs seuils
(écrêtage à ±1,5 σ), on réestime, et on itère jusqu'à convergence de σ. Un facteur correctif
de biais (~1,134) compense la winsorisation. Formulation de PixInsight : *« remplace les
aberrants par des données de l'intérieur de la pile plutôt que de simplement les écarter »*.

**Linear fit clipping.** On trie la pile, on ajuste une droite sur les valeurs ordonnées, on
rejette au-delà de k·σ des résidus. PixInsight le décrit comme *« ajustant la meilleure droite
possible, au double sens de minimiser la déviation moyenne et de maximiser les inliers »*.
**Le plus performant au-delà de 25 poses, en particulier quand les poses portent des gradients
de fond d'orientations différentes** — exactement le cas d'une longue session périurbaine.

**GESD — Generalized Extreme Studentized Deviate** (Rosner 1983 [26]). Test statistique
formel : on teste successivement l'hypothèse « il y a exactement *i* valeurs aberrantes » et
on retient le plus grand *i* significatif. Contrairement au sigma-clipping, **le taux de faux
rejet est contrôlé explicitement**, ce qui protège le signal faible sur les très grandes piles.
Valeur critique :

```
λ_i = (n−i)·t_{p,n−i−1} / √((n−i−1+t²)(n−i+1))
```

### 5.4 Pondération

| Pondération | Poids | Justification |
|---|---|---|
| **Bruit** | `1/σ²` | Maximum de vraisemblance pour un bruit gaussien indépendant — **optimal** |
| FWHM | `1/FWHM²` | Empirique, ciel profond sous seeing variable |
| Qualité | score de netteté | Imagerie chanceuse |
| Nombre d'étoiles | `N` | Proxy de la transparence |

### 5.5 Coaddition optimale (Zackay & Ofek)

Zackay & Ofek 2017 [10][11] dérivent depuis les premiers principes la coaddition qui
**maximise le SNR pour la détection de sources**, produit un bruit non corrélé et préserve
l'information à toutes les fréquences spatiales. Dans le régime dominé par le fond, la
coaddition optimale est un filtrage adapté dans le domaine de Fourier :

```
        Σ_j (F_j / σ_j²) · conj(P̂_j) · R̂_j
R̂ =  ───────────────────────────────────────
          √( Σ_j (F_j²/σ_j²) · |P̂_j|² )
```
où `P̂_j` est la TF de la PSF, `F_j` le point zéro de flux, `σ_j` le bruit de fond.

En pratique amateur, la moyenne pondérée par `1/σ²` en capte l'essentiel dès lors que les PSF
sont homogènes. L'écart devient significatif quand la FWHM varie fortement d'une pose à
l'autre. `ProperImage` en fournit une implémentation.

### 5.6 Drizzle

**Variable-Pixel Linear Reconstruction**, Fruchter & Hook 2002 [1], développé pour les champs
profonds de Hubble.

Chaque pixel d'entrée est traité comme une **goutte** (drop) de taille réduite (`pixfrac`,
typiquement 0,5–0,8) projetée sur une grille de sortie plus fine ; le flux est réparti au
prorata des surfaces de recouvrement.

Propriétés : préserve la photométrie et la résolution, pondère selon la signification
statistique de chaque pixel, corrige la distorsion géométrique.

**Conditions de pertinence — les deux sont nécessaires :**
1. la séquence doit être **sous-échantillonnée** (FWHM < ~2 px) ;
2. les poses doivent être **décalées aléatoirement** (dithering).

Sans dithering, le drizzle n'apporte rien et introduit même un motif fixe. Un indicateur
simple : l'écart-type des parties fractionnaires des décalages doit dépasser ~0,2 px.

**C'est directement pertinent pour le Seestar** : échantillonnage grossier (§14) et rotation
de champ azimutale qui fournit gratuitement le dithering.

### 5.7 Contrainte mémoire — empilement par bandes

Les algorithmes de rejet ont besoin, pour un pixel donné, de **toutes** les valeurs de la pile.
200 poses de 1920×1080×3 en flottant = ~5 Go, impensable sur mobile.

Solution : écrire chaque pose recalée une fois sur disque en entiers 16 bits (12 Mo/pose au
lieu de 25), puis lire **une bande de lignes à la fois** dans tous les fichiers. L'empreinte
devient `n_poses × largeur × hauteur_bande × canaux × 2 octets`, soit quelques dizaines de Mo
pour une bande de 32 lignes.

Point subtil : les pixels **non couverts** (rotation de champ → coins non exposés) ne doivent
pas être comptés comme des zéros, sinon les bords se creusent. Deux approches : stocker un
masque de couverture, ou tester analytiquement l'appartenance via la transformation inverse
(2 mul-add par pixel, exact et sans coût mémoire).

---

## 6. Réduction de bruit

### 6.1 Modèle de bruit

Après empilement, le bruit résiduel est essentiellement :
- **bruit de photon** (Poisson) sur le fond de ciel — variance = moyenne ;
- **bruit de lecture** (gaussien, additif).

Deux conséquences pratiques :
1. la variance dépend du niveau, ce qui **invalide un seuillage à σ constant** ;
2. le bruit domine dans les zones sombres, exactement là où se trouve le signal faible — un
   débruitage agressif « aplatit » donc la nébulosité ténue.

### 6.2 Stabilisation de variance — Anscombe

Transformation d'Anscombe [4] : `A(x) = 2√(x + 3/8)` rend la distribution de Poisson
approximativement normale de variance 1. On applique alors n'importe quelle méthode conçue
pour du bruit gaussien, puis on inverse.

**L'inverse naïf `(y/2)² − 3/8` est biaisé** à faible flux — précisément le régime qui nous
intéresse. Il faut l'**inverse non biaisé exact** de Makitalo & Foi 2011 [5] :

```
I(y) = y²/4 − 1/8 + (1/4)√(3/2)·y⁻¹ − (11/8)·y⁻² + (5/8)√(3/2)·y⁻³
```

### 6.3 Ondelettes multi-échelles

**Starlet / « à trous »** (Starck & Murtagh [3]) : transformée **non décimée et isotrope**,
noyau B3-spline `[1,4,6,4,1]/16` dilaté de `2^j` à l'échelle *j*. Contrairement à une
ondelette décimée type Daubechies, elle n'introduit **ni artefact de bloc ni dépendance à la
position** — indispensable sur des objets ponctuels. Propriété clé : la somme exacte de tous
les plans redonne l'image d'origine.

Le bruit gaussien blanc ne se répartit pas uniformément entre les plans. Les coefficients de
normalisation (calculés sur du bruit synthétique) permettent de convertir un σ image en σ de
plan :

```
σ_j / σ ≈ [0.8907, 0.2007, 0.0856, 0.0413, 0.0205, 0.0103, 0.0052, 0.0026]
```

**Seuillage doux** `sign(v)·max(0, |v| − T)` plutôt que dur : nettement moins d'artefacts en
« grains de riz ».

**Transformée médiane multi-échelle (MMT)** : même schéma, mais avec un filtre médian au lieu
de la convolution. La médiane étant non linéaire, la MMT isole bien mieux les objets ponctuels
— un plan MMT ne contient quasiment que des structures de la taille correspondante, sans les
« ailes » d'une convolution linéaire. **C'est la base de la séparation étoiles/fond classique**
(§10).

### 6.4 Méthodes par patchs

- **NLM — Non-Local Means** (Buades et al. 2005 [6]) : moyenne pondérée par la similarité de
  voisinages. Excellent rendu sur les fonds. Coût `O(N·(2R+1)²·(2r+1)²)` — sur mobile, il faut
  sous-échantillonner puis ré-interpoler la correction.
- **BM3D** (Dabov et al. 2007 [7]) : regroupement de patchs similaires en piles 3D, filtrage
  collaboratif dans un domaine transformé. État de l'art non appris. Pour du Poisson :
  Anscombe → rééchelonnage affine → BM3D → rééchelonnage inverse → inverse non biaisé.
- **TGV / variation totale** : préserve les bords, mais tend à produire un rendu « plastique »
  sur les fonds astronomiques.

### 6.5 Débruitage appris

- **Noise2Noise** (Lehtinen et al. 2018 [8]) : entraînement sur des **paires d'observations
  indépendamment bruitées**, sans vérité terrain propre. Sous certaines conditions
  statistiques, le réseau converge vers la statistique par pixel (moyenne/médiane) du
  processus de corruption. **Particulièrement adapté à l'astronomie où l'image propre est par
  nature inaccessible** — et où l'on dispose naturellement de nombreuses poses du même champ.
- **Noise2Void / Self2Self** : variantes ne nécessitant qu'une seule image.
- **GraXpert 3.0** : débruitage IA, modèles au format **ONNX**, accélération DirectML
  (Windows), CUDA/cuDNN (Linux), CoreML (macOS). C'est le modèle libre le plus accessible.
- Travaux récents : débruitage auto-supervisé spatiotemporel repoussant les limites de
  détection [9], AstroSURE (sans vérité terrain).

### 6.6 Bruit chromatique

Sur capteur Bayer, le bruit de **chrominance** est nettement plus fort que celui de luminance
(interpolation CFA + faible flux par canal) et bien plus visible (taches colorées). Il faut
donc séparer Y / chrominance et débruiter la chrominance **2 à 3× plus fort** que la luminance.

### 6.7 Protection des hautes lumières

Systématique : au-dessus d'un certain niveau au-dessus du fond, on conserve l'image d'origine.
Sinon on rabote les étoiles et les cœurs de galaxies. Une rampe douce (pas un seuil dur) évite
les frontières visibles.

---

## 7. Gradient et fond de ciel

C'est l'étape qui change le plus radicalement le rendu d'une image amateur : pollution
lumineuse, Lune, crépuscule et vignettage résiduel produisent un fond non uniforme qui, une
fois l'image étirée, écrase complètement le signal faible.

### 7.1 Sélection des points d'échantillonnage

Le vrai problème n'est pas l'interpolation, c'est de **savoir où est le fond**.

```
grille régulière (16×16 typiquement)
pour chaque tuile : percentile bas des pixels (≈ 30–40 %) → niveau de fond local
rejeter les tuiles dont ce niveau dépasse médiane_globale + tolérance·σ
   → écarte nébuleuse, galaxie, étoile brillante
```

Ce double filtrage (percentile intra-tuile + rejet inter-tuiles) est ce qui distingue une
extraction correcte d'une extraction qui « mange » l'objet.

### 7.2 Modèles d'interpolation

| Modèle | Principe | Force | Faiblesse |
|---|---|---|---|
| **Polynomial** (ABE) | Ajustement global degré 1–6 | Très stable, ne peut pas manger l'objet | Incapable de suivre un gradient complexe |
| **Splines / kriging** | Interpolation locale | Souple | Sensible au placement des points |
| **RBF** | `φ(r) = 1/√(r²+ε²)` (multiquadrique inverse) | Épouse des gradients arbitraires ; **contribué par les auteurs de GraXpert au noyau de Siril** | Risque de surajustement |
| **DBE** (PixInsight) | Splines + tolérance, points manuels | Référence historique | Propriétaire, manuel |
| **IA (GraXpert)** | CNN de séparation avant-plan/arrière-plan au niveau pixel | Aucun point à placer, très bon sur scènes complexes | Boîte noire, modèle à embarquer |

Astuce d'implémentation RBF : résoudre le système une fois (taille = nombre de points, quelques
centaines au plus), puis **évaluer sur une grille grossière et interpoler bilinéairement**.
Évaluer la RBF sur chaque pixel coûterait `largeur × hauteur × n_points` opérations.

Régularisation de Tikhonov indispensable (polynomial comme RBF) pour éviter l'explosion aux
bords quand les échantillons ne couvrent pas tout le champ.

### 7.3 Soustraction ou division ?

- **Soustraction** : lumière parasite **additive** — pollution lumineuse, ciel diffusé.
  C'est le cas standard.
- **Division** : réponse **multiplicative** — vignettage, flat imparfait.

GraXpert propose explicitement les deux ; le choix dépend de l'origine physique du gradient.

### 7.4 Pseudo-flat radial

Quand aucun flat n'est disponible (**cas du Seestar**), un profil radial médian fournit une
estimation du vignettage résiduel exploitable comme pseudo-flat.

---

## 8. Dominante verte

### 8.1 Pourquoi le vert, spécifiquement

Quatre causes cumulatives :

1. **Matrice de Bayer** : 2 photosites verts pour 1 rouge et 1 bleu. Le canal vert est le
   mieux échantillonné, le moins bruité, et reçoit le plus de flux.
2. **Aucun objet du ciel profond n'émet majoritairement dans le vert visible.** Les raies
   [O III] à 495,9 et 500,7 nm apparaissent turquoise, pas vertes. Un fond vert est donc
   **toujours** un artefact.
3. **Filtres duo-bande** (Seestar S50/S30 en mode LP) : transmission asymétrique qui déséquilibre
   les canaux.
4. **Fuite IR** et réponse du capteur.

Le sujet est explicitement documenté pour le Seestar : les utilisateurs rapportent *« une forte
dominante verte après dématriçage des brutes S50 »*, et le retrait du bruit vert fait partie du
flux de travail Siril recommandé.

### 8.2 SCNR — Subtractive Chromatic Noise Reduction

Principe : au lieu de **désaturer**, on **soustrait** l'excès de vert par rapport à une
référence construite sur le rouge et le bleu. La luminance est donc réduite là où l'excès
existait, ce qui évite les halos magenta d'une simple désaturation.

| Méthode de protection | Formule | Comportement |
|---|---|---|
| **Average Neutral** | `G' = min(G, (R+B)/2)` | **Le défaut, correct dans la quasi-totalité des cas** |
| Maximum Neutral | `G' = min(G, max(R,B))` | Plus doux, conserve davantage de vert |
| Additive Mask | masque additif | Protège les zones déjà peu vertes |
| Maximum Mask | masque multiplicatif | Le plus conservateur |

Option **preserve lightness** : la luminance perdue est redistribuée sur R et B
proportionnellement à leur valeur — la couleur change, la clarté ne bouge pas.

### 8.3 Ordre correct

```
1. neutralisation du fond   (ramener les 3 canaux au même niveau médian)
2. étalonnage colorimétrique (en linéaire)
3. étirement
4. SCNR
```

Appliquer le SCNR avant la neutralisation du fond revient à lui faire corriger un simple
décalage d'offset, ce qui creuse le vert inutilement et vire l'image au magenta.

---

## 9. Étalonnage colorimétrique

**Contrainte absolue : en linéaire.** Un étirement non linéaire détruit les rapports de flux.

### 9.1 Trois niveaux de rigueur

**Grey world.** On impose que la moyenne de l'image soit neutre. Faux dès qu'un objet coloré
domine le champ (nébuleuse Hα rouge). Utile en dépannage seulement.

**Référence blanche stellaire.** On impose que la **couleur intégrée des étoiles du champ**
soit neutre. Fondement statistique : un échantillon suffisant d'étoiles de types spectraux
variés a une couleur intégrée proche de celle du Soleil. C'est l'étalonnage classique de Siril,
**et il ne demande ni catalogue ni résolution astrométrique** — argument décisif en mobilité.

Mise en œuvre : photométrie d'ouverture (rayon ≈ 1,5 × FWHM, fond mesuré dans une couronne),
rejet des étoiles saturées (leurs rapports de flux sont faussés), **médiane** des rapports
R/G et B/G, gains = inverses.

**PCC — Photometric Color Calibration.** Comparaison des rapports mesurés aux rapports
attendus depuis un catalogue. Siril propose NOMAD, APASS ou **Gaia DR3** ; avec Gaia, le champ
`Teff` est utilisé directement plutôt que d'estimer la température depuis l'indice B−V, ce qui
améliore la précision.

Relation de Ballesteros 2012 [27] pour B−V → Teff :
```
Teff = 4600 · [ 1/(0,92·(B−V) + 1,7) + 1/(0,92·(B−V) + 0,62) ]
```

**SPCC — Spectrophotometric Color Calibration.** L'état de l'art : utilise les **spectres
stellaires de Gaia DR3** *et* la connaissance de la **QE du capteur et de la transmission des
filtres** pour calculer le flux attendu dans chaque canal, puis ajuste robustement les rapports
R/G et B/G. Gain annoncé : réduction d'incertitude de 300–400 % sur les canaux rouge et bleu,
jusqu'à un facteur 10 dans certains cas.

Sans les courbes réelles de filtre et de QE, on reste à quelques pour cent sur les rapports —
soit un ordre de grandeur mieux que le grey world, un ordre de grandeur moins bien que SPCC.

### 9.2 Référence blanche

Le choix de « ce qui doit paraître blanc » est un choix esthétique explicite :
galaxie spirale moyenne (défaut Siril), étoile de type solaire G2V, ou D65.

### 9.3 Saturation

Doit **protéger les hautes lumières** : monter la saturation d'étoiles proches du blanc produit
des artefacts colorés très visibles. Rampe de protection au-delà de ~0,85.

---

## 10. Séparation étoiles / fond

### 10.1 Pourquoi séparer

Étoiles et nébulosité demandent des traitements **opposés** :

| | Nébulosité | Étoiles |
|---|---|---|
| Étirement | fort | doux (sinon elles blanchissent et enflent) |
| Débruitage | souhaitable | destructeur |
| Saturation | à monter | à préserver |
| Netteté | contraste local | réduction de taille |

Les traiter séparément puis recombiner est devenu la pratique standard.

### 10.2 Approches par réseau de neurones

- **StarNet v1** — **open source**. Réseau convolutif résiduel à architecture encodeur-décodeur,
  pertes L1 + adversariale + perceptuelle. C'est l'alternative libre de référence.
- **StarNet v2** — gratuit mais **sources fermées** depuis 2022.
- **StarXTerminator** (RC-Astro) — propriétaire, réseau et données d'entraînement propres,
  qualité au niveau de StarNet2 voire au-dessus.
- **Cosmic Clarity** (Seti Astro) — open source, inclut un module de retrait d'étoiles.
- **starreduction** (code2k13) — petit réseau libre, qualité moindre mais très léger.

Contraintes pratiques : un modèle utilisable pèse plusieurs dizaines de Mo, et l'inférence sur
une image de plusieurs mégapixels demande un découpage en tuiles avec recouvrement.

### 10.3 Approche classique multi-échelle + inpainting

Entièrement autonome, sans modèle à embarquer. Les étoiles sont, par construction, les
structures de plus petite échelle et de plus fort contraste local.

```
1. masque = union de
     (a) disques doux dimensionnés sur la FWHM des étoiles détectées
     (b) plans MMT fins seuillés à k·σ   ← rattrape les étoiles trop faibles pour (a)
   puis lissage gaussien du masque (une transition dure produirait un anneau visible)

2. starless = inpainting des zones masquées
     initialisation par la médiane du bord du trou (accélère fortement la convergence)
     diffusion isotrope (équation de la chaleur → solution de Laplace dans le trou)
     ~100 itérations, restreintes aux seuls pixels masqués

3. couche étoiles = max(0, original − starless)
```

**Qualité attendue, honnêtement :** très bon sur champ peu dense et étoiles moyennes ;
**inférieur à StarNet** sur les champs très denses (Voie lactée) et sur les grosses étoiles à
halo. C'est un compromis assumé pour rester hors ligne et sans dépendance.

### 10.4 Recombinaison

La formule **« screen »** est la bonne :

```
composite = 1 − (1 − starless)·(1 − étoiles)
```

Additionner directement sature les cœurs d'étoiles et crée des halos. Le screen se comporte
comme une addition en zone sombre et sature doucement en zone claire — c'est exactement le
comportement physique d'une superposition de sources lumineuses.

L'opération inverse (**unscreen**) permet d'extraire la couche d'étoiles d'un composite :
`étoiles = (composite − starless)/(1 − starless)`. Le script `ScreenStars`, produit en
collaboration avec Bill Blanshan, formalise cet aller-retour.

---

## 11. Traitement des étoiles

### 11.1 Réduction de taille

| Méthode | Principe | Rendu |
|---|---|---|
| **Morphologique** | Érosion en niveaux de gris sous masque (élément structurant diamant 3×3) | Historique PixInsight ; agressif |
| **Transfert** (Blanshan) | Ouverture morphologique : `min(image, dilate(erode(image)))` | L'étoile perd son pic sans que ses ailes soient tronquées — **rendu bien plus naturel** |
| **Halo** (Blanshan) | Cible les ailes larges plutôt que le cœur | Halos de réflexion, diffusion |
| **Multi-échelle** | Atténuation des 2 plans starlet les plus fins | Doux et progressif |

Toutes doivent s'appliquer **sous masque** ou sur la couche étoiles isolée ; appliquées à
l'image entière, elles attaquent aussi les détails fins de la nébulosité.

Protéger les grosses étoiles (FWHM > ~12 px) : les réduire produit un rendu artificiel.

### 11.2 Déconvolution

**Richardson-Lucy** [28][29], schéma multiplicatif itératif :

```
e_{k+1} = e_k · [ (obs / (e_k ⊛ psf)) ⊛ psf* ]
```

Précautions non négociables :
- image **linéaire** ;
- **masque de luminance** protégeant le fond de ciel (sinon on amplifie le bruit du fond) ;
- **nombre d'itérations modeste** (10–30) : au-delà, les anneaux de Gibbs autour des sources
  brillantes dominent ;
- régularisation additive au dénominateur pour stabiliser ;
- **PSF de Moffat** plutôt que gaussienne, mesurée sur les étoiles du champ.

Sur une image **mal échantillonnée** (cas fréquent avec un Seestar sans drizzle), la
déconvolution ne peut rien restituer — c'est une limite d'information, pas d'algorithme.

**Alternatives** : Wiener (rapide, une passe, mais suppose le rapport signal/bruit connu),
Van Cittert (instable), déconvolution régularisée par variation totale.

**BlurXTerminator** (RC-Astro, propriétaire) : réseau entraîné sur des images à haute
résolution, **détermine automatiquement la PSF à partir des étoiles présentes**, sans extraction
préalable ni itération. Sa conception vise explicitement à *« récupérer le détail réellement
présent sous forme d'information à faible contraste, sans fabriquer du détail inexistant »*.
Il corrige aussi coma, aberration chromatique et erreurs de suivi. Pas d'équivalent libre de
qualité comparable à ce jour ; Cosmic Clarity s'en approche.

### 11.3 Couleur des étoiles

Les cœurs stellaires blanchissent après étirement (les trois canaux saturent). On mesure la
teinte dans la **couronne non saturée** et on la réinjecte proportionnellement dans le cœur.

### 11.4 Aberration chromatique latérale

Fréquente sur les optiques compactes des télescopes intelligents. Correction : recherche d'un
facteur d'échelle radial par canal maximisant la corrélation avec le vert (typiquement
±0,6 % suffit).

---

## 12. Étirement d'histogramme

Le problème : la dynamique d'une image du ciel profond couvre plusieurs ordres de grandeur,
un écran en offre deux.

### 12.1 MTF — Midtone Transfer Function

```
MTF(x, m) = ((m−1)·x) / ((2m−1)·x − m)
```
Un seul paramètre, très prévisible. Base de PixInsight et de Siril.

### 12.2 Autostretch

Paramètres déduits de la statistique de l'image (algorithme d'affichage de Siril, souvent
appliqué de façon permanente) :

```
point noir  = médiane + c·MAD·1,4826       avec c ≈ −2,8
tons moyens = m tel que MTF(médiane_normalisée, m) = cible    (cible ≈ 0,25)
```
Résolution en `m` par dichotomie (la MTF est monotone en m).

En mode **lié**, les trois canaux partagent les mêmes paramètres, ce qui *conserve* la dominante
de couleur — c'est voulu : l'étalonnage colorimétrique doit avoir eu lieu avant.

### 12.3 Arcsinh

```
f(x) = asinh(β·x) / asinh(β)
```
appliqué à la **luminance** et reporté proportionnellement sur les trois canaux. C'est ce
report proportionnel qui **préserve la teinte** : contrairement à la MTF appliquée canal par
canal, les étoiles ne virent pas au blanc.

### 12.4 GHS — Generalised Hyperbolic Stretch

Proposé par Dave Payne, formalisé avec Mike Cranfield (2021), porté sur Siril à l'été 2022 puis
sur PixInsight [30].

Paramètres : **D** (intensité), **b** (contraste local), **SP** (point de symétrie),
**LP/HP** (protection des ombres / hautes lumières).

Trois régimes selon `b` :
- `b > 0` : famille hyperbolique généralisée, `((1 + b·D·|t|)^(1/b) − 1)/b`
- `b = 0` : cas limite exponentiel, `1 − e^(−D·t)`
- `b < 0` : loi de puissance, `ln(1 + |b|·D·|t|)/|b|`

avec `t = x − SP`, continuité de la fonction et de sa dérivée en SP.

**L'apport décisif est SP** : il choisit *où* le contraste est ajouté. On peut ainsi révéler la
nébulosité sans toucher au fond ni aux hautes lumières. Les zones hors [LP, HP] sont rendues
linéaires, donc sans contraste ajouté.

Implémentation : tabuler la fonction sur ~4096 points et interpoler linéairement — l'erreur est
très inférieure au quantum d'un codage 16 bits, pour un coût divisé par un ordre de grandeur.

### 12.5 Courbes

Spline cubique **monotone** (Fritsch-Carlson) et non spline naturelle : garantit l'absence
d'inversion de contraste entre points de contrôle.

---

## 13. Planétaire, lunaire, solaire, transits

### 13.1 Imagerie chanceuse

Fondement : la turbulence atmosphérique varie sur des échelles de ~10 ms. En posant très court,
une fraction des trames est peu affectée. La probabilité décroît exponentiellement avec
`(D/r₀)²` [24].

Chaîne :
```
1. tri qualité (gradient de Sobel ou variance du laplacien)
2. sélection des 5–30 % meilleures
3. recalage global (corrélation de phase) puis multi-points (AP)
4. empilement moyenne (peu de rejet nécessaire : les trames sont quasi simultanées)
5. accentuation par ondelettes multi-échelles
```

### 13.2 Accentuation par ondelettes (Registax / waveSharp)

Gain par plan starlet, du plus fin au plus grossier, avec **seuil de bruit par échelle** :
sans ce seuil, on amplifie le bruit en même temps que le détail. Seuillage doux avant
amplification.

Ordre de grandeur typique en lunaire : gains ≈ [1,8 ; 1,5 ; 1,2 ; 1,0] avec seuils
[3σ ; 2σ ; 1σ ; 0].

### 13.3 Transits

Le mode d'alignement **détermine entièrement** le résultat :

| Objectif | Mode d'alignement |
|---|---|
| Silhouette nette de l'ISS/avion **et** disque net | Disque (centre) — l'objet reste à sa place relative |
| Composite montrant la trajectoire | Disque + empilement **maximum** ou **minimum** |
| Surface solaire/lunaire maximale en détail | Multi-points, mais l'objet en transit sera lissé |

Pour un transit, la contrainte est temporelle : quelques secondes à quelques minutes. On dispose
donc de peu de trames, ce qui impose un rejet doux (percentile) et une sélection qualité stricte.

---

## 14. Spécificités Seestar S30 / S30 Pro / S50

### 14.1 Caractéristiques

| | **S30** | **S30 Pro** | **S50** |
|---|---|---|---|
| Ouverture | 30 mm | 30 mm | 50 mm |
| Focale | 150 mm (f/5) | 160 mm | 250 mm (f/5) |
| Optique | Triplet APO | Quadruplet | — |
| Capteur | Sony **IMX662** | Sony **IMX585** (4K) | Sony **IMX462** |
| Résolution | 1920 × 1080 | 3840 × 2160 | 1920 × 1080 |
| Taille pixel | 2,9 µm | 2,9 µm | 2,9 µm |
| ADC / bruit lect. | 12 bits / 0,8 e⁻ | — | 12 bits |
| Puits | 38,2 ke⁻ | — | — |
| QE pic | 91 % | — | ~90 % |
| Champ (télé) | 2,46° | — | ~1,29° × 0,73° |

**Échantillonnage** (206,265 × taille_pixel / focale) :
- S30 : **≈ 3,99 "/px**
- S30 Pro : ≈ 3,74 "/px
- S50 : **≈ 2,39 "/px**

### 14.2 Ce que cela implique algorithmiquement

**1. Fort sous-échantillonnage.** Avec un seeing typique de 2–3", la FWHM tombe entre 0,6 et
1,3 px. On est **sous le critère de Nyquist**. Deux conséquences :
- la **déconvolution ne peut quasiment rien restituer** ;
- le **drizzle ×2 est réellement pertinent**, ce qui est rare en amateur.

**2. Monture azimutale → rotation de champ.** C'est la raison pour laquelle ZWO impose une
**pose unitaire maximale de 10 s**. Conséquences :
- le modèle de recalage doit être au minimum une **similitude**, pas une translation ;
- les **coins ne sont pas couverts par toutes les poses** → la gestion de la couverture à
  l'empilement n'est pas optionnelle, sous peine de bords creusés ;
- la rotation fournit **gratuitement du dithering** → le drizzle est exploitable sans effort.

**3. Poses de 10 s, donc des centaines à des milliers de fichiers.** L'empilement doit être
conçu en **flux, par bandes** (§5.7), et le rejet doit être du **linear fit clipping** (n > 25).

**4. Pas de calibration exploitable.** Les FITS livrés en mode « télescope intelligent » sont
déjà partiellement traités, et il n'y a pas de brutes de flat/dark utilisables. Il faut donc :
- s'appuyer sur la **correction cosmétique** (pixels chauds) plutôt que sur un dark ;
- s'appuyer sur l'**extraction de fond** et un **pseudo-flat radial** plutôt que sur un flat.

**5. Dominante verte prononcée.** Documentée et récurrente : matrice de Bayer 2×G + filtre
duo-bande. Le SCNR fait partie du flux de travail recommandé, systématiquement.

**6. Format FITS.** Points à gérer : `ROWORDER` (souvent `BOTTOM-UP` — il faut retourner
l'image), `BAYERPAT` + `XBAYROFF`/`YBAYROFF`, `EXPTIME`, `GAIN`, `CCD-TEMP`, `FOCALLEN`,
`XPIXSZ`. Attention aussi : les FITS flottants ne suivent pas de convention unique d'échelle
(certains logiciels écrivent [0,1], d'autres l'ADU).

**7. Mode mosaïque** (« framing »). Nécessite un modèle **homographique** et une gestion de
recouvrement. Siril 1.4 a introduit l'empilement mosaïque, et des scripts communautaires
dédiés existent.

### 14.3 Chaîne recommandée pour du Seestar (ciel profond)

```
 1. Tri qualité              rejet des poses à FWHM/excentricité aberrantes,
                             fond anormalement élevé (nuage, Lune), traînées
 2. Cosmétique               pixels chauds (pas de dark disponible)
 3. Recalage                 étoiles, modèle SIMILITUDE (rotation de champ)
 4. Drizzle Bayer ×2         pixfrac 0,7   ← exploite le sous-échantillonnage + dithering
    (ou dématriçage Malvar si l'appareil manque de mémoire)
 5. Normalisation            additive + multiplicative
 6. Empilement               moyenne pondérée 1/σ², LINEAR FIT CLIPPING (n > 25)
                             gestion de couverture obligatoire
 7. Recadrage                sur la zone couverte à ≥ 80 %
 8. Extraction de fond       RBF, soustraction
 9. Étalonnage couleur       référence blanche stellaire (linéaire, sans catalogue)
10. Débruitage               starlet + VST Anscombe, chrominance ×2,5, protection des lumières
11. Étirement                GHS (SP ≈ 0,1) ou autostretch
12. SCNR                     average neutral
13. Séparation étoiles/fond  puis traitement séparé et recombinaison screen
14. Saturation, courbes
```

---

## 15. Synthèse : quel algorithme pour quel cas

| Sujet | Recalage | Rejet | Combinaison | Spécifique |
|---|---|---|---|---|
| **Ciel profond, Seestar** | Étoiles / similitude | Linear fit (n>25) | Moyenne 1/σ² | Drizzle Bayer ×2, SCNR, extraction de fond |
| **Ciel profond, équatorial** | Étoiles / translation ou similitude | Winsorized (15–25) | Moyenne 1/σ² | Déconvolution possible si bien échantillonné |
| **Nébuleuse sans étoiles** | Corrélation de phase globale | Sigma clip | Moyenne | Extraction de fond agressive |
| **Lune plein champ** | Disque + multi-points | Aucun / percentile | Moyenne | Tri qualité 10 %, ondelettes |
| **Détail lunaire** | Zone (corrélation de phase) + MAP | Aucun | Moyenne | Tri 5 %, ondelettes fortes |
| **Soleil lumière blanche** | Disque + multi-points | Aucun | Moyenne | Métrique de contraste local |
| **Transit ISS/planétaire** | **Disque (centre)** | Percentile (peu de trames) | Moyenne, ou max/min pour composite | Sélection qualité stricte |
| **Planétaire** | Corrélation de phase + MAP | Aucun | Moyenne | Tri 5–20 %, ondelettes, dérotation |
| **Comète** | Étoiles + dérive linéaire | Sigma clip | Médiane (étoiles) + moyenne (noyau) | Deux empilements combinés par masque |
| **Filé d'étoiles** | Aucun | Aucun | **Maximum** | — |
| **Nightscape** | Corrélation de phase (ciel) | Sigma clip | Moyenne | Masque ciel/sol |

---

## 16. Bibliographie

### 16.1 Articles fondateurs

1. **Fruchter, A. S. & Hook, R. N. (2002)** — *Drizzle: A Method for the Linear Reconstruction of Undersampled Images*, PASP 114, 144. [IOPscience](https://iopscience.iop.org/article/10.1086/338393) · [STScI](https://www.stsci.edu/~fruchter/dither/drizzle.html) · [Wikipédia](https://en.wikipedia.org/wiki/Drizzle_(image_processing))
2. Starck, J.-L., Murtagh, F. & Bijaoui, A. — *Image Processing and Data Analysis: The Multiscale Approach* (transformée starlet / à trous, MMT)
3. Starck, J.-L. & Murtagh, F. — *Astronomical Image and Data Analysis*
4. **Anscombe, F. J. (1948)** — transformation stabilisatrice de variance pour Poisson
5. **Makitalo, M. & Foi, A. (2011)** — *Optimal Inversion of the Anscombe Transformation in Low-Count Poisson Image Denoising*. [ResearchGate](https://www.researchgate.net/publication/45113351_Optimal_Inversion_of_the_Anscombe_Transformation_in_Low-Count_Poisson_Image_Denoising)
6. **Buades, A., Coll, B. & Morel, J.-M. (2005)** — *A non-local algorithm for image denoising* (NLM)
7. **Dabov, K. et al. (2007)** — *Image denoising by sparse 3-D transform-domain collaborative filtering* (BM3D). Extension Poisson : [arXiv:1909.08281](https://arxiv.org/pdf/1909.08281)
8. **Lehtinen, J. et al. (2018)** — *Noise2Noise: Learning Image Restoration without Clean Data*, ICML. [Synthèse](https://www.emergentmind.com/topics/noise2noise-methodology)
9. Débruitage auto-supervisé en astronomie : [Nature Astronomy](https://www.nature.com/articles/s41550-025-02484-z) · [Science](https://www.science.org/doi/10.1126/science.ady9404) · [AstroSURE, arXiv](https://arxiv.org/html/2604.16793v1)
10. **Zackay, B. & Ofek, E. O. (2017)** — *How to COAAD Images. I*, ApJ 836, 187. [IOPscience](https://iopscience.iop.org/article/10.3847/1538-4357/836/2/187)
11. **Zackay, B. & Ofek, E. O. (2017)** — *How to COAAD Images. II*, ApJ 836, 188. [IOPscience](https://iopscience.iop.org/article/10.3847/1538-4357/836/2/188) · code : [ProperImage](https://github.com/quatrope/ProperImage)
12. **Beroiz, M., Cabral, J. B. & Sánchez, B. (2020)** — *Astroalign: A Python module for astronomical image registration*, Astronomy & Computing 32, 100384. [arXiv:1909.02946](https://arxiv.org/abs/1909.02946) · [doc](https://astroalign.quatrope.org/) · [code](https://github.com/quatrope/astroalign)
13. **Lang, D. et al. (2010)** — *Astrometry.net: Blind astrometric calibration of arbitrary astronomical images*, AJ 139, 1782. [INDIGO — plate solving](https://github.com/indigo-astronomy/indigo/blob/master/indigo_docs/PLATE_SOLVING.md)
14. **van Dokkum, P. G. (2001)** — *Cosmic-Ray Rejection by Laplacian Edge Detection*, PASP 113, 1420. [Page auteur](http://www.astro.yale.edu/dokkum/lacosmic/) · [astroscrappy](https://github.com/astropy/astroscrappy)
15. **Malvar, H. S., He, L. & Cutler, R. (2004)** — *High-quality linear interpolation for demosaicing of Bayer-patterned color images*, ICASSP
16. **Stetson, P. B. (1987)** — *DAOPHOT: A computer program for crowded-field stellar photometry*, PASP 99, 191
17. **Bertin, E. & Arnouts, S. (1996)** — *SExtractor: Software for source extraction*, A&AS 117, 393
18. **Moffat, A. F. J. (1969)** — *A Theoretical Investigation of Focal Stellar Images in the Photographic Emulsion*, A&A 3, 455
19. **Groth, E. J. (1986)** — *A pattern-matching algorithm for two-dimensional coordinate lists*, AJ 91, 1244
20. **Valdes, F. G. et al. (1995)** — *FOCAS automatic catalog matching algorithms*, PASP 107, 1119
21. **Fischler, M. A. & Bolles, R. C. (1981)** — *Random Sample Consensus (RANSAC)*, Comm. ACM 24, 381
22. **Umeyama, S. (1991)** — *Least-squares estimation of transformation parameters between two point patterns*, IEEE TPAMI
23. **Reddy, B. S. & Chatterji, B. N. (1996)** — *An FFT-based technique for translation, rotation and scale-invariant image registration*, IEEE TIP
24. **Law, N. M., Mackay, C. D. & Baldwin, J. E. (2006)** — *Lucky imaging: high angular resolution imaging in the visible from the ground*, A&A 446, 739
25. **Huber, P. J. (1981)** — *Robust Statistics* (base du winsorized sigma clipping)
26. **Rosner, B. (1983)** — *Percentage points for a generalized ESD many-outlier procedure*, Technometrics 25, 165
27. **Ballesteros, F. J. (2012)** — *New insights into black bodies*, EPL 97, 34008 (relation B−V → Teff)
28. **Richardson, W. H. (1972)** — *Bayesian-Based Iterative Method of Image Restoration*, JOSA 62, 55
29. **Lucy, L. B. (1974)** — *An iterative technique for the rectification of observed distributions*, AJ 79, 745
30. **Payne, D. & Cranfield, M. (2021–2022)** — *Generalised Hyperbolic Stretch*. [Site officiel](https://ghsastro.co.uk/information/) · [doc PixInsight](https://www.ghsastro.co.uk/doc/tools/GeneralizedHyperbolicStretch/GeneralizedHyperbolicStretch.html) · [tutoriel Siril](https://siril.org/tutorials/ghs/) · [code](https://github.com/mikec1485/GHS)

### 16.2 Documentation logicielle

**Siril**
- [Recalage — doc 1.5](https://siril.readthedocs.io/en/latest/preprocessing/registration.html) · [Global Star Alignment 1.0](https://free-astro.org/siril_doc-en/co/registration_3.html) · [Image registration (wiki)](https://free-astro.org/index.php?title=Image_registration)
- [Drizzle](https://siril.readthedocs.io/en/latest/preprocessing/drizzle.html) · [The Twelve Days of Siril (drizzle Bayer)](https://siril.org/2024/12/the-twelve-days-of-siril/)
- [Algorithmes de rejet](https://free-astro.org/siril_doc-en/co/Average_Stacking_With_Rejection__1.html) · [Tutoriel empilement](https://free-astro.org/index.php/Siril:Tutorial_stacking)
- [PCC](https://siril.readthedocs.io/en/latest/processing/color-calibration/pcc.html) · [SPCC](https://siril.readthedocs.io/en/latest/processing/color-calibration/spcc.html) · [MR SPCC](https://gitlab.com/free-astro/siril/-/merge_requests/611)
- [Interface GraXpert](https://siril.readthedocs.io/en/latest/processing/graxpert.html) · [StarNet](https://siril.readthedocs.io/en/stable/processing/stars/starnet.html)
- [Photométrie](https://siril.org/tutorials/photometry/) · [Recalage manuel](https://free-astro.org/index.php/Siril:Tutorial_manual_registration)

**PixInsight**
- [ImageIntegration — nouveautés 1.6.1 (Winsorized, linear fit)](https://pixinsight.com/forum/index.php?threads/pixinsight-1-6-1-new-imageintegration-features.2107/)
- [Analyse détaillée des méthodes de rejet](https://dslr-astrophotography.com/detailed-pixel-rejection-methods/) · [Image Integration](https://chaoticnebula.com/pixinsight-image-integration/)
- [SPCC](https://pixinsight.com/doc/docs/SPCC/SPCC.html)
- [SCNR (doc historique)](https://pixinsight.com/doc/legacy/LE/21_noise_reduction/scnr/scnr.html) · [Guide SCNR](https://chaoticnebula.com/pixinsight-scnr/) · [Usage](https://jonrista.com/the-astrophotographers-guide/pixinsights/scnr/)
- [Réduction d'étoiles par transformation morphologique](https://chaoticnebula.com/pixinsight-star-reduction/) · [Réduction multi-échelle](https://thecoldestnights.com/2020/08/pixinsight-multiscale-star-reduction/) · [Deep Sky Colors](https://www.deepskycolors.com/apps/star-size-reduction-via-morphological-transformations/) · [Scripts Cosmic Photons (ScreenStars, Blanshan)](https://cosmicphotons.com/scripts/)

**GraXpert**
- [Dépôt et README](https://github.com/Steffenhir/GraXpert/) · [Retrait de gradient](https://remoteastrophotography.com/2023/02/using-graxpert-for-gradient-removal) · [Débruitage IA 3.0](https://scopetrader.com/graxpert-ai-denoising-tutorial/)

**Retrait d'étoiles**
- [StarNet — code source v1](https://github.com/nekitmm/starnet) · [README](https://github.com/nekitmm/starnet/blob/master/README.md)
- [Comparatif des outils IA](https://www.astronomy.com/observing/how-to-remove-stars-from-images-with-ai-tools/) · [Outil libre alternatif](https://ashishware.com/2021/10/23/starremoval/)
- [BlurXTerminator — RC Astro](https://www.rc-astro.com/software/bxt/) · [Analyse technique](https://www.cloudynights.com/articles/articles/blurxterminator-it39s-time-to-deconvolve-r4759/)

**Astrométrie**
- [ASTAP — reconnaissance de motifs et résolution](https://www.hnsky.org/astap_astrometric_solving.htm)
- [tetra3 — doc](https://tetra3.readthedocs.io/en/legacy/api_docs.html) · [portage Rust embarqué](https://github.com/ssmichael1/tetra3rs)

**Planétaire / lunaire**
- [AutoStakkert! — site officiel](https://www.autostakkert.com/) · [Guides et fonctionnalités](https://www.autostakkert.com/wp/guides/)
- [Multi-point alignment expliqué](https://chaoticnebula.com/lunar-stacking-with-autostakkert/) · [Physique de l'empilement lunaire](https://astrophotography.pekdar.net/en/autostakkert-lucky-imaging-moon-stacking/)
- [LuckyStackWorker](https://www.wilcokas.com/luckystackworker)

**Mobile / embarqué**
- [OpenLiveStacker — manuel](https://github.com/artyom-beilis/OpenLiveStacker/wiki/Open-Live-Stacker-Manual) · [annonce](https://www.cloudynights.com/topic/836839-open-source-project-live-stacking-on-android-with-proper-camera/) · [Play Store](https://play.google.com/store/apps/details?id=org.openlivestacker)
- [StackingAndroid](https://github.com/wlucilus/StackingAndroid) · [Starck](https://github.com/heytherewill/starck)
- [nom-tam-fits (lecture FITS en Java)](https://github.com/nom-tam-fits/nom-tam-fits) · [Maven Central](https://central.sonatype.com/artifact/gov.nasa.gsfc.heasarc/nom-tam-fits)

**Seestar**
- [Siril — tutoriel Seestar officiel](https://siril.org/tutorials/seestar/) · [Guide d'empilement détaillé](https://tokuiperandbeyond.wordpress.com/2025/09/23/stacking-guide/) · [Traitement FITS S50](https://perfectastronomy.com/astrophotography/processing-stacking-fits-seestar-s50-siril/) · [Traitement simple](https://andyjwilliams.co.uk/astronomy/simple-siril-processing-of-seestar-images/)
- [Scripts Siril pour Seestar](https://github.com/lancepickens/Seestar-Siril-Scripts) · [Script unifié incluant mosaïques](https://www.naztronomy.com/post/siril-tutorial-new-script-to-preprocess-all-seestar-images-including-mosaics) · [Discussion mosaïque](https://discuss.pixls.us/t/seestar-s50-mosaic-option/46410) · [Fil Cloudy Nights](https://www.cloudynights.com/forums/topic/964610-siril-preprocessing-script-for-seestars-both-regular-and-mosaic-modes/)
- [Dominante verte S50 (Webastro)](https://www.webastro.net/forums/topic/259901-siril-et-seestar/) · [Traitement avancé FITS S50](https://stargazerslounge.com/topic/413873-advanced-processing-of-seestar-s50-fits-output-help/)
- Spécifications : [S30 Pro (PDF ZWO)](https://www.cliftoncameras.co.uk/uploads/specifications/zwo-seestar-smart-telescope-s30-pro-specifications.pdf) · [FAQ S30](https://www.seestar.com/blogs/faq/s30) · [FAQ S50](https://www.seestar.com/blogs/faq/s50) · [Test S30](https://www.astronomy.com/observing/astronomy-tests-zwos-seestar-s30/) · [Revue S50](https://astrobackyard.com/seestar-s50-review/)
- Contrôle/automatisation : [seestar_alp](https://github.com/smart-underworld/seestar_alp) · [seestar_run](https://github.com/smart-underworld/seestar_run) · [SeestarPi](https://github.com/IZA165/SeestarPi)

**Autres**
- [DeepSkyStacker](https://deepskystacker.com/) · [Comparatif des logiciels d'empilement](https://astrobackyard.com/astrophotography-image-stacking-software/)
- [ccdproc — L.A.Cosmic](https://ccdproc.readthedocs.io/en/latest/api/ccdproc.cosmicray_lacosmic.html)
