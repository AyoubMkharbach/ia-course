# Cheat Sheet — Module 05 : RAG Avancé & Context Engineering (Java / Spring AI)

Fiche mémo condensée pour concevoir un **pipeline RAG de production** fiable, multi-tenant et sans citations inventées.

---

## 1. Les 2 pipelines d'un vrai RAG en production

```text
[1. INGESTION / ETL (asynchrone)]
PDF / Docs ──▶ Extract ──▶ Chunk + Métadonnées ──▶ EmbeddingModel ──▶ VectorStore + Index BM25
                                                                       (ex: PostgreSQL pgvector + tsvector)

[2. QUERY (temps réel)]
Question + Filtres ──▶ Pre-filter métadonnées (companyId, pillar)
                   ──▶ Hybrid Search (Vector + BM25) ──▶ Fusion RRF
                   ──▶ Context Budget (topK, maxChars, tags [DOC-XX])
                   ──▶ LLM (JSON natif + abstention) ──▶ CitationVerifier (Java)
```

---

## 2. Les 5 briques qui différencient un RAG de prod d'un RAG naïf

| Brique | Rôle concret | Implémentation ESG Pulse |
| :--- | :--- | :--- |
| **Chunking structuré + Métadonnées** | Ne pas couper les tableaux ; stocker `companyId`, `pillar`, `sourceDocument`, `pageNumber` | `EsgReportCorpus` (`org.springframework.ai.document.Document`) |
| **Pre-filtering strict** | `WHERE companyId = ...` **avant** la recherche → zéro fuite inter-entreprises | Spring AI `FilterExpressionBuilder` + filtre BM25 identique |
| **Hybrid Search + RRF** | Vector (sens) + BM25 (codes exacts `NE-2026-441`, `4.2 M€`, `ISO 14001`) fusionnés par rang | `HybridEsgRetriever` ($\text{RRF} = \sum \frac{1}{60 + \text{rank}}$) |
| **Context Engineering & Abstention** | Budget strict (`3500` chars), abstention à **0 token** si aucun chunk, consigne d'abstention si info absente | `SpringAiEsgRagService` + `esg-rag-answer-v1.st` |
| **Citations vérifiées en Java** | Vérifie que 100 % des `citedChunkIds` retournés par le LLM étaient bien injectés ; rejette les faux IDs et plafonne la confiance | `CitationVerifier` |

---

## 3. RAG classique vs **Agentic RAG**

- **RAG classique** (`POST /api/v1/esg/rag/query`) : 1 seule recherche fixe avant d'appeler le LLM → rapide, coût prévisible, idéal pour du Q&A documentaire simple.
- **Agentic RAG** (`@Tool searchEsgReports` dans `EsgReadTools`) : le RAG devient un **outil** exposé à l'agent autonome et au serveur **MCP** → l'agent décide quand chercher dans les rapports, reformule si nécessaire, et croise plusieurs requêtes !

---

## 4. Passage en production (Spring AI)

Dans ce lab, `LocalHashedEmbeddingModel` + `SimpleVectorStore` + `Bm25LexicalIndex` tournent 100 % en mémoire sans Docker. En prod, l'architecture ne change pas — tu remplaces uniquement les beans d'infrastructure :
- **Embeddings** : `spring-ai-starter-model-google-genai-embedding` (ou OpenAI / BGE local)
- **Stockage hybride** : **PostgreSQL** (`spring-ai-starter-vector-store-pgvector` + full-text `tsvector`/`pg_search`) ou **Elasticsearch / Qdrant / OpenSearch**
- **Extraction PDF/tableaux** : `PagePdfDocumentReader` / `TikaDocumentReader` (ou Docling / LlamaParse pour les tableaux financiers complexes)

---

## 5. Checklist « Ready for Prod » (Module 05)

- [ ] Métadonnées multi-tenant (`companyId` / `tenantId`) filtrées **avant** la recherche vectorielle et lexicale
- [ ] Recherche hybride (Vector + BM25) pour ne jamais rater les codes, montants et noms propres
- [ ] Budget de contexte borné (`topK` + plafond de caractères/tokens)
- [ ] Abstention à 0 token si aucun document ne matche + abstention contrôlée du LLM si l'info manque
- [ ] Vérification déterministe en Java de **100 % des citations** retournées par le LLM
- [ ] Stratégie de ré-indexation propre à l'ingestion (suppression des anciens chunks quand un PDF change)
