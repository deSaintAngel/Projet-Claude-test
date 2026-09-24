# Données de santé, IA et agents : restructurer sans perdre le contrôle

> **But.** Étude bibliographique sur l'état actuel des architectures de données, et sur la façon de relier IA, systèmes agentiques, lac de données et bases existantes en respectant le RGPD. Elle sert de base pour proposer à une entreprise qui manipule des données de santé une restructuration de ses données.
>
> **Méthode.** Quatre axes de recherche menés en parallèle : architectures de données, IA et agents, droit, organisation. Les faits récents les plus décisifs ont été recoupés une seconde fois. Date de référence : **24 septembre 2026**.
>
> **Version illustrée.** Le fichier [`etude-architecture-donnees-sante-ia.html`](etude-architecture-donnees-sante-ia.html) contient la même étude avec des schémas dessinés.
>
> **Avertissement.** Ce document n'est pas un avis juridique. Il doit être validé par le délégué à la protection des données et par un avocat. Les limites de la méthode sont détaillées en [section 11](#11-limites-de-létude).

---

## Sommaire

1. [L'essentiel en 5 réponses](#1-lessentiel-en-5-réponses)
2. [Où en sont les architectures de données](#2-où-en-sont-les-architectures-de-données)
3. [Brancher l'IA et les agents sur les données](#3-brancher-lia-et-les-agents-sur-les-données)
4. [Ce que la loi impose à l'architecture](#4-ce-que-la-loi-impose-à-larchitecture)
5. [L'architecture cible proposée](#5-larchitecture-cible-proposée)
6. [Question 1 : une plateforme ou deux ?](#6-question-1--une-plateforme-ou-deux-)
7. [Question 2 : interne ou externe ?](#7-question-2--interne-ou-externe-)
8. [Question 3 : l'organisation entre interne et externe](#8-question-3--lorganisation-entre-interne-et-externe)
9. [Sécurité des agents : le trajet d'une question](#9-sécurité-des-agents--le-trajet-dune-question)
10. [Feuille de route](#10-feuille-de-route)
11. [Limites de l'étude](#11-limites-de-létude)
12. [Sources principales](#12-sources-principales)

---

## 1. L'essentiel en 5 réponses

| Question | Réponse courte | En clair |
|---|---|---|
| Une même plateforme pour les données et l'IA ? | **Même périmètre de confiance, pas la même machine.** | Données, modèles et agents chez le même type d'hébergeur certifié santé (HDS), dans l'UE, sous les mêmes règles d'accès et le même journal. À l'intérieur, zones séparées. L'IA vient aux données, jamais l'inverse. |
| Confier les agents à l'extérieur ? | **Déléguer la construction, jamais le contrôle.** | Un partenaire peut construire des agents, sur votre plateforme, avec du code qui vous appartient. Données, droits et porte d'entrée des agents restent chez vous. |
| Comment s'organiser ? | **Un petit noyau interne fort, des partenaires sous contrat strict.** | L'interne garde la plateforme, la sécurité, la conformité et le choix des usages. L'externe apporte modèles, outils et bras. |
| Par où commencer ? | **Cartographier, pseudonymiser, puis un seul cas d'usage en lecture seule.** | Inventaire des bases et des accès, service qui remplace les identités par des codes, premier agent qui lit sans jamais écrire. |
| Qu'est-ce qui est urgent ? | **Le 27 septembre 2026.** | Le décret du 24 mars 2026 impose alors un stockage dans l'UE ou l'EEE et une carte publique des accès possibles depuis l'étranger. |

---

## 2. Où en sont les architectures de données

En dix ans, on est passé de l'entrepôt de données rigide au **lakehouse**. Le lakehouse est un lac de données bon marché auquel on ajoute les garanties d'un entrepôt : modifications fiables, historique, schéma contrôlé. Il repose sur des formats de fichiers ouverts, lisibles par n'importe quel outil ([Armbrust et al., CIDR 2021](https://www.cidrdb.org/cidr2021/papers/cidr2021_paper17.pdf)).

La santé a développé en parallèle deux modèles propres. Dans l'**environnement sécurisé**, le chercheur vient travailler sur place. Dans le **réseau fédéré**, les données ne bougent pas et l'algorithme voyage.

| Architecture | En une phrase | Force | Limite | Pour vous |
|---|---|---|---|---|
| Entrepôt de données | Données propres, structurées à l'avance, pour les tableaux de bord. | Fiable, rapide en SQL. | Rigide. Mal adapté au texte médical, à l'imagerie et à l'IA. | Garder pour le pilotage. |
| Lac de données | Tout est stocké brut, on structure à la lecture. | Peu coûteux, souple. | Sans règles, devient un « marécage ». | Jamais seul. |
| **Lakehouse** | Un lac avec les garanties d'un entrepôt, sur formats ouverts. | Une seule copie sert l'analyse et l'IA. Moins de dépendance fournisseur. | Demande une équipe compétente. | **Socle recommandé.** |
| Data mesh | Chaque service métier possède ses données, publiées comme des « produits ». | Responsabilise, passe à l'échelle. | Exige beaucoup de maturité. Gartner le jugeait « obsolète avant maturité » en 2022 ([Atlan](https://atlan.com/gartner-data-mesh/)). | En garder l'idée de produit de données. |
| Data fabric | Une couche qui relie les sources grâce à leurs métadonnées ([Gartner](https://www.gartner.com/en/data-analytics/topics/data-fabric)). | Évite de tout déplacer. | Concept plus que produit. | Via le catalogue. |
| Environnement sécurisé de recherche | Le chercheur travaille dans une bulle ; seuls des résultats contrôlés sortent ([NHS SDE](https://digital.nhs.uk/services/secure-data-environment-service), cadre [Five Safes](https://uwe-repository.worktribe.com/output/880713/the-five-safes-a-framework-for-planning-designing-and-evaluating-data-access-solutions)). | Modèle de l'EHDS et du NHS. | Moins confortable. | Recherche et partenaires. |
| Réseau fédéré | Les données restent sur chaque site, l'algorithme voyage ([PMC](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC8514765/)). | Pas de copie centrale. | Il faut harmoniser les données avant. | Travail entre établissements. |

### Les briques qui font consensus en santé

- **FHIR pour échanger, OMOP pour analyser.** FHIR est le standard d'échange entre logiciels de santé ([HL7](https://build.fhir.org/versions.html)). OMOP est un modèle commun pour la recherche ([OHDSI](https://ohdsi.github.io/CommonDataModel/cdm54.html)). En France, le Comité stratégique des données de santé a retenu OMOP comme fondation du socle commun des entrepôts hospitaliers ([Health Data Hub](https://www.health-data-hub.fr/actualites/comite-strategique-des-donnees-de-sante-publication-des-livrables-du-groupe-de-travail)).
- **Apache Iceberg comme format de tables.** Format ouvert, lisible par de nombreux moteurs. Sa version 3 ajoute le suivi ligne à ligne de l'origine des données ([Google Open Source](https://opensource.googleblog.com/2025/08/whats-new-in-iceberg-v3.html)).
- **Un catalogue ouvert.** Apache Polaris est devenu projet de premier rang de la fondation Apache le 19 février 2026 ([Polaris](https://polaris.apache.org/blog/2026/02/19/apache-polaris-graduates-to-top-level-project/)). Unity Catalog existe en version libre ([LF AI & Data](https://lfaidata.foundation/projects/unity-catalog/)). Le catalogue devient le vrai point de dépendance, car il porte les droits et le masquage.
- **Le lignage comme preuve.** Le lignage retrace quelle donnée source a produit quel résultat. OpenLineage est le standard ouvert pour le collecter ([LF AI & Data](https://lfaidata.foundation/blog/2023/09/20/lf-ai-data-foundation-announces-graduation-of-openlineage-project/)).
- **Une couche sémantique.** On y définit une fois ce que veut dire « séjour » ou « patient actif ». Humains et agents utilisent la même définition. L'initiative Open Semantic Interchange en fait un standard ouvert ([dbt Labs](https://www.getdbt.com/blog/the-osi-spec-updates)).

> **Signal d'alarme.** Gartner prévoit que d'ici 2026, les organisations abandonneront 60 % des projets d'IA qui ne reposent pas sur des données « prêtes pour l'IA » ([Gartner, 26 février 2025](https://www.gartner.com/en/newsroom/press-releases/2025-02-26-lack-of-ai-ready-data-puts-ai-projects-at-risk)). La restructuration des données passe avant les agents.

---

## 3. Brancher l'IA et les agents sur les données

Un agent est un modèle de langage placé dans une boucle. Il réfléchit, appelle des outils, lit le résultat et recommence jusqu'à atteindre son but. Tout l'enjeu est de décider quels outils il a le droit d'appeler, et avec quelles données.

| Méthode | Ce que c'est | Intérêt | Risque principal |
|---|---|---|---|
| RAG | Le modèle cherche des passages dans vos documents avant de répondre ([Lewis et al., 2020](https://proceedings.neurips.cc/paper_files/paper/2020/file/6b493230205f780e1bc26945df7481e5-Paper.pdf)). | Pas de réentraînement, sources citables. | L'index peut être inversé pour retrouver le texte : un index de dossiers patients est une donnée de santé ([OWASP](https://cheatsheetseries.owasp.org/cheatsheets/RAG_Security_Cheat_Sheet.html)). |
| Texte vers SQL | Le modèle traduit une question en requête. | Libre-service sur les données structurées. | Requêtes fausses mais plausibles. Sur des bases d'entreprise réalistes, le meilleur agent de fin 2024 ne réussissait que 21 % des tâches ([Spider 2.0](https://spider2-sql.github.io/)). |
| Couche sémantique | L'agent interroge des concepts définis, pas des tables brutes. | Moins d'erreurs, un seul point où appliquer les droits. | Travail de modélisation au départ. |
| MCP | Protocole standard pour brancher un agent sur un outil ([Anthropic, 2024](https://www.anthropic.com/news/model-context-protocol)), confié à l'Agentic AI Foundation de la Linux Foundation le 9 décembre 2025 ([MCP](https://blog.modelcontextprotocol.io/posts/2025-12-09-mcp-joins-agentic-ai-foundation/)). | Un connecteur sert pour tous les modèles. | Descriptions d'outils piégées, détournement d'un connecteur légitime ([Invariant Labs](https://invariantlabs.ai/blog/mcp-github-vulnerability)). |
| A2A | Protocole pour que des agents se confient des tâches. Créé par Google, rejoint la même fondation en août 2026 ([AAIF](https://aaif.io/blog/a2a-joins-aaif)). | Coopération entre agents de fournisseurs différents. | Erreurs en cascade entre agents. |
| Passerelle d'agents | Point de passage unique entre agents, modèles et outils ([Kong](https://konghq.com/blog/learning-center/what-is-a-mcp-gateway)). | Identité, droits, quotas et journal au même endroit. | Point de défaillance unique si mal dimensionnée. |

### Protéger la vie privée pendant le calcul

- **Pseudonymisation.** On remplace les identités par des codes et on garde la table de correspondance à part. Les données restent personnelles au sens du RGPD, mais le risque baisse fortement ([EDPB 01/2025](https://www.edpb.europa.eu/our-work-tools/documents/public-consultations/2025/guidelines-012025-pseudonymisation_en)).
- **Apprentissage fédéré.** Le modèle voyage vers les données. Exemples réels : dix laboratoires concurrents dans [MELLODDY](https://pubs.acs.org/doi/10.1021/acs.jcim.3c00799), 71 sites sur six continents pour l'étude [FeTS](https://www.nature.com/articles/s41467-022-33407-5) sur les tumeurs cérébrales.
- **Calcul confidentiel.** Les GPU NVIDIA H100 chiffrent les données pendant le calcul ([NVIDIA](https://developer.nvidia.com/blog/announcing-confidential-computing-general-access-on-nvidia-h100-tensor-core-gpus/)). Surcoût mesuré inférieur à 5 % pour la plupart des requêtes ([arXiv](https://arxiv.org/html/2409.03992v2)).
- **Confidentialité différentielle.** Un bruit calculé est ajouté aux statistiques publiées ([NIST SP 800-226](https://www.nist.gov/news-events/news/2025/03/nist-finalizes-guidelines-evaluating-differential-privacy-guarantees-de)).
- **Données synthétiques.** Elles ne garantissent pas l'anonymat : elles protègent mal, ou perdent leur utilité ([Stadler et al., USENIX 2022](https://www.usenix.org/system/files/sec22-stadler.pdf)).
- **Chiffrement homomorphe.** Calculer sur des données chiffrées reste 10 à 100 fois plus lent. Utile pour des tâches ciblées, pas pour un grand modèle de langage ([revue 2025](https://link.springer.com/article/10.1007/s41872-025-00389-4)).

> **Règle d'or de conception.** Commencer par un enchaînement fixe d'étapes, et ne donner de l'autonomie à un agent que lorsque c'est nécessaire ([Anthropic, *Building effective agents*](https://www.anthropic.com/engineering/building-effective-agents)). Gartner prévoit que plus de 40 % des projets d'IA agentique seront annulés d'ici fin 2027 ([Gartner, juin 2025](https://www.gartner.com/en/newsroom/press-releases/2025-06-25-gartner-predicts-over-40-percent-of-agentic-ai-projects-will-be-canceled-by-end-of-2027)).

---

## 4. Ce que la loi impose à l'architecture

| Texte | Ce qu'il dit | Conséquence technique |
|---|---|---|
| RGPD art. 9, 25, 35 | Données de santé interdites de traitement sauf exceptions. Protection dès la conception. Analyse d'impact obligatoire à grande échelle ([CNIL](https://www.cnil.fr/fr/listes-des-traitements-pour-lesquels-une-aipd-est-requise-ou-non)). | Une analyse d'impact par cas d'usage d'IA. On n'envoie à un modèle que les colonnes nécessaires. |
| Transferts, [EDPB 05/2021](https://edpb.europa.eu/system/files/2023-02/edpb_guidelines_05-2021_interplay_between_the_application_of_art3-chapter_v_of_the_gdpr_v2_en_0.pdf) | Un simple accès à distance depuis un pays hors UE compte comme un transfert. | Cartographier les accès des administrateurs, du support éditeur et des API de modèles, pas seulement le lieu de stockage. |
| Certification HDS, référentiel 2024 ([ANS](https://esante.gouv.fr/espace-presse/publication-au-journal-officiel-du-referentiel-de-certification-hds-souverainete-des-donnees-et-ameliorations-du-referentiel)) | Hébergeur certifié obligatoire. Hébergement physique dans l'EEE. | Lakehouse, index de recherche, journaux contenant des questions et modèles hébergés : tout chez un hébergeur certifié. |
| [Décret n° 2026-209 du 24 mars 2026](https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000053717250) | À partir du **27 septembre 2026** : stockage UE ou EEE, carte publique des accès étrangers, contrats qui nomment les lois étrangères applicables ([Vigier Avocats](https://www.vigier-avocats.com/hebergement-des-donnees-de-sante-le-decret-du-24-mars-2026-renforce-la-souverainete-la-territorialite-et-la-transparence/)). | Exiger cette carte de chaque fournisseur de cloud, de logiciel en ligne et d'API d'IA. |
| Pseudonymisation : EDPB 01/2025 et CJUE, [EDPS c/ SRB](https://www.cliffordchance.com/insights/resources/blogs/talking-tech/en/articles/2025/09/pseudonymized-data-after-edps-v-srb.html), 4 sept. 2025 | Table de correspondance gardée à part. Pour un destinataire qui ne peut pas ré-identifier, les données peuvent ne plus être personnelles. | Service de pseudonymisation séparé et coffre de clés à part. Les zones d'IA ne reçoivent que du pseudonymisé. |
| [Avis EDPB 28/2024](https://www.edpb.europa.eu/system/files/2024-12/edpb_opinion_202428_ai-models_en.pdf) | Un modèle entraîné sur des données personnelles n'est pas anonyme par défaut. | Un modèle affiné sur vos données patients se protège comme une donnée de santé. Le RAG est souvent plus défendable. |
| [Note CNIL et CIANum sur l'IA agentique](https://www.cnil.fr/fr/ia-agentique-cnil-cianum-note), 20 juillet 2026 | Les agents amplifient les risques : mémoire persistante, circulation entre services, erreurs en cascade. | Droits minimaux par agent, mémoire limitée dans le temps, trace de chaque appel d'outil, validation humaine des actions sur les personnes. |
| AI Act, modifié par le [règlement 2026/1744](https://eur-lex.europa.eu/eli/reg/2026/1744/oj/eng) | Obligations « haut risque » repoussées au 2 décembre 2027, et au 2 août 2028 pour les dispositifs médicaux. Journaux gardés au moins 6 mois par le déployeur ([art. 26](https://ai-act-service-desk.ec.europa.eu/en/ai-act/article-26)). | Registre des cas d'usage et de leur niveau de risque. Journal horodaté et inaltérable des entrées, sorties, versions de modèle et validations humaines. |
| Règlement dispositifs médicaux ([MDCG 2025-6](https://health.ec.europa.eu/latest-updates/mdcg-2025-6-faq-interplay-between-medical-devices-regulation-vitro-diagnostic-medical-devices-2025-06-19_en)) | Une IA d'aide au diagnostic ou au traitement peut devenir un dispositif médical, soumis à marquage CE. | Séparer les agents administratifs des agents d'aide à la décision médicale. |
| EHDS, [règlement 2025/327](https://www.sanidad.gob.es/areas/saludDigital/espacioEuropeoDS/docs/OJ_L_202500327_EN_TXT.pdf) | Application générale le 26 mars 2027. Réutilisation des données à partir du 26 mars 2029, dans des environnements sécurisés d'où ne sortent que des résultats non personnels ([art. 73](https://streamlex.eu/articles/ehds-en-art-73/)). | Catalogue des jeux de données, formats standards, bulle sécurisée pour la recherche. |
| Loi SREN art. 31, [décret du 14 avril 2026](https://www.economie.gouv.fr/daj/publication-du-decret-dapplication-de-larticle-31-de-la-loi-sren-relatif-la-protection-des-donnees-dune-sensibilite-particuliere-de-letat) | Les administrations qui confient des données sensibles à un cloud doivent passer par une offre qualifiée SecNumCloud. | Obligatoire si vous traitez pour un client public. Sinon recommandé pour se protéger des lois étrangères. |
| Cloud Act et FISA (États-Unis) | Un fournisseur américain peut être contraint de livrer des données, où qu'elles soient stockées. Microsoft France l'a reconnu sous serment au [Sénat](https://www.senat.fr/compte-rendu-commissions/20250609/ce_commande_publique.html) en juin 2025. | Un cloud américain hébergé en Europe reste exposé. Des clés gérées par vous réduisent le risque sans l'annuler. |
| NIS2 | La santé est un secteur hautement critique. La loi de transposition française n'est pas encore votée : débat à l'Assemblée prévu à partir du 7 octobre 2026 ([Next](https://next.ink/brief-article/alleluia-la-transposition-de-nis2-est-enfin-a-lordre-du-jour-de-lassemblee-nationale/)). | Détection centralisée des incidents, sécurité des fournisseurs, sauvegardes isolées. |

> **À ne pas anticiper.** Le volet « données » du Digital Omnibus propose d'assouplir le RGPD pour l'IA. Il est encore en négociation en septembre 2026 ([EDPB-EDPS](https://www.edpb.europa.eu/system/files/2026-02/edpb_edps_jointopinion_202602_digitalomnibus_en.pdf)). Rien ne doit être conçu en comptant dessus.

---

## 5. L'architecture cible proposée

La donnée entre depuis les logiciels existants, perd son identité en chemin, devient un produit de données, puis n'est accessible aux agents qu'à travers une seule porte.

```mermaid
flowchart LR
  subgraph SRC[Sources existantes]
    DPI[Dossier patient]
    LAB[Laboratoire]
    IMG[Imagerie]
    FAC[Facturation · CRM]
    OLD[Bases historiques]
  end
  subgraph HDS[Périmètre de confiance · hébergeur certifié HDS · stockage UE/EEE]
    ING[Ingestion<br/>FHIR · flux continus]
    PSE[Pseudonymisation<br/>service séparé]
    KEY[(Coffre de clés<br/>accès nominatif, tracé)]
    subgraph LH[Lakehouse · format ouvert]
      BR[Bronze · brut<br/>identifiant, sans humain]
      AR[Argent · pseudonymisé<br/>normalisé OMOP]
      OR[Or · produits de données<br/>un par finalité]
    end
    SEM[Couche sémantique<br/>+ catalogue + lignage]
    LLM[Modèles d'IA hébergés<br/>GPU dédiés]
    GW{{Passerelle d'agents<br/>identité · droits · journal}}
    MCP[Outils MCP<br/>lecture seule]
    VEC[(Index de recherche)]
    LOG[[Journal d'audit unique · détection d'incidents · registre IA]]
  end
  EXT[API de modèle externe<br/>option, données anonymes]
  U1[Agents métier]
  U2[Analystes]
  U3[Chercheurs]
  U4[Partenaires]

  SRC -->|flux| ING -->|écrit| BR
  BR -->|codes à la place des identités| AR
  PSE -. applique .-> AR
  PSE -->|clés| KEY
  AR -->|sélectionne| OR --> SEM
  U1 & U2 & U3 & U4 --> GW
  GW -->|génère| LLM
  GW -->|appelle| MCP
  MCP -->|interroge| SEM
  MCP -->|cherche| VEC
  LLM -. option .-> EXT
```

| Zone | Rôle |
|---|---|
| Sources | On ne les remplace pas d'un coup. On capte leurs changements en continu vers le lakehouse. C'est la réponse aux bases multiples : une copie gouvernée au lieu de liens directs entre bases. |
| Bronze | Données brutes, encore identifiantes. Seuls les traitements automatiques y ont accès. |
| Argent | Données pseudonymisées et mises au format commun OMOP. C'est la base de travail. |
| Or | Un produit de données par finalité déclarée. Chacun a un responsable, une durée de conservation et une liste d'utilisateurs autorisés. |
| Couche sémantique et catalogue | Définitions communes, liste des jeux de données, traçabilité. C'est aussi ce qu'exigera l'EHDS en 2029. |
| Plateforme IA | Modèles hébergés sur GPU dédiés, index de recherche, registre des versions de modèles, jeux d'évaluation. |
| Passerelle d'agents | Le seul point d'entrée. Elle porte l'identité de l'utilisateur final, pas un compte technique tout-puissant. |

---

## 6. Question 1 : une plateforme ou deux ?

La vraie question est de savoir si les données sortent du périmètre de confiance pour aller vers l'IA.

```mermaid
flowchart LR
  subgraph A[A · Les données vont vers l'IA · à éviter]
    direction LR
    subgraph PA[Votre périmètre HDS]
      DA[Données de santé]
    end
    TA[IA chez un tiers<br/>index, journaux, modèle affiné restent là-bas]
    DA ==>|copie| TA
  end
  subgraph B[B · L'IA vient aux données · recommandé]
    direction LR
    subgraph PB[Votre périmètre HDS]
      DB[Données pseudonymisées] -->|lu sur place| MB[Modèle d'IA] --> CB[Contrôle de sortie]
    end
    UB[Utilisateur]
    CB -->|résultat| UB
  end
```

**Pourquoi le même périmètre**

- **Tout ce que l'IA produit reste une donnée de santé.** Un index peut être inversé. Un modèle affiné peut restituer des extraits ([EDPB 28/2024](https://www.edpb.europa.eu/system/files/2024-12/edpb_opinion_202428_ai-models_en.pdf)).
- **Le décret de mars 2026 vise tous les hébergeurs.** Un modèle hébergé qui reçoit des données de santé est concerné.
- **Moins de copies, moins de risques.** « Amener le calcul aux données » est le principe du NHS, de l'EHDS et de la Mayo Clinic, qui parle de « données derrière une vitre » ([Mayo Clinic Platform](https://www.mayoclinicplatform.org/2023/09/14/exploring-a-federated-approach-to-data-management/)).

**Pourquoi pas la même machine**

- **Les GPU se gèrent à part.** Ils coûtent cher et se dimensionnent autrement que le stockage.
- **Un agent compromis ne doit pas tout voir.** L'OWASP pose en 2026 un principe de « moindre autonomie » ([OWASP Agentic Top 10](https://genai.owasp.org/resource/owasp-top-10-for-agentic-applications-for-2026/)). Chaque agent a sa propre identité et ses droits, sur un réseau cloisonné.
- **Séparer ce qui pilote de ce qui exécute.** Règles, identités et registre d'un côté ; requêtes et calcul de l'autre ([AWS Builders' Library](https://aws.amazon.com/builders-library/static-stability-using-availability-zones)).

---

## 7. Question 2 : interne ou externe ?

Un système agentique se découpe en couches, et chaque couche a sa bonne réponse.

| Couche | Qui la tient | Pourquoi |
|---|---|---|
| Données, finalités, droits d'accès | **Interne, toujours** | Vous restez responsable de traitement au sens du RGPD. |
| Passerelle d'agents, journal, catalogue | **Interne** | C'est le point de contrôle. Le confier revient à confier les clés. |
| Plateforme technique : lakehouse, GPU | Hébergeur certifié, exploité avec vous | HDS obligatoire. Formats ouverts pour pouvoir partir. |
| Modèles d'IA | Achetés ou libres, hébergés chez vous | On choisit, on héberge, on évalue. |
| Agents et cas d'usage | Co-construits avec un partenaire | Le partenaire apporte la vitesse. Code, réglages et jeux de tests vous appartiennent. |
| Outils du marché | Achetés | Pour les usages banalisés. Contrat renforcé et analyse d'impact. |

**Ce que disent les études**

- **MIT NANDA, 2025.** Les projets avec fournisseurs ou partenaires réussiraient environ deux fois plus que les développements internes : 67 % contre 33 % ([Virtualization Review](https://virtualizationreview.com/articles/2025/08/19/mit-report-finds-most-ai-business-investments-fail-reveals-genai-divide.aspx)). C'est un indice, pas une preuve : échantillon réduit, pas de relecture par des pairs, auteurs vendeurs de solutions agentiques ([Futuriom](https://www.futuriom.com/articles/news/why-we-dont-believe-mit-nandas-werid-ai-study/2025/08)).
- **Gartner, juin 2025.** Plus de 40 % des projets agentiques annulés d'ici fin 2027, et beaucoup d'« agent washing » : environ 130 fournisseurs seulement seraient réellement agentiques.
- **McKinsey, novembre 2025.** 62 % des organisations expérimentent des agents, 23 % en déploient à l'échelle quelque part ([McKinsey](https://www.mckinsey.com/capabilities/quantumblack/our-insights/the-state-of-ai)).
- **NHS England et Palantir, contre-exemple.** Un abonnement sans propriété intellectuelle pour le NHS, un coût réévalué, un débat parlementaire en avril 2026 ([Hansard](https://hansard.parliament.uk/commons/2026-04-16/debates/2FDCA71C-D0C1-4738-BEE8-A4BDA311DB99/NHSFederatedDataPlatform)).
- **AP-HP, exemple inverse.** Entrepôt construit en interne sur des outils libres, dans un centre certifié HDS, avec un comité éthique qui inclut des patients ([AP-HP](https://eds.aphp.fr/a-propos-eds/)).

**Où héberger les modèles**

| Option | Exemples vérifiés | Avantage | Risque |
|---|---|---|---|
| Modèles libres hébergés chez vous | [gpt-oss](https://openai.com/index/introducing-gpt-oss/) sous Apache 2.0 depuis août 2025 ; [Mistral auto-hébergé](https://mistral.ai/news/le-chat-enterprise/). | Rien ne sort. Pas d'exposition aux lois étrangères. | GPU et équipe nécessaires. La [licence Llama](https://huggingface.co/meta-llama/Llama-3.2-11B-Vision) exclut les résidents de l'UE pour ses modèles multimodaux. |
| Cloud qualifié SecNumCloud | [OVHcloud Bare Metal Pod](https://corporate.ovhcloud.com/en/newsroom/news/secnumcloud-qualification-bare-metal-pod/) ; [Outscale avec Mistral](https://www.lemondeinformatique.fr/actualites/lire-outscale-et-mistral-ai-lancent-du-llm-as-a-service-en-mode-secnumcloud-94163.html) ; [S3NS](https://www.s3ns.io/en/news/premi3ns-secnumcloud-qualification), qualifié le 17 décembre 2025. | Protection reconnue par l'ANSSI. | S3NS repose sur la technologie Google : dépendance technique. |
| Qualification en cours | [Scaleway](https://www.scaleway.com/en/news/scaleway-begins-the-secnumcloud-qualification-process/), retenu en avril 2026 pour le [Health Data Hub](https://www.health-data-hub.fr/actualites/la-plateforme-des-donnees-de-sante-engage-sa-migration-vers-un-cloud-souverain-avec), certifié HDS ; [Bleu](https://www.bleucloud.fr/bleu-valide-le-j1-de-son-processus-de-qualification-secnumcloud3-2/). Aucun des deux n'est qualifié SecNumCloud à ce jour. | Certifiés HDS. | Vérifier la liste de l'ANSSI avant de signer. |
| API des grands fournisseurs | [OpenAI, résidence en Europe](https://openai.com/index/introducing-data-residency-in-europe/) ; [Anthropic, zéro rétention sur accord](https://platform.claude.com/docs/en/manage-claude/api-and-data-retention). | Modèles les plus performants. | Exposition au Cloud Act. À réserver aux données anonymisées ou non sensibles. |

---

## 8. Question 3 : l'organisation entre interne et externe

Le modèle le plus répandu est « en étoile » : un centre fixe les règles et fournit la plateforme, les équipes métier construisent leurs usages dessus ([McKinsey](https://www.mckinsey.com.br/capabilities/tech-and-ai/our-insights/a-data-leaders-operating-guide-to-scaling-gen-ai)).

| Rôle | Interne ou externe | Mission |
|---|---|---|
| Équipe plateforme de données | Interne | Lakehouse, pseudonymisation, catalogue, passerelle d'agents. |
| Comité IA et données | Interne | Direction, délégué à la protection des données, responsable sécurité, référent médical, métiers. Valide chaque cas d'usage et son niveau de risque. |
| Propriétaires de produits de données | Interne, dans les métiers | Qualité, finalité et accès de chaque produit. |
| Équipes projets IA | Mixte | Un chef de produit interne avec des développeurs partenaires. |
| Hébergeur, éditeurs de modèles | Externe | Sous contrat, avec clauses renforcées. |

**Les dix clauses à exiger de tout prestataire d'IA.** Les [clauses types européennes pour l'achat d'IA](https://iapp.org/news/a/eu-model-contractual-clauses-for-ai-procurement-a-practical-guide), mises à jour en mars 2025, sont un bon point de départ.

1. **Localisation.** Hébergement dans l'EEE, certification HDS, carte des accès depuis l'étranger.
2. **Aucun entraînement sur vos données.** Sinon le fournisseur devient responsable de traitement à part entière ([CNIL](https://www.cnil.fr/fr/determiner-la-qualification-juridique-des-fournisseurs-de-systemes-dia)).
3. **Conservation.** Zéro rétention ou durée maximale écrite, exceptions nommées.
4. **Audit.** Droit d'audit, accès aux journaux des agents, résultats des tests d'attaque.
5. **Sous-traitants.** Liste fermée, accord préalable, droit de refus.
6. **Incidents.** Délai compatible avec les 72 heures du RGPD et avec NIS2.
7. **Réversibilité.** Export des données, des réglages d'agents et des jeux de tests. Propriété du code spécifique.
8. **Propriété des questions et des réponses.** Elles vous appartiennent.
9. **Rôles AI Act.** Qui est fournisseur, qui est déployeur, et qui le devient en cas d'adaptation du modèle ([art. 25](https://www.artificial-intelligence-act.com/Artificial_Intelligence_Act_Article_25.html)).
10. **Continuité.** Que se passe-t-il si l'éditeur sous-jacent coupe les mises à jour.

Le Data Act interdit les frais de changement de fournisseur cloud à partir du 12 janvier 2027 ([Deloitte Legal](https://www.deloittelegal.de/dl/en/services/legal/perspectives/cloud-switching-eu-data-act.html)). Partir devient moins cher, à condition d'avoir prévu la sortie.

---

## 9. Sécurité des agents : le trajet d'une question

```mermaid
flowchart LR
  U[Utilisateur<br/>question en français] --> AG[Agent<br/>choisit un outil]
  AG --> GW{{Passerelle<br/>vérifie les droits}}
  GW --> T[Outil MCP<br/>lecture seule]
  T --> S[Couche sémantique<br/>vue pseudonymisée]
  S --> C[Contrôle de sortie<br/>pas de données brutes]
  C -->|réponse, avec les sources citées| U
  GW -. trace .-> J[(Journal d'audit)]
  AG -.-x|interdit| X[Envoi externe<br/>web, e-mail]
```

**L'agent qui lit des données de santé n'a aucun moyen d'en envoyer dehors.** Un agent qui réunit trois capacités peut être piégé pour faire fuiter des données : accès à des données privées, lecture de contenus non fiables, envoi vers l'extérieur. On retire toujours au moins l'une des trois ([Simon Willison](https://simonwillison.net/2025/Jun/16/the-lethal-trifecta/)).

1. **Ne jamais réunir les trois capacités dangereuses** dans un même agent.
2. **Lecture seule par défaut.** Toute écriture ou action sur une personne passe par une validation humaine ([ANSSI, avril 2024](https://messervices.cyber.gouv.fr/documents-guides/Recommandations_de_s%C3%A9curit%C3%A9_pour_un_syst%C3%A8me_d_IA_g%C3%A9n%C3%A9rative.pdf)).
3. **L'identité de l'utilisateur, pas un compte technique.** En juillet 2025, un agent branché sur une base Supabase avec un compte tout-puissant a recopié des données sensibles à cause d'un ticket piégé ([Simon Willison](https://simonwillison.net/2025/Jul/6/supabase-mcp-lethal-trifecta/)).
4. **Des outils étroits plutôt qu'ouverts.** Un outil « statistiques de séjours par service » plutôt qu'un accès SQL libre ([OWASP LLM06](https://owasp.org/www-project-top-10-for-large-language-model-applications/2_0_vulns/LLM06_ExcessiveAgency.html)).
5. **Tracer sans copier.** Journaliser chaque appel d'outil, mais désactiver la capture du texte des questions dans les outils de supervision ([OpenTelemetry](https://opentelemetry.io/blog/2026/genai-observability/)).
6. **Tester les attaques.** Consignes cachées dans un document, fuite de données, dérive d'un agent ([OWASP Agentic Top 10](https://genai.owasp.org/resource/owasp-top-10-for-agentic-applications-for-2026/)).

> **Alerte de l'ANSSI, avril 2026.** Le bulletin [CERTFR-2026-ACT-016](https://www.cert.ssi.gouv.fr/actualite/CERTFR-2026-ACT-016/) déconseille de déployer en production les outils qui automatisent le poste de travail avec un agent. Il recommande de les limiter à un bac à sable, sans données de production, secrets ni données personnelles.

---

## 10. Feuille de route

Chaque étape suppose la précédente.

1. **Cartographier.** Inventaire des bases, des flux, des accès depuis l'étranger et des fournisseurs. Registre des traitements à jour.
2. **Choisir l'hébergement.** Hébergeur certifié HDS au minimum. SecNumCloud si clients publics ou besoin d'être à l'abri des lois étrangères.
3. **Poser le socle.** Lakehouse en format ouvert, service de pseudonymisation et coffre de clés, catalogue et lignage, couche argent au format OMOP.
4. **Installer la passerelle.** Identités par agent, droits, journal unique, avant le premier agent.
5. **Premier cas d'usage.** Un agent en lecture seule sur un produit de données « or », sans risque médical. Analyse d'impact, jeux de tests, validation par le comité.
6. **Élargir.** Nouveaux cas d'usage un par un, bulle sécurisée pour la recherche, préparation au catalogue EHDS.

| Date | Ce qui entre en application |
|---|---|
| 27 sept. 2026 | Décret sur l'hébergement des données de santé : stockage UE ou EEE, carte des accès étrangers, contrats renforcés. |
| 7 oct. 2026 | Début prévu du débat à l'Assemblée sur la transposition de NIS2. |
| 12 janv. 2027 | Data Act : fin des frais de changement de fournisseur cloud. |
| 26 mars 2027 | EHDS : application générale et désignation des organismes nationaux d'accès aux données. |
| 2 déc. 2027 | AI Act : obligations des systèmes à haut risque de l'annexe III. |
| 2 août 2028 | AI Act : IA intégrée à des produits réglementés, dont les dispositifs médicaux. |
| 26 mars 2029 | EHDS : début de la réutilisation des données via les environnements sécurisés. |

---

## 11. Limites de l'étude

- **Méthode.** Le réseau de l'environnement de recherche bloquait la lecture complète de la plupart des pages. Les faits viennent des extraits des moteurs de recherche, recoupés entre plusieurs sources. Les textes officiels n'ont pas été lus en entier.
- **À revérifier sur la source officielle.** Statut SecNumCloud de Scaleway et de Bleu sur la liste de l'ANSSI. Texte exact du règlement 2026/1744 sur EUR-Lex. Version finale des lignes directrices européennes sur la pseudonymisation. Désignation officielle de l'organisme français d'accès aux données de santé pour l'EHDS.
- **Chiffres fragiles.** Les 67 % contre 33 % de l'étude MIT NANDA. Les coûts réévalués du contrat NHS et Palantir.
- **Contexte américain mouvant.** La section 702 de la loi FISA a expiré en juin 2026, mais les autorisations déjà accordées courent jusqu'en mars 2027 ([Brennan Center](https://www.brennancenter.org/our-work/research-reports/section-702-foreign-intelligence-surveillance-act-fisa-2026-resource-page)). Le Cloud Act reste en vigueur. L'accord de transfert UE et États-Unis a été validé par le Tribunal de l'UE le 3 septembre 2025 ([CURIA](https://curia.europa.eu/site/upload/docs/application/pdf/2025-09/cp250106en.pdf)), mais un pourvoi est pendant devant la Cour de justice.
- **Question ouverte.** Aucune doctrine officielle ne dit encore si une API de modèle d'IA qui reçoit des données de santé relève elle-même de la certification HDS. Par prudence, l'étude la traite comme telle.

---

## 12. Sources principales

Les liens sont cités dans le texte, section par section. Compléments non cités plus haut :

- Databricks, [Architecture medallion](https://docs.databricks.com/aws/en/lakehouse/medallion)
- dbt Labs, [Les quatre principes du data mesh](https://www.getdbt.com/blog/the-four-principles-of-data-mesh)
- TEHDAS, [Spécifications des environnements sécurisés de l'EHDS](https://tehdas.eu/results/tehdas2-publishes-new-specifications-for-secure-processing-environments-under-the-ehds/)
- CNIL, [Référentiel entrepôts de données de santé](https://www.legifrance.gouv.fr/jorf/id/JORFTEXT000044239566), délibération 2021-118
- CNIL, [Statut d'un modèle d'IA au regard du RGPD](https://www.cnil.fr/fr/ia-analyser-le-statut-dun-modele-dia-au-regard-du-rgpd)
- CNIL, [Refonte des méthodologies de référence MR-001 et MR-003](https://www.cnil.fr/fr/recherche-en-sante-la-cnil-met-jour-et-elargit-le-champ-des-methodologies-de-reference-001-et-003), 2026
- ANSSI, [Référentiel SecNumCloud 3.2](https://cyber.gouv.fr/sites/default/files/document/secnumcloud-referentiel-exigences-v3.2.pdf)
- White & Case, [Entrée en vigueur de l'Omnibus IA](https://www.whitecase.com/insight-alert/eu-ai-omnibus-enters-force-amending-ai-act)
- MCP, [Spécification du 28 juillet 2026](https://blog.modelcontextprotocol.io/posts/2026-07-28/)
- Beurer-Kellner et al., [Patrons de conception contre l'injection de consignes](https://arxiv.org/abs/2506.08837)
- NIST, [AI 600-1, profil IA générative](https://nvlpubs.nist.gov/nistpubs/ai/NIST.AI.600-1.pdf)
- OWASP, [Top 10 LLM 2025](https://owasp.org/www-project-top-10-for-large-language-model-applications/assets/PDF/OWASP-Top-10-for-LLMs-v2025.pdf)
- a16z, [Comment 100 DSI achètent et construisent l'IA](https://a16z.com/ai-enterprise-2025/)
- Microsoft Learn, [Responsabilité partagée pour les agents](https://learn.microsoft.com/en-us/azure/security/fundamentals/shared-responsibility-ai-agent)
