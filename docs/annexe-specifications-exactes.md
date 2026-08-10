# Annexe technique — spécifications exactes des algorithmes

Complément au document `recherche-algorithmes-astro.md`. On y trouve les formules,
noyaux et paramètres qui manquaient pour passer de la description à l'implémentation.
Chaque section indique la **source vérifiée** dont provient la spécification.

---

## 1. Dématriçage Malvar-He-Cutler — les 4 noyaux complets

*Source vérifiée : code de `colour-demosaicing` (`malvar2004.py`), conforme à Malvar, He & Cutler, ICASSP 2004.*

Tous les noyaux sont **5×5, à diviser par 8**.

### 1.1 Vert sur pixel Rouge ou Bleu (`GR_GB`)

```
  0   0  -1   0   0
  0   0   2   0   0
 -1   2   4   2  -1
  0   0   2   0   0
  0   0  -1   0   0
```

### 1.2 Rouge sur Vert en ligne Rouge / Bleu sur Vert en ligne Bleue (`Rg_RB_Bg_BR`)

La couleur cherchée est portée par l'axe **horizontal**.

```
  0    0   0.5   0    0
  0   -1    0   -1    0
 -1    4    5    4   -1
  0   -1    0   -1    0
  0    0   0.5   0    0
```

### 1.3 Rouge sur Vert en ligne Bleue / Bleu sur Vert en ligne Rouge (`Rg_BR_Bg_RB`)

Transposée de la précédente — la couleur cherchée est portée par l'axe **vertical**.

```
  0    0   -1    0    0
  0   -1    4   -1    0
 0.5   0    5    0   0.5
  0   -1    4   -1    0
  0    0   -1    0    0
```

### 1.4 Rouge sur pixel Bleu et Bleu sur pixel Rouge (`Rb_BB_Br_RR`)

```
  0    0  -1.5   0    0
  0    2    0    2    0
-1.5   0    6    0  -1.5
  0    2    0    2    0
  0    0  -1.5   0    0
```

### 1.5 Table d'affectation

| Position du pixel | R | G | B |
|---|---|---|---|
| Pixel **R** | valeur brute | `GR_GB` | `Rb_BB_Br_RR` |
| Pixel **G**, ligne R (voisin horizontal = R) | `Rg_RB_Bg_BR` | valeur brute | `Rg_BR_Bg_RB` |
| Pixel **G**, ligne B (voisin horizontal = B) | `Rg_BR_Bg_RB` | valeur brute | `Rg_RB_Bg_BR` |
| Pixel **B** | `Rb_BB_Br_RR` | `GR_GB` | valeur brute |

Écrêter les valeurs négatives après convolution.

---

## 2. L.A.Cosmic — algorithme complet

*Source vérifiée : van Dokkum 2001 (PASP 113, 1420) et code d'`astroscrappy` (portage McCully 2014).*

### 2.1 Paramètres et valeurs par défaut

| Paramètre | Défaut | Rôle |
|---|---|---|
| `sigclip` | **4.5** | Seuil laplacien/bruit pour un cosmique |
| `sigfrac` | **0.3** | Seuil relâché pour les pixels **voisins** : `sigfrac × sigclip` |
| `objlim` | **5.0** | Contraste minimal entre laplacien et structure fine |
| `gain` | 1.0 | e⁻ par ADU |
| `readnoise` | 6.5 | Bruit de lecture (e⁻) |
| `satlevel` | 65536.0 | Niveau de saturation (e⁻) |
| `niter` | **4** | Nombre d'itérations |
| `sepmed` | `True` | Filtre médian séparable (accélération) |
| `cleantype` | `meanmask` | Méthode de remplacement |
| `fsmode` | `median` | Construction de la structure fine |
| `psfmodel` / `psffwhm` / `psfsize` | `gauss` / 2.5 / 7 | Utilisés si `fsmode='convolve'` |

### 2.2 Déroulé

```
répéter niter fois :

 1. SUR-ÉCHANTILLONNAGE ×2
    Nécessaire : une convolution directe produit des motifs en croix négatifs
    autour des pixels élevés, et les pixels cosmiques connexes s'atténuent
    mutuellement par ces croix.

 2. CONVOLUTION LAPLACIENNE  (noyau ×1/4)
         0  -1   0
        -1   4  -1
         0  -1   0
    puis L⁺ = max(L, 0)   — le laplacien d'un bord de cosmique est négatif à
    l'extérieur et positif à l'intérieur ; on ne garde que l'intérieur.

 3. RÉ-ÉCHANTILLONNAGE ×1/2  (moyenne de blocs 2×2)  →  L⁺_échantillonné

 4. MODÈLE DE BRUIT
        N = sqrt( médian5x5(I)·gain + readnoise² ) / gain
    Le médian 5×5 évite que le cosmique lui-même gonfle son propre bruit.

 5. RAPPORT LAPLACIEN / BRUIT
        S = L⁺_échantillonné / (2·N)
    puis retrait de la structure étendue :
        S' = S − médian5x5(S)

 6. IMAGE DE STRUCTURE FINE  (fsmode = 'median')
        F = médian3x3(I) − médian7x7( médian3x3(I) )
    Elle isole ce qui est fin *mais réel* : une étoile mal échantillonnée
    y ressort fortement, un cosmique très peu.
    (fsmode = 'convolve' : filtre adapté par la PSF inversée, pondéré par
     l'inverse du carré de la variance.)

 7. DÉTECTION — les DEUX conditions doivent être vraies
        S'  >  sigclip          (signal laplacien significatif)
        S'/F >  objlim          (contraste sur la structure fine)
    C'est la seconde condition qui distingue un cosmique d'une étoile
    sous-échantillonnée — un simple seuil ne le fait pas.

 8. CROISSANCE
    Voisins immédiats des pixels détectés : re-testés avec le seuil
    relâché  sigfrac × sigclip.  Deux passes de croissance.

 9. REMPLACEMENT  (cleantype='meanmask')
    Moyenne des voisins non marqués dans une fenêtre 5×5.
```

Le sur-échantillonnage de l'étape 1 est **le point critique** : l'omettre fait chuter le taux de détection sur les traces de cosmiques étendues.

---

## 3. Estimation du fond — méthode SExtractor

*Source vérifiée : documentation officielle SExtractor (`doc/src/Background.rst`).*

### 3.1 Estimateur local, par maille

```
1. histogramme des pixels de la maille
2. σ-clipping ITÉRATIF à ±3σ autour de la MÉDIANE, jusqu'à convergence
3. estimation du mode par la relation de Pearson :

       Mode ≈ α·Médiane − (α−1)·Moyenne

   α = 2.5 par défaut  →  Mode ≈ 2.5·Médiane − 1.5·Moyenne
   (α = 3.5 est plus exact, 2.5 est conservé pour compatibilité)

4. GARDE-FOU : si le mode et la médiane divergent de plus de 30 %,
   on retombe sur la MÉDIANE seule.
   → cas des champs très encombrés, où le mode devient instable.
```

Le σ-clipping autour de la médiane (et non de la moyenne) est ce qui rend l'estimateur robuste aux étoiles ; l'estimateur de mode corrige ensuite le biais résiduel dû à l'asymétrie de l'histogramme.

### 3.2 Carte de fond

```
1. maillage rectangulaire couvrant l'image   (BACK_SIZE — paramètre critique)
2. filtre MÉDIAN sur la grille des mailles   (BACK_FILTERSIZE)
      → supprime les surestimations locales dues aux étoiles brillantes
      → réduit aussi le ringing de l'interpolation
3. interpolation par SPLINE BICUBIQUE naturelle entre les mailles
```

Le choix de `BACK_SIZE` est le compromis central : trop petit, le fond « aspire » le signal des objets étendus ; trop grand, il ne suit plus le gradient.

---

## 4. Détection d'étoiles — DAOFIND

*Source vérifiée : code de `photutils` (`daofinder.py`), d'après Stetson 1987.*

### 4.1 Filtre adapté

Gaussienne 2D **tronquée** :

```
σ = FWHM / (2·sqrt(2·ln2))            ≈ FWHM / 2,3548
troncature : sigma_radius = 1.5 σ     (défaut)
paramètres de forme : ratio (petit/grand axe, défaut 1.0), theta (degrés)
```

Le noyau est normalisé, et le seuil est mis à l'échelle par un facteur d'erreur relative du noyau lorsque `scale_threshold=True`.

### 4.2 Sharpness

> Rapport entre (hauteur du pixel central moins moyenne des pixels environnants valides, dans l'image convoluée) et (hauteur de la gaussienne ajustée).

```
sharpness = (pixel_central − moyenne_voisins) / amplitude_gaussienne_ajustée
plage acceptée par défaut : [0.2, 1.0]
```

Écarte les pixels chauds isolés (trop « pointus ») et les objets diffus (trop « mous »).

### 4.3 Roundness

**`roundness1` (SROUND)** — critère de symétrie : rapport entre la symétrie d'ordre 2 et celle d'ordre 4, calculé en comparant les sommes de pixels des quadrants opposés rapportées à leurs valeurs absolues.

**`roundness2` (GROUND)** — ajustement gaussien marginal :

```
roundness2 = 2·(hx − hy) / (hx + hy)

hx, hy = amplitudes des gaussiennes ajustées sur les profils marginaux x et y
   0  → source circulaire
  < 0 → allongée en x
  > 0 → allongée en y
```

Plage acceptée par défaut : **[−1.0, 1.0]** pour les deux.

### 4.4 Critère de détection

Une source doit être un **maximum local de densité** dans l'image convoluée, dépassant le seuil effectif, **et** produire des amplitudes marginales positives (`hx > 0` et `hy > 0`). Les sources échouant à ce test sont rejetées.

---

## 5. Drizzle — géométrie exacte du recouvrement

*Source vérifiée : code `cdrizzlebox.c` du paquet `drizzle` (STScI), d'après Fruchter & Hook 2002.*

Le vrai drizzle calcule le recouvrement entre un **quadrilatère tourné** (la goutte projetée) et un pixel de sortie aligné sur les axes — pas entre deux carrés alignés.

### 5.1 `sgarea` — aire sous un segment dans le carré unité

Pour chaque arête du quadrilatère :

```
1. écrêter le segment aux bornes du carré unité [0,1]×[0,1]
2. accumuler une aire SIGNÉE par la formule du trapèze

   segment entièrement dans le carré :
       aire = sgn_dx · 0.5 · (xhi − xlo) · (yhi + ylo)

   segment entièrement au-dessus du carré :
       aire = sgn_dx · (xhi − xlo)

   segment entièrement en dehors : 0
   segment traversant une frontière : combinaison des deux cas
```

### 5.2 `boxer` — aire de recouvrement

```
1. translater les coordonnées relativement au carré unité à l'origine
2. boucler sur les 4 arêtes du quadrilatère, cumuler sgarea
3. renvoyer la VALEUR ABSOLUE du total
```

Le passage par des aires signées est ce qui rend l'algorithme correct quel que soit le sens de parcours et la convexité.

### 5.3 Accumulation du flux et du poids

```
dow = aire_recouvrement × jacobien × masque_de_pondération

flux_nouveau = (flux_ancien · poids_ancien + dow · flux_entrée) / poids_nouveau
poids_nouveau = poids_ancien + dow
```

Le **jacobien** de la transformation intervient en pondération inverse, afin de conserver le poids total en sortie en présence de distorsion géométrique.

---

## 6. GHS — équations exactes

*Source vérifiée : code du script PixInsight `GHS` (Payne & Cranfield), `GHSStretch.js`.*

### 6.1 Structure en quatre régions

Trois points découpent le domaine : **LP** (protection des ombres), **SP** (point de symétrie), **HP** (protection des hautes lumières).

```
région 1   x <  LP        : a1 + b1·x                  (LINÉAIRE)
région 2   LP ≤ x < SP    : a2 + b2·f(c2 + d2·x)
région 3   SP ≤ x ≤ HP    : a3 + b3·f(c3 + d3·x)
région 4   x >  HP        : a4 + b4·x                  (LINÉAIRE)
```

Les régions 1 et 4 sont **linéaires** : c'est ce qui garantit qu'aucun contraste n'est ajouté hors de la zone d'intérêt.

### 6.2 Constantes de normalisation

Quatre grandeurs sont calculées, puis le facteur global :

```
qlp  = valeur de l'étirement au point de protection des ombres
q0   = borne inférieure de normalisation
qwp  = valeur de l'étirement au point de protection des hautes lumières
q1   = borne supérieure de normalisation

q = 1 / (q1 − q0)          ← facteur de normalisation appliqué au résultat
```

### 6.3 Les quatre cas

**b = −1 — logarithmique**, `f = ln`

```
qlp = −ln( 1 + D·(SP − LP) )
q0  = qlp − D·LP / ( 1 + D·(SP − LP) )
région 2 :  c2 = 1 + D·SP     d2 = −D
région 3 :  c3 = 1 − D·SP     d3 =  D
```

**b = 0 — exponentiel**, `f = exp`

```
qlp = exp( −D·(SP − LP) )
région 2 :  c2 = −D·SP        d2 =  D
région 3 :  c3 =  D·SP        d3 = −D
```

**b > 0 — hyperbolique / harmonique**, `f(u) = u^e`

```
qlp = ( 1 + D·B·(SP − LP) )^(−1/B)
e2  = e3 = −1/B
région 2 :  c2 = 1 + D·B·SP   d2 = −D·B
région 3 :  c3 = 1 − D·B·SP   d3 =  D·B
```

**b < 0 — intégral**, on pose `B = −B` puis `f(u) = u^e`

```
e2 = e3 = (B − 1)/B
région 2 :  c2 = 1 + D·B·SP   d2 = −D·B
région 3 :  c3 = 1 − D·B·SP   d3 =  D·B
```

Les coefficients `a` et `b` de chaque région sont fixés par les conditions de **continuité de la fonction et de sa dérivée** aux points LP, SP et HP.

### 6.4 Note d'implémentation

Tabuler la fonction sur ~4096 points et interpoler linéairement : l'erreur reste très en deçà du quantum d'un codage 16 bits, pour un coût divisé par un ordre de grandeur par rapport à l'évaluation analytique répétée.

---

## 7. Moyennes non locales (NLM) — formule

*Source : Buades, Coll & Morel 2005.*

```
                 1
NL(v)(i)  =  ───────  ·  Σ  w(i,j) · v(j)
               Z(i)      j∈Ω

                    ⎛   ‖ v(N_i) − v(N_j) ‖²_{2,a}  ⎞
w(i,j)  =  exp ⎜ − ─────────────────────────── ⎟
                    ⎝              h²                ⎠

Z(i) = Σ_j w(i,j)
```

- `N_i` : patch centré sur *i* (rayon `r`, typiquement 2 → patch 5×5)
- `‖·‖²_{2,a}` : distance euclidienne pondérée par une gaussienne d'écart-type `a`
- `h` : paramètre de filtrage, à prendre proportionnel à σ du bruit
- `Ω` : fenêtre de recherche (rayon `R`, typiquement 5–10)

Coût : `O(N·(2R+1)²·(2r+1)²)`. Astuce d'implémentation classique : intégrales d'images sur les différences décalées, qui ramène le coût du calcul de distance à `O(1)` par paire.

**Normalisation du bruit** : dans le cas astronomique, appliquer la NLM **après** la transformation d'Anscombe, sinon `h` n'a pas de sens uniforme sur la dynamique.

---

## 8. BM3D — pipeline en deux étages

*Source : Dabov, Foi, Katkovnik & Egiazarian 2007.*

### 8.1 Étage 1 — estimation par seuillage dur

```
1. GROUPEMENT
   pour chaque patch de référence, recherche par appariement de blocs
   (distance L2) des N patchs les plus similaires dans une fenêtre
   → empilement en un tableau 3D

2. FILTRAGE COLLABORATIF
   transformée 3D séparable (DCT ou ondelette 2D + Haar 1D sur la 3ᵉ dimension)
   seuillage DUR des coefficients à  λ·σ
   transformée inverse

3. AGRÉGATION
   remise en place pondérée par  1/N_harm  (nombre de coefficients non nuls
   retenus), les patchs se recouvrant
```

### 8.2 Étage 2 — filtrage de Wiener

```
1. GROUPEMENT refait sur l'ESTIMATION de l'étage 1 (appariement plus fiable)
2. deux empilements 3D : celui de l'estimation, celui de l'image bruitée
3. coefficients de Wiener :   W = |T(estimation)|² / ( |T(estimation)|² + σ² )
   appliqués aux coefficients de l'image BRUITÉE
4. transformée inverse et agrégation pondérée par  ‖W‖⁻²
```

### 8.3 Adaptation au bruit de Poisson

```
Anscombe  →  rééchelonnage affine vers [0,1]  →  BM3D  →
rééchelonnage inverse  →  inverse non biaisée exacte d'Anscombe
```

C'est la chaîne recommandée par les auteurs de l'inverse exacte (Makitalo & Foi).

---

## 9. Astrometry.net — code de hachage de quadruplets

*Source vérifiée : code `quad-builder.c` du dépôt astrometry.net.*

```
1. CHOIX DE LA PAIRE A–B
   parcours de toutes les paires iA < iB
   contrainte d'échelle : rejeter si  s² < quadd2_low  ou  s² > quadd2_high
   A et B sont les deux étoiles les plus éloignées : elles forment la « diagonale »

2. REPÈRE LOCAL
   midAB = milieu de A et B
   coordonnées de A et B relatives à ce milieu
   matrice de rotation construite depuis les coordonnées relatives normalisées :

        costheta = (ABy + ABx) · invscale
        sintheta = (ABy − ABx) · invscale

   → le repère envoie A sur (0,0) et B sur (1,1)

3. PROJECTION DE C ET D
        x =  ADx·costheta + ADy·sintheta
        y = −ADx·sintheta + ADy·costheta

4. CONTRAINTE DE VALIDITÉ
   C et D doivent tomber dans le cercle de diamètre AB :
        (x − ½)² + (y − ½)² ≤ r²      ⟺      x² − x + y² − y ≤ 0

5. CODE DE HACHAGE
   les coordonnées (xC, yC, xD, yD) forment l'index à 4 dimensions
```

Invariance : par construction, le code est invariant par translation, rotation et changement d'échelle. C'est cette invariance qui permet la résolution « lost in space », sans aucune connaissance préalable du pointage.

---

## 10. Reddy-Chatterji — recalage log-polaire

*Source : Reddy & Chatterji 1996.*

```
1. |F(a)| et |F(b)|            module du spectre : INVARIANT par translation
2. filtre passe-haut           atténue le pic central qui domine sinon
3. rééchantillonnage LOG-POLAIRE de chaque module

       ρ = log(r),  θ ∈ [0, π)      (π et non 2π : le module est symétrique)

   une ROTATION devient une translation en θ
   une HOMOTHÉTIE devient une translation en ρ

4. corrélation de phase sur les deux images log-polaires
       → (Δθ, Δρ)
       angle  = −Δθ · π / hauteur
       échelle = exp( −Δρ · log(r_max) / largeur )

5. compenser rotation et échelle sur l'image mobile
6. seconde corrélation de phase classique → translation résiduelle
```

Limite pratique : l'échantillonnage log-polaire est très inégal — précision faible aux grands rayons. Cette méthode donne un **premier alignement grossier**, à raffiner ensuite.

---

## 11. Krigeage vs RBF pour le fond de ciel

| | **RBF** | **Krigeage (ordinaire)** |
|---|---|---|
| Modèle | `s(x) = Σ λᵢ·φ(‖x−xᵢ‖)` | idem + contrainte `Σλᵢ = 1` et dérive |
| Noyau | choisi *a priori* (multiquadrique inverse, plaque mince, gaussien) | **variogramme estimé sur les données** |
| Système | `Φλ = y` | matrice bordée par les multiplicateurs de Lagrange |
| Sortie | valeur interpolée | valeur **+ variance d'estimation** |
| Coût | `O(n³)` factorisation, `O(n)` par évaluation | idem, plus l'ajustement du variogramme |

Le krigeage n'apporte un gain réel que si le variogramme est correctement ajusté — ce qui suppose suffisamment de points de fond bien répartis. Sur des images où l'objet occupe une grande partie du champ, la RBF avec régularisation est plus stable. GraXpert propose les deux, ainsi que les splines.

**Régularisation indispensable dans les deux cas** : ajouter `λ·I` à la diagonale (Tikhonov), sinon la surface oscille violemment aux bords quand les points ne couvrent pas tout le champ.

---

## 12. Assemblage de mosaïque

Non couvert dans le document principal. Trois problèmes distincts.

### 12.1 Compensation d'exposition

Les tuiles n'ont ni le même fond de ciel ni la même transmission. Ajuster des gains `gᵢ` en minimisant, sur les zones de recouvrement :

```
E = Σ_{i,j}  N_{ij} · ( gᵢ·Ī_{ij} − gⱼ·Ī_{ji} )²  +  σ⁻²·Σ_i (gᵢ − 1)²
```

où `N_{ij}` est le nombre de pixels communs et `Ī_{ij}` la moyenne de la tuile *i* sur le recouvrement. Le second terme empêche la solution dégénérée `g = 0`.

### 12.2 Recherche de couture (seam finding)

Trouver dans la zone de recouvrement le chemin minimisant la différence entre tuiles — coupe de graphe (graph-cut) ou programmation dynamique. En astro, la couture doit **éviter les étoiles brillantes**, sinon elle les coupe visiblement : pondérer le coût par le gradient local.

### 12.3 Fusion multi-bandes (Burt & Adelson 1983)

```
1. pyramide laplacienne de chaque tuile
2. pyramide gaussienne du masque de fusion
3. à chaque niveau k :   L_fusion[k] = L_a[k]·G_masque[k] + L_b[k]·(1 − G_masque[k])
4. reconstruction depuis la pyramide fusionnée
```

Principe : les basses fréquences se mélangent sur une **large** transition (invisible), les hautes fréquences sur une transition **étroite** (pas de fantôme). C'est ce qui évite à la fois la bande visible d'une fusion brutale et le flou d'une fusion linéaire large.

Pour le mode mosaïque du Seestar, le modèle géométrique doit être **homographique** — une similitude ne suffit pas dès que le champ total dépasse quelques degrés.

---

## 13. Empilement cométaire

Non détaillé dans le document principal.

```
1. recalage sur les ÉTOILES → transformations Tᵢ
2. mesure de la position du NOYAU dans la première et la dernière pose
   → vitesse apparente (vx, vy) en pixels/seconde, dans le repère de référence
3. DEUX empilements :
      A) étoiles fixes  : Tᵢ seule
                          → le noyau file, les étoiles sont ponctuelles
      B) noyau fixe     : Tᵢ composée avec la translation (−vx·Δtᵢ, −vy·Δtᵢ)
                          → le noyau est ponctuel, les étoiles filent
4. pour B, le rejet doit être AGRESSIF (sigma-clipping serré ou médiane) :
   les étoiles en mouvement relatif sont précisément les valeurs aberrantes
   que l'on veut éliminer
5. COMBINAISON
      masque doux centré sur le noyau, rayon ≈ étendue de la chevelure
      composite = A·(1 − m) + B·m
   ou, plus propre : retirer les étoiles de B par médiane, puis screen avec A
```

Le point délicat est l'étape 4 : avec peu de poses, les traînées d'étoiles ne sont pas suffisamment rejetées et laissent des résidus en pointillés autour du noyau. Il faut alors au minimum 20–30 poses, ou une combinaison médiane.

---

## 14. Récapitulatif des sources vérifiées dans cette passe

| Spécification | Source consultée |
|---|---|
| 4 noyaux Malvar | [`colour-demosaicing/malvar2004.py`](https://raw.githubusercontent.com/colour-science/colour-demosaicing/develop/colour_demosaicing/bayer/demosaicing/malvar2004.py) |
| L.A.Cosmic, paramètres et étapes | [`astroscrappy.pyx`](https://raw.githubusercontent.com/astropy/astroscrappy/main/astroscrappy/astroscrappy.pyx) · [article van Dokkum 2001](https://iopscience.iop.org/article/10.1086/323894) · [doc ccdproc](https://ccdproc.readthedocs.io/en/latest/api/ccdproc.cosmicray_lacosmic.html) |
| Fond SExtractor | [`sextractor/doc/src/Background.rst`](https://raw.githubusercontent.com/astromatic/sextractor/master/doc/src/Background.rst) · [doc en ligne](https://sextractor.readthedocs.io/en/latest/Background.html) |
| DAOFIND | [`photutils/detection/daofinder.py`](https://raw.githubusercontent.com/astropy/photutils/main/photutils/detection/daofinder.py) · [doc](https://photutils.readthedocs.io/en/stable/api/photutils.background.SExtractorBackground.html) |
| Drizzle, boxer/sgarea | [`drizzle/src/cdrizzlebox.c`](https://raw.githubusercontent.com/spacetelescope/drizzle/main/src/cdrizzlebox.c) |
| GHS, équations | [`GHS/lib/GHSStretch.js`](https://raw.githubusercontent.com/mikec1485/GHS/main/src/scripts/GeneralisedHyperbolicStretch/lib/GHSStretch.js) · [ghsastro.co.uk](https://ghsastro.co.uk/information/) |
| Hachage de quadruplets | [`astrometry.net/solver/quad-builder.c`](https://raw.githubusercontent.com/dstndstn/astrometry.net/main/solver/quad-builder.c) |

**Restent non vérifiées dans cette passe** (décrites d'après la littérature, sans consultation de source primaire) : NLM, BM3D, Reddy-Chatterji, krigeage, fusion multi-bandes, empilement cométaire. Ce sont des méthodes stables et bien documentées, mais les formules ci-dessus mériteraient un contrôle avant implémentation critique.

**Restent inaccessibles** : AutoStakkert (placement des points d'alignement et recouture), StarNet v2, StarXTerminator, BlurXTerminator — logiciels fermés, seules des descriptions rétro-analysées existent.
