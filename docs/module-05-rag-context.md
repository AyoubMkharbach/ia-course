# Module 05 — RAG Avancé & Context Engineering (Java / Spring AI)

## Objectif du module
Aller bien au-delà du « RAG naïf » (*découper un PDF tous les 500 caractères et tout jeter dans un prompt*) pour construire un pipeline **RAG de production** adapté aux documents financiers et ESG :
1. **Chunking structuré + Métadonnées riches** (`companyId`, `pillar`, `period`, `sourceDocument`, `page`).
2. **Metadata Filtering strict** via Spring AI `FilterExpressionBuilder` (zéro fuite de données entre entreprises).
3. **Hybrid Search (Vecteurs + BM25)** fusionné par **RRF (*Reciprocal Rank Fusion*)** pour capter à la fois le sens **et** les identifiants exacts (`ISO 14001`, `NE-2026-441`, `Scope 1`, `4.2 M€`).
4. **Context Engineering** : budget de contexte borné + formatage structuré par identifiants de source (`[DOC-MAT-01]`).
5. **Citations vérifiées en Java (anti-hallucination déterministe)** : vérifier que chaque source citée par le LLM a réellement été injectée dans son contexte.

---

## 1. Pourquoi le RAG naïf échoue sur les rapports ESG

| Piège du RAG naïf | Ce qui se passe en prod | Solution Module 05 |
| :--- | :--- | :--- |
| **Vector search seul** | Rate les codes réglementaires (`NE-2026-441`, `ISO 14001`, `35%`) | **Hybrid Search** : Spring AI `VectorStore` + moteur **BM25** fusionnés par **RRF** |
| **Pas de filtre métadonnées** | Mélange un incident de `Helios` dans une question sur `Nordic` | **Pre-filtering strict** (`companyId == ...`, `pillar == ...`) |
| **Trop de chunks injectés** | *Context rot* (« perdu au milieu ») + facture tokens qui explose | **Context Budget** (`topK` + plafond strict de caractères) |
| **Citations libres** | Le LLM invente une référence (`"Rapport 2026 p.42"`) qui n'existe pas | **Verified Citations** : Java vérifie chaque `chunkId` cité contre les chunks réellement fournis |

---

## 2. Architecture du pipeline RAG dans `esg-pulse`

```mermaid
flowchart LR
    Q["Question + Filtres (companyId, pillar)"] --> V["1a. Vector Search (Spring AI SimpleVectorStore + FilterExpression)"]
    Q --> B["1b. Lexical Search (BM25 + même filtre métadonnées)"]
    V --> RRF["2. Fusion RRF (Reciprocal Rank Fusion)"]
    B --> RRF
    RRF --> CB["3. Context Builder (budget strict + tags [DOC-XXX])"]
    CB --> LLM["4. Gemini (JSON natif -> EsgRagAnswer)"]
    LLM --> VER["5. CitationVerifier (Java : vérifie 100% des citedChunkIds)"]
    VER --> OUT["EsgRagResponse (réponse + citations vérifiées + alertes)"]
```

### Zoom sur la fusion RRF (*Reciprocal Rank Fusion*)
On ne peut pas additionner directement un score cosinus (`0.82`) et un score BM25 (`14.3`) car leurs échelles sont différentes. **RRF** fusionne simplement les **rangs** :
$$\text{RRF}(d) = \frac{1}{60 + \text{rank}_{\text{vector}}(d)} + \frac{1}{60 + \text{rank}_{\text{bm25}}(d)}$$
Un document bien classé **à la fois** en sémantique et en lexical remonte automatiquement n°1 !

---

## 3. Ce que Spring AI fournit ici (et comment passer en prod)

- **`org.springframework.ai.document.Document`** : représentation unifiée d'un chunk + `Map<String, Object> metadata`.
- **`VectorStore` / `SimpleVectorStore`** : stockage vectoriel Spring AI avec **`SearchRequest`** et **`FilterExpressionBuilder`** (`b.eq("companyId", companyId)`).
- **`EmbeddingModel`** : dans ce lab, nous utilisons un `EmbeddingModel` local déterministe (0 dépendance externe, 100 % testable hors-ligne et sans quota). En production, tu remplaces **uniquement ce bean** par `spring-ai-starter-model-google-genai-embedding` + `spring-ai-starter-vector-store-pgvector` (ou Qdrant/Milvus) **sans changer une seule ligne** de ton pipeline RAG !

---

## 4. Exercices pratiques du Module 05

1. **Exercice 1 — Tester le RAG hybride + citations vérifiées dans Bruno** :
   - Lance **RAG Query - Exact Reference (BM25 + Vector)** dans Bruno sur `CORP-MAT-09` avec une référence exacte (`NE-2026-441` / `Bergen`) → observe les chunks classés par RRF, les `verifiedCitations` et le `contextBudgetUsed`.
   - Lance **RAG Query - Unknown Fact (Abstention)** sur un sujet absent des rapports (ex. *« Quel est le salaire du PDG de Nordic Materials Group ? »*) → vérifie que l'agent **s'abstient** (`groundedInContext = false`, `confidenceScore <= 0.25`) au lieu d'inventer !
2. **Exercice 2 — Isolation multi-tenant (zéro fuite entre entreprises)** :
   - Pose une question sur `"amende de 4.2 M€"` (qui appartient à `CORP-GREEN-01`) en filtrant sur `companyId = "CORP-MAT-09"`. Vérifie que le filtre métadonnées empêche toute fuite de données de `Helios` vers `Nordic`.
3. **Exercice 3 — Exposer le RAG comme `@Tool` dans l'Agent & MCP** :
   - Ajoute un outil `searchEsgReports(companyId, query, pillar)` dans `EsgReadTools` pour transformer ton pipeline RAG en **Agentic RAG** (l'agent autonome du Module 03 et Claude Code via MCP peuvent désormais interroger directement la base documentaire !).
