# Construire un système agentique 100 % local et open source — Recherche approfondie

> **But du document.** Comprendre en profondeur *comment fonctionnent les agents IA* (raisonnement, recherche sémantique, exécution d'outils, architecture) et disposer d'une **architecture de référence concrète, 100 % locale et open source** pour un cas d'usage précis : un agent qui interroge un **dictionnaire de données** (tables + colonnes documentées en Markdown), fait le **mappage sémantique** entre une question métier en langage naturel et les bonnes colonnes, puis génère du **pseudo-code Python**.
>
> **Méthode.** Synthèse de 5 axes de recherche menés en parallèle, avec recoupement multi-sources et vérification adversariale des affirmations. Chaque section pointe ses sources primaires.
>
> **Note de fiabilité.** Au moment de la collecte, l'accès direct au contenu de certaines pages (fetch HTML) était bloqué (HTTP 403) ; les chiffres précis (scores de benchmarks, VRAM) proviennent d'extraits de recherche recoupés entre plusieurs sources et doivent être reconfirmés sur la source primaire avant une décision d'architecture engageante. Les points incertains sont signalés par ⚠️.

---

## Table des matières

1. [Vue d'ensemble : qu'est-ce qu'un agent ?](#1-vue-densemble)
2. [Raisonnement & exploration (ReAct, CoT, ToT, Reflexion)](#2-raisonnement--exploration)
3. [Alignement sémantique & mappage (embeddings, recherche hybride, reranking)](#3-alignement-sémantique--mappage)
4. [Exécution & outils (function calling, sortie structurée, état, fallback)](#4-exécution--outils)
5. [Architecture & contrôle (workflows, graphes d'état, critères d'arrêt)](#5-architecture--contrôle)
6. [La stack 100 % locale open source (moteurs, modèles, matériel)](#6-la-stack-100--locale-open-source)
7. [MCP (Model Context Protocol)](#7-mcp--model-context-protocol)
8. [Le cas d'usage : agent sur dictionnaire de données + qmd](#8-le-cas-dusage--dictionnaire-de-données--qmd)
9. [Architecture de référence recommandée](#9-architecture-de-référence-recommandée)
10. [Feuille de route & pièges à éviter](#10-feuille-de-route--pièges-à-éviter)
11. [Sources](#11-sources)

---

## 1. Vue d'ensemble

Un **agent IA** = un LLM placé dans une **boucle** où il peut *raisonner*, *appeler des outils* (function calling), *observer* les résultats, et *décider* de la suite — jusqu'à atteindre un critère d'arrêt. C'est la combinaison de quatre briques :

| Brique | Rôle | Concepts clés |
|---|---|---|
| **Raisonnement** | Décider quoi faire | ReAct, CoT, ToT, Reflexion |
| **Mémoire sémantique** | Retrouver le bon contexte | Embeddings, recherche hybride, reranking (RAG) |
| **Outils** | Agir sur le monde | Function calling, sortie structurée, MCP |
| **Orchestration** | Contrôler la boucle | Graphes d'état, critères de convergence |

**Distinction fondamentale (Anthropic).** Il faut séparer :
- **Workflow** : LLM + outils orchestrés par des **chemins de code prédéfinis** → prévisible, fiable, à privilégier quand la tâche est bien définie.
- **Agent** : le LLM **dirige lui-même** son processus et son usage d'outils → flexible mais moins prévisible.

Le conseil central d'Anthropic : **commencer le plus simple possible**, n'ajouter de l'autonomie (un vrai agent en boucle) que lorsque le workflow plus simple ne suffit plus. ([Anthropic, *Building Effective Agents*](https://www.anthropic.com/research/building-effective-agents))

Pour le cas d'usage « dictionnaire de données », cela signifie : **la majorité du système peut être un workflow déterministe** (récupérer le contexte → générer le code), et l'« agentivité » se limite à la décision *« de quelles colonnes ai-je besoin ? »* et à l'auto-vérification.

---

## 2. Raisonnement & exploration

### 2.1 Chain of Thought (CoT)
- **Origine.** Wei et al., 2022, *Chain-of-Thought Prompting Elicits Reasoning in LLMs*. ([arXiv 2201.11903](https://arxiv.org/abs/2201.11903))
- **Mécanisme.** On pousse le modèle à émettre des **étapes de raisonnement intermédiaires** avant la réponse. Variante *zero-shot* : ajouter « **Let's think step by step** » (Kojima et al., 2022). ([Learn Prompting](https://learnprompting.org/docs/intermediate/zero_shot_cot))
- **Forces.** Gains importants et peu coûteux sur le raisonnement multi-étapes ; améliore l'interprétabilité.
- **Faiblesses.** Capacité **émergente à grande échelle** (~100 Md+ de paramètres) ; chemin **linéaire unique** non ancré → peut halluciner et propager une erreur initiale.
- **Quand l'utiliser.** Baseline par défaut, à faible coût, dès qu'une tâche demande plusieurs étapes. ⚠️ Sur les modèles récents « reasoning-tuned », le CoT explicite apporte parfois moins (le modèle raisonne déjà en interne — [arXiv 2506.07142](https://arxiv.org/abs/2506.07142)).

### 2.2 ReAct (Reason + Act) — *le patron canonique de l'agent*
- **Origine.** Yao et al., 2022/2023. ([arXiv 2210.03629](https://arxiv.org/abs/2210.03629), [page projet](https://react-lm.github.io/))
- **Mécanisme.** Boucle **Thought → Action → Observation** : le raisonnement guide l'appel d'outil, l'observation (résultat de l'outil) **ancre** le raisonnement suivant.
- **Forces.** Réduit les hallucinations du CoT pur en injectant des faits externes ; très efficace sur les tâches interactives/outillées ; **frugal en données** (1-2 exemples battent des baselines entraînées : +34 % sur ALFWorld, +10 % sur WebShop). ([Google Research](https://research.google/blog/react-synergizing-reasoning-and-acting-in-language-models/))
- **Faiblesses.** Dépend de la qualité des outils ; peut **boucler** ou se bloquer ; plus de tokens/latence que le CoT.
- **Quand l'utiliser.** **Dès qu'il faut appeler des outils ou récupérer de l'information** — c'est exactement votre cas (appeler `query()` sur le dictionnaire).

### 2.3 Tree of Thoughts (ToT)
- **Origine.** Yao et al., 2023 (NeurIPS). ([arXiv 2305.10601](https://arxiv.org/abs/2305.10601), [code](https://github.com/princeton-nlp/tree-of-thought-llm))
- **Mécanisme.** Généralise le CoT en **arbre de recherche** : à chaque étape, le LLM génère plusieurs « pensées » candidates, **auto-évalue** chaque état (score ou vote), et navigue par **BFS/DFS** avec **lookahead et backtracking** (revenir en arrière sur une branche sans issue).
- **Forces.** Gros gains sur les problèmes à fort espace de recherche (Game of 24 : **~74 % vs ~4 %** pour le CoT). ([HF Papers](https://huggingface.co/papers/2305.10601))
- **Faiblesses.** **Beaucoup d'appels LLM** → coût/latence élevés ; nécessite un évaluateur spécifique à la tâche ; **surdimensionné** pour des tâches simples.
- **Quand l'utiliser.** Problèmes type puzzle/planification avec états vérifiables et impasses à élaguer. **Probablement inutile** pour votre mappage de colonnes (préférez ReAct + reranking).

### 2.4 Reflexion / Self-Reflection / Self-Correction
- **Origine.** Shinn et al., 2023 (NeurIPS), *Reflexion: Language Agents with Verbal Reinforcement Learning*. ([arXiv 2303.11366](https://arxiv.org/abs/2303.11366), [code](https://github.com/noahshinn/reflexion))
- **Mécanisme.** Trois composants — **Actor** (agit), **Evaluator** (note la trajectoire), **Self-Reflection** (transforme la note en **feedback verbal** stocké en mémoire épisodique). L'agent **réessaie** en se conditionnant sur ces réflexions. **Aucune mise à jour de poids.** ([Prompting Guide](https://www.promptingguide.ai/techniques/reflexion))
- **Résultat phare.** 91 % pass@1 sur HumanEval — **mais grâce à des tests unitaires exécutables** comme signal, pas par pure introspection.

> ⚠️ **Point contesté et crucial.** Huang et al. (Google DeepMind, ICLR 2024), *LLMs Cannot Self-Correct Reasoning Yet* ([arXiv 2310.01798](https://arxiv.org/abs/2310.01798)) : l'**auto-correction intrinsèque** (le modèle se corrige sans feedback externe) **n'améliore pas et dégrade souvent** le raisonnement. La correction n'aide que **guidée par un oracle** (tests, vérité terrain). Le « débat multi-agents » peut même **perdre** face à un simple *self-consistency* à budget égal.
>
> **Conséquence pour votre projet :** ne comptez pas sur l'agent pour « se relire » seul. Donnez-lui un **signal externe vérifiable** — par ex. *exécuter* le code généré contre un schéma, ou valider que les colonnes citées **existent réellement** dans le dictionnaire. C'est ça, le « deterministic fallback » utile.

**Synthèse de référence :** Lilian Weng, *LLM Powered Autonomous Agents* ([Lil'Log](https://lilianweng.github.io/posts/2023-06-23-agent/)).

---

## 3. Alignement sémantique & mappage

C'est le cœur de votre « blocage » : faire correspondre une question métier (ex. *« calculer l'absentéisme »*) aux bonnes colonnes documentées.

### 3.1 Embeddings & similarité
- Un **embedding** projette un texte dans un vecteur de haute dimension qui capture le **sens**.
- La **similarité cosinus** mesure l'angle entre deux vecteurs (= produit scalaire / produit des normes), de −1 à 1. Elle compare la **direction, pas la magnitude** → robuste à la longueur des textes. Deux textes de sens proche **sans mot commun** obtiennent un score élevé. ([TigerData](https://www.tigerdata.com/learn/understanding-cosine-similarity))

### 3.2 Dense vs sparse, et pourquoi l'**hybride** gagne
- **Dense (vecteurs)** : excellent sur le **paraphrasé**/sémantique, sans recouvrement de mots-clés.
- **Sparse (BM25, mots-clés)** : excellent sur les **correspondances exactes** — identifiants, codes, noms de colonnes rares, termes que l'embedding gère mal.
- **Recherche hybride** = on lance **les deux** et on fusionne. La fusion standard est **RRF (Reciprocal Rank Fusion)** : `score(d) = Σ 1/(k + rang(d))`, **k = 60** par défaut. RRF travaille sur les **rangs, pas les scores bruts** → robuste à l'incompatibilité d'échelle BM25/cosinus. C'est le défaut d'Elasticsearch et de Qdrant. ([Qdrant](https://qdrant.tech/articles/hybrid-search/), [Weaviate](https://weaviate.io/blog/hybrid-search-explained))

> **Pourquoi c'est exactement votre besoin :** un nom de colonne (`taux_absenteisme`) se trouve par BM25 ; une question reformulée (*« combien de jours non travaillés »*) se trouve par le dense. L'hybride couvre les deux.

### 3.3 Reranking (cross-encoder) — le « tri des pépites »
- Un **reranker** prend la paire *(question, document)* en **une seule entrée** et sort un score de pertinence — l'attention modélise directement l'interaction. Il corrige le défaut du bi-encodeur (« similaire ≠ pertinent »).
- **Patron standard en deux étapes** : le bi-encodeur récupère le **top-20+** (rappel), le cross-encoder rescore et garde le **top-3** (précision). Gains rapportés : hybride + reranking, **+17 % Recall@5** vs hybride seul. ([Pinecone](https://www.pinecone.io/learn/series/rag/rerankers/))
- **Reranker open source de référence :** `BAAI/bge-reranker-v2-m3` (~278M params, **multilingue**, donc OK français).

### 3.4 Metadata filtering
- Les bases vectorielles attachent des **métadonnées** (le « payload » chez Qdrant) à chaque vecteur et **filtrent** (ET/OU, plages numériques, texte) pour réduire l'espace de recherche. Le **pré-filtrage** améliore précision *et* performance. ([Qdrant filtering](https://qdrant.tech/documentation/search/filtering/))
- Pour vous : filtrer par `table`, `domaine_métier`, `type_donnée` avant la recherche vectorielle.

### 3.5 Modèles d'embeddings locaux (open source)

| Modèle | Dim | Contexte | Langues | Note |
|---|---|---|---|---|
| **BGE-M3** (BAAI) | 1024 | 8192 | 100+ (FR) | **Sort dense + sparse + ColBERT en un seul passage** → hybride avec un seul modèle. **Recommandé.** |
| multilingual-e5-large | 1024 | ⚠️ 512 | ~100 (FR) | Solide mais contexte court ; préfixes `query:`/`passage:`. |
| nomic-embed-text v1.5 | 64–768 | 8192 | Anglais surtout | Long contexte, petit (137M). |
| gte-large-en-v1.5 | 1024 | 8192 | Anglais | SOTA-pour-sa-taille (variante multilingue dispo). |

Benchmark de référence : **MTEB** (HuggingFace). ⚠️ Le n°1 change souvent (Gemini, Qwen3-Embedding-8B, Nemotron-8B selon les snapshots) — vérifiez le leaderboard live avant de figer le choix. ([MTEB](https://modal.com/blog/mteb-leaderboard-article), [BGE-M3](https://bge-model.com/bge/bge_m3.html))

### 3.6 Bases vectorielles locales

| Base | Profil | Pour vous |
|---|---|---|
| **Qdrant** (Rust) | **Hybride natif** (dense+sparse, RRF), filtrage payload puissant, monte en charge | **Recommandé** |
| Chroma | Le plus simple (`pip install chromadb`), proto < ~1M vecteurs | Pour prototyper |
| FAISS (Meta) | Bibliothèque ANN brute, pas de serveur/métadonnées | Index embarqué |
| LanceDB | Embarqué, in-process, zéro serveur | Desktop/edge |
| pgvector | Extension Postgres (HNSW) | Si déjà sur Postgres |
| Milvus | Très grande échelle, distribué | Surdimensionné ici |

### 3.7 Chunking de la doc Markdown
- **Par en-têtes** (`#`/`##`/`###`) : garder le contenu sous chaque titre ensemble, et **stocker la hiérarchie d'en-têtes en métadonnée** → préserve la structure et s'allie au metadata filtering.
- Taille ~**400–512 tokens**, **~15 % de chevauchement**. ([Firecrawl chunking](https://www.firecrawl.dev/blog/best-chunking-strategies-rag))

> **Pipeline cible :** chunk Markdown (par en-tête) → embed BGE-M3 (dense+sparse) → Qdrant hybride (RRF + pré-filtre métadonnées) top-20 → bge-reranker-v2-m3 → **top-3 colonnes** envoyées à l'agent.

---

## 4. Exécution & outils

### 4.1 Function calling / Tool use
- **Standard de fait :** l'API `tools` compatible OpenAI. Le client envoie `messages` + un tableau `tools` (chacun = JSON Schema `name`/`description`/`parameters`) ; le modèle répond avec des `tool_calls` (`name` + `arguments` JSON) ; l'app exécute et renvoie le résultat comme message `tool`. ([Ollama OpenAI-compat](https://docs.ollama.com/api/openai-compatibility))
- **Exposition par runtime :**
  - **Ollama** : support natif depuis v0.3.0, endpoint `/v1/chat/completions` avec `tools`. ([Ollama tools](https://ollama.com/blog/tool-support))
  - **llama.cpp** : `llama-server --jinja`. Handlers **natifs** pour Llama 3.1/3.3, Qwen 2.5, Hermes 2/3, Functionary, Mistral, DeepSeek ; **handler générique** en repli. ([doc function-calling](https://github.com/ggml-org/llama.cpp/blob/master/docs/function-calling.md))
  - **vLLM** : `--enable-auto-tool-choice` + `--tool-call-parser` (`hermes`, `llama3_json`, `mistral`, `qwen3_coder`…). ([vLLM tools](https://docs.vllm.ai/en/stable/features/tool_calling/))

> ⚠️ **Le tool calling est la capacité la moins uniforme** entre modèles locaux : certains émettent du JSON malformé ou se dégradent au-delà de ~3 outils. D'où l'importance du **décodage contraint** ci-dessous.

### 4.2 Quels modèles open-weight pour le tool calling
- **Benchmark de référence : BFCL** (Berkeley Function-Calling Leaderboard) — évaluation par AST + tests exécutables, couvre appels simple/parallèle/multiple/multi-tours **et la détection de non-pertinence** (savoir *ne pas* appeler). ([Gorilla/BFCL](https://gorilla.cs.berkeley.edu/blogs/8_berkeley_function_calling_leaderboard.html))
- **Familles solides :** Llama 3.1/3.3, Qwen2.5/Qwen3 (templates `<tool_call>` Hermes-style), Hermes 2/3 (NousResearch), Functionary, Mistral/Mistral Nemo, IBM Granite, xLAM (Salesforce). ⚠️ Chiffres BFCL (ex. Llama 3.1 : 405B ~88,5 %, 70B ~84,8 %, 8B ~76,1 %) = directionnels, à revérifier live.

### 4.3 Sortie structurée & décodage contraint — *la garantie*
- **Principe :** le décodage contraint applique un **masque sur les logits avant l'échantillonnage** : tout token qui violerait le format est mis à −∞ (probabilité nulle). Le modèle **ne peut physiquement pas** émettre un token invalide → **sortie garantie conforme** au schéma, sans retry ni validation a posteriori. ([llama.cpp grammars](https://deepwiki.com/ggml-org/llama.cpp/8.1-grammar-and-structured-output))
- **Deux nuances :** (1) la grammaire **ne contraint que la sortie**, elle n'est pas injectée dans le prompt → décrivez quand même la structure attendue ; (2) garantir la **validité structurelle** ≠ garantir la **correction sémantique** des valeurs.

| Outil | Mécanisme | Où |
|---|---|---|
| **Grammaires GBNF** | JSON Schema → GBNF ; `--json-schema`/`--grammar` | llama.cpp / llama-cpp-python |
| **XGrammar** | Automate à pile, masques < 40 µs, **backend par défaut de vLLM** | vLLM, SGLang ([arXiv 2411.15100](https://arxiv.org/abs/2411.15100)) |
| **Outlines** | Pydantic → JSON Schema → FSM ; « no validation failures, no retries » | transformers, llama.cpp, vLLM |
| **lm-format-enforcer** | Enforcement caractère par caractère | vLLM, transformers |

- **vLLM** : `guided_json`, `guided_choice`, `guided_regex`, `guided_grammar`, + `response_format: json_schema`. ([vLLM structured](https://docs.vllm.ai/en/v0.9.2/features/structured_outputs.html))
- **Tool calls garantis valides :** llama.cpp utilise des **« lazy grammars »** — la grammaire (dérivée du schéma des paramètres de l'outil) s'active dès que le modèle commence un tool call et **force des arguments JSON valides et typés**. ([PR #9639](https://github.com/ggml-org/llama.cpp/pull/9639))

### 4.4 Gestion d'état & deterministic fallback
- **État/mémoire :** court terme (tours récents) vs long terme (faits/préférences). Un **routeur à règles** léger peut taguer les requêtes et n'injecter que la mémoire pertinente.
- **Deterministic fallback :** découpler un **flux sémantique** (raisonnement LLM) d'un **flux runtime déterministe** (exécution) ; quand le LLM dérape, retomber sur une **logique à règles**. ([Rasa](https://rasa.com/blog/llm-chatbot-architecture))
- **À retenir :** *décodage contraint + parser déterministe = le fallback le plus robuste*. Si le LLM échoue à produire un appel valide, la grammaire force la validité, sinon on bascule sur un chemin par défaut.

---

## 5. Architecture & contrôle

### 5.1 Les 5 patrons d'Anthropic (du plus simple au plus autonome)
1. **Prompt chaining** — séquence fixe d'étapes, chaque appel traite la sortie du précédent (avec des « portes » programmatiques optionnelles).
2. **Routing** — classer l'entrée et router vers un prompt/outil spécialisé.
3. **Parallelization** — sous-tâches en parallèle (sectioning) ou vote/agrégation.
4. **Orchestrator-workers** — un LLM central découpe dynamiquement, délègue à des workers, synthétise.
5. **Evaluator-optimizer** — un LLM génère, un autre évalue et renvoie un feedback en boucle.

([Anthropic, *Building Effective Agents*](https://www.anthropic.com/research/building-effective-agents))

### 5.2 Agents à base de graphe : LangGraph
- **3 primitives :** **State** (TypedDict partagé), **Nodes** (fonctions Python qui lisent l'état et renvoient des mises à jour), **Edges** (transitions directes ou **conditionnelles**).
- **Le différenciateur = les cycles** : « un LLM dans une boucle for » = un agent. Une **edge conditionnelle** inspecte l'état et renvoie le nœud suivant (implémente *« encore un outil ou on s'arrête ? »*). ([LangChain](https://www.langchain.com/blog/langgraph), [concepts](https://machinelearningplus.com/gen-ai/langgraph-graph-concepts-nodes-edges-state/))
- **Alternatives :** LlamaIndex Workflows (événementiel), **smolagents** (HuggingFace, « agents qui pensent en code », noyau ~1000 lignes), CrewAI (rôles/objectifs), AutoGen (multi-agent), Pydantic AI (sorties typées/validées), Haystack (pipelines).

### 5.3 Critères de convergence / early stopping
**Toujours plafonner les itérations** pour éviter les boucles infinies :
- **LangGraph** : `recursion_limit` (défaut **25** super-steps) ; dépassement → erreur `GRAPH_RECURSION_LIMIT`. ([doc](https://docs.langchain.com/oss/python/langgraph/errors/GRAPH_RECURSION_LIMIT))
- **smolagents** : `max_steps` (défaut **20** ; ⚠️ valait 6 dans les premières versions 1.x — à vérifier sur votre version).
- Plus : signal de **réponse finale** émis par le modèle, et **edges conditionnelles** custom (ex. « le top-1 reranké dépasse un seuil de score → on arrête »).

---

## 6. La stack 100 % locale open source

### 6.1 Moteurs d'inférence

| Moteur | Profil | Quand |
|---|---|---|
| **Ollama** (wrappe llama.cpp) | Le plus simple, gestion de modèles, API OpenAI-compat | Démarrage / 1 utilisateur |
| **llama.cpp** (`llama-server`) | C++ léger, CPU/GPU conso/Apple Silicon, GGUF, latence inter-token stable à faible charge | Mono-machine, contrôle fin |
| **vLLM** | **PagedAttention + continuous batching**, ~35× le débit de llama.cpp **en charge concurrente** ⚠️, GPU datacenter | Multi-utilisateurs / prod |
| **LM Studio** | GUI, GGUF | Desktop, exploration |

⚠️ Le « 35×/44× vs llama.cpp » est un benchmark **en charge concurrente** ; à un seul utilisateur, llama.cpp égale ou bat vLLM en latence. ([Red Hat](https://developers.redhat.com/articles/2025/09/30/vllm-or-llamacpp-choosing-right-llm-inference-engine-your-use-case))

### 6.2 Modèles open-weight pour agents/raisonnement (2024–2025)
- **Qwen2.5 / Qwen3** — dense + MoE, **modes thinking/non-thinking** commutables, excellent tool calling. Très bon choix par défaut pour un agent.
- **Llama 3.1 / 3.3** — 3.3 70B = 70B local de référence avec tool calling fiable.
- **DeepSeek-R1** — modèle de raisonnement, **licence MIT**, 6 distillations denses (1.5B, 7B, 8B, 14B, 32B, 70B). ([HF](https://huggingface.co/deepseek-ai/DeepSeek-R1))
- **Mistral/Mixtral** — bon en function-calling + JSON. **Phi** — petits modèles efficaces.

⚠️ Ignorez les sources SEO citant « Qwen 3.6 / 3.5 », « Gemma 4 », « DeepSeek V4 » — non vérifiés / probablement fabriqués.

### 6.3 Quantification
- **GGUF Q4_K_M** : 4-bit, ~92 % de qualité retenue, idéal CPU/GPU conso/Apple Silicon → **défaut recommandé**.
- **AWQ** (~95 %) : optimal GPU-only (vLLM). **GPTQ** (~90 %) : orienté débit NVIDIA. ⚠️ Pourcentages issus de blogs, directionnels.

### 6.4 Guide matériel indicatif (Q4_K_M, 1 GPU ; ajouter le cache KV selon le contexte)

| Taille | VRAM approx. | GPU typique | Note |
|---|---|---|---|
| **7B / 8B** | ~6–9 Go | RTX 3060/4060 (8–12 Go) | Confortable ; CPU-only faisable avec 16 Go RAM |
| **14B** | ~9–12 Go | RTX 4070/4080 (12–16 Go) | **Sweet spot agent local** (ex. Qwen3-14B) |
| **32B** | ~20–24 Go | RTX 3090/4090 (24 Go) | Carte 24 Go nécessaire |
| **70B** | ~35–40 Go | A6000 48 Go ou 2×24 Go | Workstation / multi-GPU |

⚠️ Les chiffres VRAM varient selon les hypothèses de cache KV/contexte — indicatifs, à valider par modèle. ([localllm.in](https://localllm.in/blog/ollama-vram-requirements-for-local-llms))

---

## 7. MCP — Model Context Protocol

- **Quoi & origine.** Standard ouvert introduit par **Anthropic en novembre 2024** pour standardiser la connexion des LLM aux outils/données externes (résout le problème « N×M » des intégrations sur mesure). Réutilise des idées du Language Server Protocol. ([Anthropic](https://www.anthropic.com/news/model-context-protocol), [spec](https://modelcontextprotocol.io/), [Wikipedia](https://en.wikipedia.org/wiki/Model_Context_Protocol))
- **Architecture.** Une application **hôte** contient un **client** MCP, qui se connecte à un ou plusieurs **serveurs** MCP. Messagerie en **JSON-RPC 2.0**.
- **Transports.** **stdio** (sous-processus local — typique pour l'usage local) et **HTTP** (« Streamable HTTP » ; l'ancien HTTP+SSE est *legacy*).
- **Primitives exposées par le serveur :** **Tools** (fonctions appelables par le modèle), **Resources** (données lisibles), **Prompts** (gabarits réutilisables).
- **Comment l'agent consomme les Tools :** le client appelle `tools/list` pour découvrir les schémas → les convertit au format function-calling natif du LLM → le modèle émet un tool call → le client envoie `tools/call` au serveur → le résultat repart dans la boucle.
- **Adoption.** OpenAI a adopté MCP en **mars 2025** ; en **décembre 2025**, Anthropic a donné MCP à l'**Agentic AI Foundation** (Linux Foundation). SDK officiels : Python, TypeScript, Java, Kotlin, C#, Rust, Swift.
- **Intégration locale (Ollama/LangGraph).** Patron documenté : créer le serveur avec **FastMCP** (SDK Python), lancer un client en stdio, lister les outils, les convertir au format Ollama, faire tourner la boucle ; **`langchain-mcp-adapters`** branche les outils MCP dans LangGraph. ([guide](https://medium.com/the-ai-forum/understanding-the-mcp-workflow-building-a-local-mcp-client-using-ollama-and-langchain-mcp-5997b8a5fded))

---

## 8. Le cas d'usage : dictionnaire de données + qmd

### 8.1 Le besoin
Un agent qui, sur une question métier (*« calculer l'absentéisme »*) :
1. interroge le **dictionnaire de données** (tables/colonnes documentées en Markdown),
2. fait le **mappage sémantique** vers les bonnes colonnes,
3. génère du **pseudo-code Python**.

C'est un cas **RAG + agent** quasi-canonique : la difficulté n'est pas le raisonnement mais le **rappel sémantique** sur votre documentation → exactement ce que résout l'hybride BM25 + vecteurs + reranking (§3).

### 8.2 qmd — VÉRIFICATION : **l'outil existe réellement** ✅

Votre description est **substantiellement exacte**. L'outil canonique est :

- **`tobi/qmd`** — <https://github.com/tobi/qmd> — par **Tobi Lütke** (compte GitHub `tobi`, CEO de Shopify). Décrit comme *« un moteur de recherche on-device pour tout ce dont vous avez besoin de vous souvenir : indexez vos notes Markdown, transcriptions, documentation, bases de connaissances »*.
- **Capacités vérifiées — elles correspondent à chacune de vos affirmations :**
  - ✅ **Recherche hybride** : BM25 plein-texte (SQLite **FTS5**) + vectoriel + **reranking par LLM**.
  - ✅ **Modèles locaux résidents en mémoire** : GGUF via node-llama-cpp / sqlite-vec, avec un **mode daemon/HTTP qui garde les modèles chargés en permanence**. Modèles par défaut : EmbeddingGemma-300M ou **Qwen3-Embedding-0.6B** (embeddings), **Qwen3-Reranker-0.6B** (rerank), + un modèle ~1.7B d'expansion de requête.
  - ✅ **Mode serveur MCP natif** exposant un **outil `query`** (avec sous-requêtes typées lexical/vector/hyde) + `get`/`multi_get`.
  - **Techno/install :** TypeScript/Node.js ; `npm install -g @tobilu/qmd` (ou `bun`).

- **Désambiguïsation (votre inquiétude).** « qmd » entre bien en collision avec les fichiers **Quarto `.qmd`** (sans rapport), mais le **moteur de recherche** que vous décrivez est un projet distinct et réel. Plusieurs implémentations existent :
  - `ehc-io/qmd` (TS, miroir proche), `qntx-labs/qmd` (réimplémentation **Rust** + crate `qmd-mcp`, ~32 ★), `iomgaa` **qmd sur PyPI** (port **Python**, crédite tobi/qmd), `hjanuschka/pi-qmd`.

> ⚠️ **Réserves importantes.**
> - **Maturité.** Projet **récent (~2025–2026), peu d'étoiles** (de quelques-unes à quelques dizaines) → fast-moving mais **pas encore éprouvé en production**. Auditez le code et figez une version.
> - **« VRAM ».** qmd garde les modèles **en mémoire** via un daemon (node-llama-cpp) ; que ce soit en **VRAM GPU ou en RAM système dépend de votre configuration d'offload GPU**. Votre formulation « VRAM » est approximativement correcte mais dépend du setup (qmd tourne aussi très bien CPU-only).
> - **Confirmation directe partielle.** Les pages officielles (github/README) ont été lues via extraits de recherche recoupés ; reconfirmez les détails exacts (nom de package, flags MCP) sur le README avant de bâtir dessus.

### 8.3 Alternatives open source (si vous voulez maîtriser la tuyauterie)
Si vous préférez ne pas dépendre d'un outil jeune, des briques équivalentes existent :
- **Analogues directs (Markdown + hybride + MCP) :** `inventivepotter/dotmd` (sémantique + BM25 + graphe, RRF, cross-encoder, 100 % embarqué), `knowledge-rag` (RAG local pour Claude Code via MCP, 12 outils MCP).
- **Construire soi-même :** **Qdrant** (hybride dense+sparse natif via FastEmbed, RRF, reranking ; **serveur MCP officiel `mcp-server-qdrant`**) ; **Weaviate** (hybride intégré).
- **Frameworks RAG enveloppables en MCP :** **txtai**, **Haystack** (deepset), **LlamaIndex** (qui fournit même un serveur MCP de docs), **RAGFlow**.

> **Recommandation :** commencez par **qmd** pour valider rapidement le concept (il fait *exactement* le job et expose déjà MCP). Si le projet devient critique, basculez la couche recherche sur **Qdrant + BGE-M3 + bge-reranker** que vous contrôlez de bout en bout (mêmes principes, maturité prod).

---

## 9. Architecture de référence recommandée

Pour le cas « dictionnaire de données → mappage → pseudo-code Python », **100 % local** :

```
┌──────────────────────────────────────────────────────────────────┐
│  ORCHESTRATION : LangGraph (graphe d'état, recursion_limit ~15)    │
│                                                                    │
│   [Question métier]                                                │
│        │                                                           │
│        ▼                                                           │
│   ┌─────────┐   ReAct loop (Thought→Action→Observation)            │
│   │  AGENT  │◄──────────────────────────────────────────┐         │
│   │ (LLM)   │                                            │         │
│   └────┬────┘                                            │         │
│        │ tool_call: query("absentéisme")     Observation │         │
│        ▼                                                  │         │
│   ┌──────────────── MCP (stdio) ───────────────────┐     │         │
│   │  SERVEUR : qmd  (ou Qdrant+BGE-M3+reranker)     │     │         │
│   │  1. BM25 (FTS5) + dense (embeddings)            │─────┘         │
│   │  2. fusion RRF (k=60)                           │               │
│   │  3. rerank cross-encoder → top-3 colonnes       │               │
│   └────────────────────────────────────────────────┘               │
│        │ (top-3 colonnes + descriptions)                            │
│        ▼                                                            │
│   ┌─────────┐  Sortie structurée garantie (grammaire GBNF / JSON)  │
│   │ GÉN.    │  → {colonnes:[...], pseudocode:"..."}                 │
│   │ CODE    │                                                      │
│   └────┬────┘                                                      │
│        ▼                                                            │
│   ┌──────────────── DETERMINISTIC FALLBACK ────────────┐           │
│   │  Vérifier que chaque colonne citée EXISTE dans le   │           │
│   │  dictionnaire. Sinon → relancer query() ciblé.      │           │
│   │  (signal externe = anti « self-correction » illusoire)│         │
│   └─────────────────────────────────────────────────────┘          │
└──────────────────────────────────────────────────────────────────┘
```

**Composants concrets :**

| Couche | Choix recommandé | Alternative |
|---|---|---|
| Moteur d'inférence | **Ollama** (démarrage) | llama.cpp `llama-server` ; vLLM si multi-users |
| Modèle agent | **Qwen2.5-14B-Instruct** ou Qwen3-14B (GGUF Q4_K_M) | Llama-3.3-70B si VRAM dispo |
| Boucle/contrôle | **LangGraph** (cycles + `recursion_limit`) | smolagents (CodeAgent) |
| Pattern de raisonnement | **ReAct** + vérif externe | (ToT inutile ici) |
| Recherche sémantique | **qmd** (MCP natif) | **Qdrant + BGE-M3 + bge-reranker-v2-m3** |
| Embeddings | (qmd: Qwen3-Embedding-0.6B) | **BGE-M3** (FR, hybride en 1 modèle) |
| Sortie structurée | **GBNF/JSON Schema** (llama.cpp) ou XGrammar (vLLM) | Outlines |
| Protocole d'outils | **MCP** (stdio) | tools OpenAI-compat directs |

**Matériel cible minimal viable :** GPU 16 Go (RTX 4070 Ti/4080) fait tourner un 14B Q4 + les petits modèles d'embedding/rerank de qmd. Pour du 70B, viser 48 Go (A6000) ou bi-GPU.

---

## 10. Feuille de route & pièges à éviter

**Étapes suggérées :**
1. **Indexer** votre dictionnaire Markdown (chunking par en-tête + métadonnées `table`/`domaine`).
2. **Brancher qmd** en mode MCP et valider à la main la qualité du `query()` (le top-3 contient-il les bonnes colonnes ?). C'est l'étape qui débloque votre problème de mappage.
3. **Boucle ReAct minimale** (LangGraph) : 1 outil = `query`, plafond ~10 itérations.
4. **Sortie structurée** pour la génération de code (schéma `{colonnes, pseudocode}`).
5. **Fallback déterministe** : valider l'existence des colonnes ; sinon, reformuler/relancer.
6. **Itérer** sur le reranking et les seuils d'arrêt (early stopping si score top-1 > seuil).

**Pièges à éviter :**
- ❌ **Compter sur l'auto-correction « pure »** du LLM → fournir un **signal externe vérifiable** (existence des colonnes, exécution).
- ❌ **Surdimensionner** (ToT, multi-agents) avant qu'un simple ReAct + bon RAG ait échoué.
- ❌ **Dense seul** : un nom de colonne exact se rate sans BM25 → **hybride obligatoire**.
- ❌ **Faire confiance au JSON « libre »** d'un petit modèle → **décodage contraint** (GBNF/XGrammar).
- ❌ **Pas de plafond d'itérations** → boucles infinies.
- ❌ **Figer un modèle d'embedding sur un classement daté** → vérifier MTEB live + tester sur *vos* données françaises.
- ⚠️ **qmd est jeune** : auditer, épingler une version, prévoir le repli Qdrant.

---

## 11. Sources

**Raisonnement**
- CoT — https://arxiv.org/abs/2201.11903 · Zero-shot CoT — https://learnprompting.org/docs/intermediate/zero_shot_cot
- ReAct — https://arxiv.org/abs/2210.03629 · https://react-lm.github.io/ · https://research.google/blog/react-synergizing-reasoning-and-acting-in-language-models/
- ToT — https://arxiv.org/abs/2305.10601 · https://github.com/princeton-nlp/tree-of-thought-llm
- Reflexion — https://arxiv.org/abs/2303.11366 · https://www.promptingguide.ai/techniques/reflexion
- Limites self-correction — https://arxiv.org/abs/2310.01798
- Synthèse — https://lilianweng.github.io/posts/2023-06-23-agent/

**Recherche sémantique / RAG**
- Cosinus — https://www.tigerdata.com/learn/understanding-cosine-similarity
- Hybride/RRF — https://qdrant.tech/articles/hybrid-search/ · https://weaviate.io/blog/hybrid-search-explained
- Reranking — https://www.pinecone.io/learn/series/rag/rerankers/
- Filtrage — https://qdrant.tech/documentation/search/filtering/
- Embeddings/MTEB — https://bge-model.com/bge/bge_m3.html · https://modal.com/blog/mteb-leaderboard-article · https://huggingface.co/intfloat/multilingual-e5-large
- Chunking — https://www.firecrawl.dev/blog/best-chunking-strategies-rag

**Outils / sortie structurée**
- Ollama — https://docs.ollama.com/api/openai-compatibility · https://ollama.com/blog/tool-support
- llama.cpp — https://github.com/ggml-org/llama.cpp/blob/master/docs/function-calling.md · https://github.com/ggml-org/llama.cpp/pull/9639
- vLLM — https://docs.vllm.ai/en/stable/features/tool_calling/ · https://docs.vllm.ai/en/v0.9.2/features/structured_outputs.html
- XGrammar — https://arxiv.org/abs/2411.15100
- BFCL — https://gorilla.cs.berkeley.edu/blogs/8_berkeley_function_calling_leaderboard.html

**Architecture / stack**
- Anthropic — https://www.anthropic.com/research/building-effective-agents
- LangGraph — https://www.langchain.com/blog/langgraph · https://docs.langchain.com/oss/python/langgraph/errors/GRAPH_RECURSION_LIMIT
- smolagents — https://github.com/huggingface/smolagents
- Moteurs — https://developers.redhat.com/articles/2025/09/30/vllm-or-llamacpp-choosing-right-llm-inference-engine-your-use-case
- Modèles — https://huggingface.co/deepseek-ai/DeepSeek-R1
- Matériel — https://localllm.in/blog/ollama-vram-requirements-for-local-llms

**MCP / qmd**
- MCP — https://modelcontextprotocol.io/ · https://www.anthropic.com/news/model-context-protocol · https://en.wikipedia.org/wiki/Model_Context_Protocol
- qmd — https://github.com/tobi/qmd · https://github.com/qntx-labs/qmd · https://pypi.org/project/qmd/
- Alternatives — https://github.com/inventivepotter/dotmd · https://qdrant.tech/documentation/advanced-tutorials/reranking-hybrid-search/ · https://github.com/deepset-ai/haystack

---

*Document généré dans le cadre d'une recherche multi-sources avec vérification adversariale. Les éléments marqués ⚠️ sont à reconfirmer sur source primaire avant décision d'architecture engageante.*
