# Recherche bibliographique — Construire un agent coder open source sur modèle LLM local

> **Objectif** : recenser l'écosystème open source (dépôts GitHub, articles scientifiques, frameworks, outils) permettant de construire son propre agent de codage « vibecoder » (type Claude Code / Copilot / Cursor) tournant **100 % en local / self-hosted**, intégrant un raisonnement agentique, une brique RAG sémantique (dont **qmd**), le **Model Context Protocol (MCP)** et le function calling.
>
> **Date de la recherche** : 2026-07-02
> **Méthode** : recherche multi-sources avec vérification adverse (25 claims vérifiés, 3 votes/claim, 0 réfuté). Les items marqués **✅ Vérifié** proviennent de sources primaires confirmées ; les items marqués **📚 Référence établie** complètent les lacunes signalées par la recherche (sujets non contredits mais non couverts par un claim vérifié — à recouper avant usage critique).

---

## Table des matières
1. [Agents de codage open source (CLI / IDE)](#1-agents-de-codage-open-source-cli--ide)
2. [Modèles LLM code open-weights exécutables en local](#2-modèles-llm-code-open-weights-exécutables-en-local)
3. [Runtimes d'inférence locale](#3-runtimes-dinférence-locale)
4. [Patterns de raisonnement agentique (articles de référence)](#4-patterns-de-raisonnement-agentique-articles-de-référence)
5. [RAG / mémoire sémantique — qmd et alternatives](#5-rag--mémoire-sémantique--qmd-et-alternatives)
6. [Model Context Protocol (MCP) & function calling](#6-model-context-protocol-mcp--function-calling)
7. [Frameworks d'orchestration agentique](#7-frameworks-dorchestration-agentique)
8. [Benchmarks d'évaluation](#8-benchmarks-dévaluation)
9. [Architecture recommandée (stack de référence)](#9-architecture-recommandée-stack-de-référence)
10. [Questions ouvertes & mises en garde](#10-questions-ouvertes--mises-en-garde)
11. [Bibliographie / liens](#11-bibliographie--liens)

---

## 1. Agents de codage open source (CLI / IDE)

Un agent coder « terminal-native » lit, écrit et exécute du code de façon autonome via un accès **filesystem + shell**. Le dépôt curated **`bradAGI/awesome-cli-coding-agents`** recense 90+ agents de ce type et constitue le meilleur point de départ. ✅ Vérifié

| Outil | Lien | Description | Pertinence agent local |
|---|---|---|---|
| **Aider** ✅ | [github.com/Aider-AI/aider](https://github.com/Aider-AI/aider) | Pair-programming CLI, édition par diffs/patches (formats `diff`, `udiff`, `diff-fenced`), Apache-2.0, ~47k★ | Se connecte à « almost any LLM including local models ». **Excellent point de départ.** |
| **goose** ✅ | [github.com/block/goose](https://github.com/block/goose) | Agent CLI extensible (Block), Apache-2.0, ~50k★, on-device, **intègre nativement MCP** (~70+ extensions) | Support Ollama / Qwen / Llama local + MCP → très proche de la cible. |
| **Continue** ✅ | [github.com/continuedev/continue](https://github.com/continuedev/continue) | Extension IDE **+ Continue CLI** (~35k★), focus local/privacy, même `config.yaml` partagé | Config unique IDE + terminal, orienté vie privée / local. |
| **Cline** ✅ | [github.com/cline/cline](https://github.com/cline/cline) | Agent autonome (ex-Claude Dev), extension VS Code | Provider « OpenAI Compatible » → llama-server local (voir §3). |
| **Roo Code** ✅ | [github.com/RooCodeInc/Roo-Code](https://github.com/RooCodeInc/Roo-Code) | Fork/évolution de Cline, multi-modes | Idem Cline, config Base URL locale. |
| **OpenCode** ✅ | [github.com/sst/opencode](https://github.com/sst/opencode) | Agent CLI, API compatible OpenAI | Compatible llama-server. |
| **OpenHands** ✅ | [github.com/All-Hands-AI/OpenHands](https://github.com/All-Hands-AI/OpenHands) | Ex-OpenDevin, agent autonome complet (exécution en sandbox) | Supporte endpoints OpenAI-compatibles locaux. |
| **gptme** 📚 | [github.com/gptme/gptme](https://github.com/gptme/gptme) | Petit agent CLI hackable (shell, Python, fichiers) | Léger, idéal pour prototyper sa propre boucle. |
| **Open Interpreter** 📚 | [github.com/OpenInterpreter/open-interpreter](https://github.com/OpenInterpreter/open-interpreter) | Exécution de code en langage naturel, mode local | Historique, bon pour l'exécution de code. |
| **Tabby** 📚 | [github.com/TabbyML/tabby](https://github.com/TabbyML/tabby) | Self-hosted GitHub Copilot alternative (complétion + chat) | 100 % self-hosted, orienté complétion IDE. |
| **claude-code-router** ✅ | (cité dans discussion llama.cpp #14758) | Route Claude Code vers un backend local | Permet d'utiliser l'UX Claude Code avec un modèle local. |

> **À retenir** : la majorité de ces agents se branchent sur un serveur local exposant une **API compatible OpenAI** (`/v1`). C'est le point d'intégration universel (voir §3).

---

## 2. Modèles LLM code open-weights exécutables en local

### Recommandés (janvier 2026) ✅ Vérifié *(source : discussion officielle llama.cpp #14758)*

| Modèle | Taille | Contexte | Note VRAM |
|---|---|---|---|
| **Devstral-Small-2507** | 24B | 128k | Tient sur GPU **24 GB** (KV cache 4-bit). Spécialisé agents de code (Mistral). |
| **Qwen3-30B-A3B-Instruct-2507** | 30B (MoE, 3B actifs) | 256k natif (→1M) | MoE efficace, très long contexte. |
| **Qwen3-Coder-Flash** | 30B-A3B | ~262k natif | Variante spécialisée code. |
| **gpt-oss-120b / 20b** | 120B / 20B | — | Modèles open-weight d'OpenAI. |

### Classiques toujours pertinents 📚 Référence établie *(à recouper — non couverts par claim vérifié)*

| Modèle | Lien | Note VRAM indicative |
|---|---|---|
| **Qwen2.5-Coder** (0.5B→32B) | [HF: Qwen/Qwen2.5-Coder-32B-Instruct](https://huggingface.co/Qwen/Qwen2.5-Coder-32B-Instruct) | 7B ≈ 5-6 GB (Q4) ; 32B ≈ 20-24 GB (Q4). Référence open code fin 2024. |
| **DeepSeek-Coder-V2** (Lite 16B / 236B) | [github.com/deepseek-ai/DeepSeek-Coder-V2](https://github.com/deepseek-ai/DeepSeek-Coder-V2) | Lite MoE ≈ 8.5-9 GB (Q4). |
| **Codestral 22B** (Mistral) | [HF: mistralai/Codestral-22B-v0.1](https://huggingface.co/mistralai/Codestral-22B-v0.1) | ≈ 13-16 GB (Q4). Licence non-commerciale (MNPL). |
| **StarCoder2** (3B/7B/15B) | [github.com/bigcode-project/starcoder2](https://github.com/bigcode-project/starcoder2) | 15B ≈ 9-10 GB (Q4). BigCode, licence permissive. |
| **Code Llama** (7B→70B) | [github.com/meta-llama/codellama](https://github.com/meta-llama/codellama) | Historique Meta, base de nombreux dérivés. |

> **Règle de dimensionnement (indicative)** : quantification Q4_K_M ≈ *0.6 × nb_paramètres_en_milliards* Go de VRAM, + le KV cache (croît avec la longueur de contexte). Un 24 GB (RTX 3090/4090) fait tourner confortablement un ~24-32B quantifié.

---

## 3. Runtimes d'inférence locale

L'intégration universelle passe par un **endpoint API compatible OpenAI** (`/v1`).

| Runtime | Lien | Rôle | Tool-calling |
|---|---|---|---|
| **llama.cpp / llama-server** ✅ | [github.com/ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp) | Serveur C++ léger, GGUF, endpoint `/v1` | **Requiert le flag `--jinja`** pour activer le tool-calling (`function-calling.md`). |
| **Ollama** 📚 | [github.com/ollama/ollama](https://github.com/ollama/ollama) | Gestionnaire de modèles + serveur, DX simple | API OpenAI-compat + tool-calling. |
| **vLLM** 📚 | [github.com/vllm-project/vllm](https://github.com/vllm-project/vllm) | Serveur haut débit (PagedAttention), production | Tool-calling + serveur OpenAI-compat. |
| **LM Studio** 📚 | [lmstudio.ai](https://lmstudio.ai) | App desktop + serveur local | Endpoint OpenAI-compat intégré. |

**Configuration concrète vérifiée** (Cline / Roo Code → llama-server) ✅ :
- Provider : `OpenAI Compatible`
- Base URL : `http://127.0.0.1:8080/v1`
- Lancer llama-server avec `--jinja` (obligatoire pour le tool-calling)

Agents confirmés compatibles llama-server via `/v1` : **Cline, Roo Code, OpenCode, Aider, OpenHands, goose, LLxprt Code, Claude Code (via claude-code-router)**. ✅ Vérifié

---

## 4. Patterns de raisonnement agentique (articles de référence)

| Pattern | Article | Apport clé | Statut |
|---|---|---|---|
| **Chain-of-Thought (CoT)** | Wei et al. 2022 — [arXiv:2201.11903](https://arxiv.org/abs/2201.11903) | Des exemplars de raisonnement intermédiaire améliorent fortement le raisonnement complexe. **Capacité émergente de l'échelle**, sans fine-tuning. PaLM 540B + 8 exemplars = SOTA sur GSM8K. | ✅ Vérifié |
| **Tree-of-Thoughts (ToT)** | Yao et al. 2023 — [arXiv:2305.10601](https://arxiv.org/abs/2305.10601) | Recherche arborescente sur des « pensées » : exploration de chemins multiples, **auto-évaluation, anticipation, backtracking**. Game of 24 : CoT **4 %** → ToT **74 %** (GPT-4). | ✅ Vérifié |
| **Reflexion (self-correction)** | Shinn et al. 2023 — [arXiv:2303.11366](https://arxiv.org/abs/2303.11366) | Feedback **verbal** stocké en **mémoire épisodique**, sans mise à jour des poids ; auto-correction itérative. **91 % pass@1 HumanEval** (vs 80 % GPT-4). *(résultat auto-rapporté)* | ✅ Vérifié |
| **ReAct (Reason + Act)** | Yao et al. 2022 — [arXiv:2210.03629](https://arxiv.org/abs/2210.03629) | Entrelace **traces de raisonnement (thought)** et **actions (tool use / observation)** en boucle *thought → action → observation*. **C'est le cœur de tout agent coder** (boucle ReAct + function calling). | 📚 Référence établie *(non couvert par claim vérifié, mais article fondateur)* |
| **Self-Refine** | Madaan et al. 2023 — [arXiv:2303.17651](https://arxiv.org/abs/2303.17651) | Auto-amélioration par feedback généré par le modèle lui-même. | 📚 Référence établie |

> **Synthèse pratique** : la boucle d'un agent coder = **ReAct** (structure thought/action/observation) + **CoT** (qualité du raisonnement dans chaque « thought ») + **Reflexion/Self-Refine** (récupération sur échec de test/exécution). ToT est utile pour les décisions à fort embranchement mais coûteux en tokens.

---

## 5. RAG / mémoire sémantique — qmd et alternatives

### qmd — la brique « Outil + Mémoire Sémantique » locale ✅ Vérifié

**`tobi/qmd`** (par Tobias Lütke) — [github.com/tobi/qmd](https://github.com/tobi/qmd)

- Moteur de recherche **CLI local-first** pour markdown/docs.
- **Recherche hybride 3 couches** : **BM25** (SQLite FTS5) + **recherche vectorielle sémantique** (sqlite-vec) + **reranking LLM** (cross-encoder), fusion par **Reciprocal Rank Fusion (RRF)**.
- **100 % on-device** via **`node-llama-cpp`** avec modèles **GGUF** : `EmbeddingGemma-300M` (embeddings), `Qwen3-Reranker-0.6B` (reranking), modèle 1.7B (expansion de requête HyDE). **Sans API externe, sans serveur cloud, sans Docker, sans clé API.**
- Index dans un **SQLite local** (`~/.cache/qmd/index.sqlite`).
- **Expose un serveur MCP** (voir §6) avec outils `query` (sous-requêtes typées `lex`/`vec`/`hyde` fusionnées par RRF + reranking), `get`, `multi_get`, `status`. Transport **stdio** (défaut) ou **HTTP** sur `localhost:8181` (`/mcp`).

> **Fit pour ton cas d'usage (mapping de dictionnaire de données)** : légitime. Nuance vérifiée → qmd est un moteur de **recherche documentaire généraliste**, pas spécialisé code. Pour un dictionnaire de colonnes documenté en markdown, c'est idéal ; pour indexer une **base de code**, envisager un embedding de code dédié (voir plus bas).

### Couche graph-RAG optionnelle 📚 *(source : blog dev.to — confiance medium)*

**`gusye1234/nano-graphrag`** — [github.com/gusye1234/nano-graphrag](https://github.com/gusye1234/nano-graphrag) associé à qmd (cf. [article dev.to](https://dev.to/stevengonsalvez/qmd-nano-graphrag-you-do-not-need-pinecone-for-this-45ne)) : extrait et relie des **entités** (technologie, erreur, pattern) → quand un problème similaire réapparaît, le graphe fait resurgir la solution antérieure. **Mémoire de résolution de bugs** pour l'agent. *(un seul article de blog → à valider)*

### Composants RAG génériques 📚 Référence établie

| Brique | Options locales |
|---|---|
| **Vector store** | `sqlite-vec`, FAISS, Chroma, Qdrant (self-hosted), LanceDB |
| **Embeddings texte** | `EmbeddingGemma-300M`, `bge-m3`, `nomic-embed-text`, `mxbai-embed-large` (via Ollama/GGUF) |
| **Embeddings code** ⚠️ | `jina-embeddings-v2-base-code`, `CodeBERT`, `Nomic Embed Code`, `Voyage-code` — **spécialisés code**, meilleurs que généralistes pour indexer une base de code *(question ouverte : lesquels tournent bien en local)* |
| **Reranking** | `Qwen3-Reranker`, `bge-reranker-v2-m3` (cross-encoder) |
| **Recherche hybride** | BM25 + dense + **RRF** (le pattern de qmd) |

---

## 6. Model Context Protocol (MCP) & function calling

### MCP — la passerelle universelle outils/données ✅ Vérifié

- **Standard open source** (dual-license Apache 2.0 / MIT), **originé par Anthropic** (nov. 2024), gouvernance transférée à l'**Agentic AI Foundation / Linux Foundation** (déc. 2025).
- Donne aux LLM un **accès sécurisé et contrôlé** à des outils et sources de données.
- Spécification **définie en TypeScript**, publiée aussi en **JSON Schema** (compatibilité étendue) → directement adapté aux interfaces de **tool/function-calling structurées**.
- Dépôt canonique : [github.com/modelcontextprotocol/modelcontextprotocol](https://github.com/modelcontextprotocol/modelcontextprotocol)

### Serveurs MCP de référence ✅ Vérifié — [github.com/modelcontextprotocol/servers](https://github.com/modelcontextprotocol/servers)

Sept serveurs officiels : **Everything, Fetch, Filesystem, Git, Memory, Sequential Thinking, Time**. Les plus utiles pour un agent coder local :

| Serveur | Usage |
|---|---|
| **Filesystem** | Opérations fichiers avec contrôles d'accès |
| **Git** | Lecture / recherche / manipulation de dépôt |
| **Fetch** | Récupération de contenu web |
| **Memory** | Stockage persistant sous forme de **graphe de connaissances** |
| **Sequential Thinking** | Raisonnement structuré multi-étapes |

> **+ qmd expose son propre serveur MCP** → il s'ajoute comme outil `query()` que l'agent appelle par function calling (exactement l'articulation décrite dans ton brief).

### Function calling / Structured output 📚
- Tool use via API OpenAI-compat (`tools`, `tool_choice`) — activé par `--jinja` sur llama-server.
- **JSON mode / structured output** : contraindre la sortie via grammaire GBNF (llama.cpp) ou `response_format` (schéma JSON). Essentiel pour le **deterministic fallback** et le parsing fiable.

---

## 7. Frameworks d'orchestration agentique
📚 *Référence établie — non couvert par claim vérifié, à recouper*

| Framework | Lien | Rôle |
|---|---|---|
| **LangGraph** | [github.com/langchain-ai/langgraph](https://github.com/langchain-ai/langgraph) | **State graphs** : agents comme graphes d'états, cycles, checkpoints, human-in-the-loop. Support **convergence / early stopping** via conditions d'arrêt sur les arêtes. Intègre MCP (`langchain-mcp-adapters`). |
| **LlamaIndex** | [github.com/run-llama/llama_index](https://github.com/run-llama/llama_index) | RAG + agents/workflows, event-driven. |
| **Pydantic AI** | [github.com/pydantic/pydantic-ai](https://github.com/pydantic/pydantic-ai) | Agents typés, structured output natif, support MCP. |
| **Haystack** | [github.com/deepset-ai/haystack](https://github.com/deepset-ai/haystack) | Pipelines RAG + agents modulaires. |
| **Smolagents** (HF) | [github.com/huggingface/smolagents](https://github.com/huggingface/smolagents) | Agents minimalistes « code-as-action », très léger. |
| **DSPy** | [github.com/stanfordnlp/dspy](https://github.com/stanfordnlp/dspy) | Optimisation programmatique de prompts/pipelines. |

**Concepts de contrôle de boucle** : `Convergence Criteria` / `Early Stopping` (arrêter quand les tests passent ou quand l'état n'évolue plus), `State Management` (graphe d'état persistant), `Deterministic Fallback` (si le LLM échoue N fois, basculer sur une règle codée).

---

## 8. Benchmarks d'évaluation

| Benchmark | Lien | Mesure | Statut |
|---|---|---|---|
| **HumanEval** | [github.com/openai/human-eval](https://github.com/openai/human-eval) | Génération de fonctions Python, **pass@k** | ✅ Vérifié (référencé par Reflexion) |
| **GSM8K** | [github.com/openai/grade-school-math](https://github.com/openai/grade-school-math) | Raisonnement mathématique multi-étapes | ✅ Vérifié (référencé par CoT) |
| **SWE-bench** ⚠️ | [github.com/princeton-nlp/SWE-bench](https://github.com/princeton-nlp/SWE-bench) | **Résolution d'issues GitHub réelles** — le plus représentatif pour un agent coder | 📚 Demandé mais **non couvert par claim vérifié** → à valider |
| **MBPP / EvalPlus / LiveCodeBench** | — | Complément HumanEval (contamination, tâches plus larges) | 📚 Référence établie |

> **Recommandation d'éval** : pour un **agent** (pas juste un modèle), **SWE-bench (Verified/Lite)** est le plus pertinent car il mesure la boucle complète (compréhension du repo + édition + tests). HumanEval mesure surtout la génération de fonctions isolées.

---

## 9. Architecture recommandée (stack de référence)

Pile 100 % locale pour un agent coder intégrant **MCP + qmd + RAG sémantique** :

```
┌──────────────────────────────────────────────────────────────┐
│  AGENT (orchestrateur — boucle ReAct + Reflexion)              │
│  • LangGraph (state graph, early stopping) ou boucle custom    │
│  • Prompt système CoT + structured output (JSON/GBNF)          │
└───────────────┬───────────────────────────┬──────────────────┘
                │ function calling (MCP)     │ OpenAI /v1 (chat)
                ▼                            ▼
┌───────────────────────────┐   ┌──────────────────────────────┐
│  SERVEURS MCP (outils)     │   │  MODÈLE LOCAL (raisonnement)  │
│  • Filesystem  • Git       │   │  llama-server --jinja         │
│  • Fetch       • Memory    │   │  Devstral-24B / Qwen3-Coder   │
│  • qmd (query sémantique) ◄┼─┐ │  (GGUF, GPU 24 GB)            │
└───────────────────────────┘ │ └──────────────────────────────┘
                              │
                ┌─────────────┴──────────────┐
                │  RAG SÉMANTIQUE (qmd)       │
                │  BM25 + vecteurs + rerank   │
                │  SQLite (FTS5 + sqlite-vec) │
                │  EmbeddingGemma + Qwen3-Rrk │
                │  (+ nano-graphrag optionnel)│
                └────────────────────────────┘
```

### Flux type (ton cas : mapping de dictionnaire de données)
1. L'utilisateur pose une question complexe (« calculer l'absentéisme »).
2. L'agent (**ReAct**) raisonne : *« je dois d'abord identifier les colonnes »*.
3. **Function calling MCP** → `qmd.query("absentéisme")`.
4. qmd cherche dans le dictionnaire markdown local (BM25 + vecteurs + reranking) et renvoie les **3 colonnes les plus proches** (les « pépites », pas des milliers de tokens).
5. L'agent reçoit l'observation, **critique/valide** le chemin (Reflexion), puis écrit son pseudo-code Python.
6. Exécution via MCP (Filesystem/shell) → si les tests échouent, **Reflexion** → nouvelle itération. **Early stopping** quand les tests passent.

### Recette de démarrage minimale
1. **Runtime** : `llama-server` (llama.cpp) avec `--jinja`, modèle **Devstral-Small-2507** (ou Qwen2.5-Coder-32B) en GGUF Q4.
2. **Agent** : partir d'**Aider** ou **goose** (goose = MCP natif) plutôt que de tout recoder ; ou boucle ReAct custom + **Pydantic AI**/**LangGraph** pour un contrôle fin.
3. **Mémoire sémantique** : **qmd** en mode serveur MCP sur le dictionnaire de données markdown.
4. **Outils** : serveurs MCP Filesystem + Git + Fetch (+ Memory pour la persistance).
5. **Éval** : commencer par HumanEval, viser **SWE-bench Lite** pour mesurer l'agent complet.

---

## 10. Questions ouvertes & mises en garde

**Mises en garde**
- **Sensibilité temporelle** : les modèles (Devstral, Qwen3-Coder, gpt-oss) et recommandations d'intégration datent de mi-2025 / janv. 2026 et évoluent vite ; les compteurs d'étoiles et la gouvernance MCP sont des instantanés.
- **qmd + nano-graphrag** : repose sur **un seul article de blog** → confiance *medium*.
- **Reflexion 91 % HumanEval** : résultat **auto-rapporté** (Reflexion superposé à GPT-4, baseline 80 % de mars 2023).
- Les items 📚 (ReAct, Qwen2.5-Coder/DeepSeek/Codestral/StarCoder2/Code Llama, Ollama/vLLM/LM Studio, LangGraph, SWE-bench, embeddings de code) sont des **références établies non contredites mais non couvertes par un claim vérifié** dans cette passe — à recouper avant décision critique.

**Questions ouvertes (pistes de recherche complémentaire)**
1. Besoins VRAM précis + scores **SWE-bench** de Qwen2.5-Coder-32B, DeepSeek-Coder-V2, Codestral 22B, StarCoder2, Code Llama.
2. Comparaison **Ollama vs vLLM vs LM Studio vs llama.cpp** (débit, tool-calling, JSON mode, contexte long) pour servir un agent.
3. Meilleur framework d'orchestration (**LangGraph** vs alternatives) pour convergence/early stopping + MCP + modèles locaux.
4. **Modèles d'embedding spécialisés code** exécutables localement (au-delà d'EmbeddingGemma généraliste) pour améliorer le RAG sur base de code et dictionnaires.

---

## 11. Bibliographie / liens

### Articles scientifiques (sources primaires ✅)
- Wei et al. 2022 — *Chain-of-Thought Prompting* — https://arxiv.org/abs/2201.11903
- Yao et al. 2023 — *Tree of Thoughts* — https://arxiv.org/abs/2305.10601
- Shinn et al. 2023 — *Reflexion* — https://arxiv.org/abs/2303.11366
- Yao et al. 2022 — *ReAct* — https://arxiv.org/abs/2210.03629 📚
- Madaan et al. 2023 — *Self-Refine* — https://arxiv.org/abs/2303.17651 📚

### Dépôts / outils (sources primaires ✅)
- awesome-cli-coding-agents — https://github.com/bradAGI/awesome-cli-coding-agents
- Aider — https://github.com/Aider-AI/aider
- goose — https://github.com/block/goose
- Continue — https://github.com/continuedev/continue
- llama.cpp (+ discussion #14758 « Offline Agentic coding ») — https://github.com/ggml-org/llama.cpp/discussions/14758
- qmd — https://github.com/tobi/qmd
- nano-graphrag — https://github.com/gusye1234/nano-graphrag
- MCP (spec) — https://github.com/modelcontextprotocol/modelcontextprotocol
- MCP (serveurs de référence) — https://github.com/modelcontextprotocol/servers

### Compléments 📚 (à recouper)
- Cline — https://github.com/cline/cline · Roo Code — https://github.com/RooCodeInc/Roo-Code · OpenCode — https://github.com/sst/opencode · OpenHands — https://github.com/All-Hands-AI/OpenHands · Tabby — https://github.com/TabbyML/tabby · gptme — https://github.com/gptme/gptme · Open Interpreter — https://github.com/OpenInterpreter/open-interpreter
- Ollama — https://github.com/ollama/ollama · vLLM — https://github.com/vllm-project/vllm · LM Studio — https://lmstudio.ai
- LangGraph — https://github.com/langchain-ai/langgraph · LlamaIndex — https://github.com/run-llama/llama_index · Pydantic AI — https://github.com/pydantic/pydantic-ai · smolagents — https://github.com/huggingface/smolagents · DSPy — https://github.com/stanfordnlp/dspy
- SWE-bench — https://github.com/princeton-nlp/SWE-bench · HumanEval — https://github.com/openai/human-eval

### Article de blog (confiance medium)
- « qmd + nano-graphrag: You Do Not Need Pinecone for This » — https://dev.to/stevengonsalvez/qmd-nano-graphrag-you-do-not-need-pinecone-for-this-45ne

---

*Rapport généré via un harnais de recherche multi-agents (fan-out web + vérification adverse : 25 claims vérifiés, 3 votes/claim, 0 réfuté). Les mentions ✅ Vérifié sont adossées à des sources primaires ; les mentions 📚 complètent les lacunes de couverture signalées et doivent être recoupées avant tout usage critique.*
