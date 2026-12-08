# Module 03 — MCP Avancé & Tool Engineering (Spring AI 1.1)

## Objectif du module
Tu sais déjà exposer un serveur MCP avec Spring AI. Ici, on passe au niveau **production** :
1. **Tool Engineering** : concevoir des outils que les LLM utilisent avec fiabilité (sans mauvais paramètres, sans exploser le contexte, sans planter sur une erreur).
2. **Double exposition propre** : les mêmes `@Tool` alimentent à la fois un **Serveur MCP Streamable HTTP** (pour Claude Code / Codex / tout client MCP) et un **Agent d'investigation autonome** interne (`POST /api/v1/esg/investigate`).
3. **Human-in-the-Loop (HITL)** : séparer strictement les outils de **lecture** des **actions à effets de bord**, qui ne s'exécutent jamais sans approbation humaine explicite.

---

## 1. Les 4 règles d'or du Tool Engineering en production

### Règle 1 : Un bon `@Tool` est une mini-spec orientée LLM
La description (`@Tool(description = ...)` et `@ToolParam(description = ...)`) est **le seul contrat** que le modèle voit.
- **Mauvais** : `"Get controversies"`
- **Bon** : `"Recherche les controverses ESG documentées d'une entreprise. À utiliser pour expliquer une chute de score. Paramètres : companyId exact (ex. CORP-MAT-09, utiliser listCompanies si inconnu), pilier optionnel (ENVIRONMENT, SOCIAL, GOVERNANCE), limit max 5."`

### Règle 2 : Des erreurs **actionnables** (jamais de stacktrace brute !)
Si un agent passe un mauvais `companyId` (`"Nordic"` au lieu de `"CORP-MAT-09"`) :
- **Mauvais** : `throw new IllegalArgumentException("Not found")` → le LLM abandonne ou invente une réponse.
- **Bon** : renvoyer un `ToolResult` structuré :
  ```json
  {
    "status": "NOT_FOUND",
    "errorMessage": "Entreprise inconnue : 'Nordic'",
    "recoveryHint": "Appelle d'abord listCompanies() pour obtenir le companyId exact (ex: CORP-MAT-09)."
  }
  ```
  → Le LLM lit le `recoveryHint`, appelle `listCompanies()`, puis relance son appel avec le bon ID automatiquement !

### Règle 3 : Budget de contexte (pagination + truncation explicite)
Un outil qui renvoie 300 controverses d'un coup détruit la qualité du raisonnement (*context rot*) et explose la facture tokens.
- Toujours **plafonner** `limit` côté Java (ex. `Math.min(limit, 5)`), trier par sévérité décroissante.
- Renvoyer `totalCount`, `returnedCount`, `truncated = true` et un `nextHint` (*« Filtrer par pillar ou severity=HIGH pour affiner »*) : l'agent sait qu'il ne voit qu'un extrait.

### Règle 4 : Lecture vs Action sensible + Human-in-the-Loop (HITL)
Ne donne **jamais** à un agent autonome un outil qui exécute directement une action critique (envoi d'alerte réglementaire, blocage de titre, écriture en base de prod).
- Sépare tes classes Java :
  - `EsgReadTools` : lecture pure, idempotente (`listCompanies`, `getEsgScoreHistory`, `searchControversies`).
  - `EsgActionTools` : action à effet de bord (`requestComplianceAlert`) → **ne déclenche pas l'alerte !** Elle crée une demande `PENDING_HUMAN_APPROVAL` avec un `approvalId`.
- Un humain (ou un workflow de validation dédié) approuve ou rejette via l'API `POST /api/v1/approvals/{id}/approve` ou `/reject`.

---

## 2. Architecture du Module 03 dans `esg-pulse`

```mermaid
flowchart LR
    U["Client MCP (Claude Code / Codex)"] -->|"Streamable HTTP (/mcp)"| MCP["Spring AI MCP Server (MethodToolCallbackProvider)"]
    API["POST /api/v1/esg/investigate"] --> AG["EsgInvestigationAgent (ChatClient + .tools())"]

    MCP --> R["EsgReadTools (lecture, pagination, erreurs actionnables)"]
    MCP --> A["EsgActionTools (HITL : crée PendingApproval)"]
    AG --> R
    AG --> A

    R --> DB["InMemoryEsgDataStore (historique + controverses)"]
    A --> HITL["PendingApprovalStore (PENDING -> APPROVED / REJECTED)"]
    H["Analyste Humain"] -->|"POST /api/v1/approvals/{id}/approve"| HITL
```

### Différence concrète avec le Module 02
- **Module 02 (Workflow)** : ton code Java imposait l'ordre exact (`Router -> 3 piliers -> Synthèse -> Evaluator`).
- **Module 03 (Agent autonome avec Tools)** : tu poses une question ouverte (*« Pourquoi Nordic Materials Group a chuté de 18 points en Environnement ? Si une controverse critique explique la chute, propose une alerte conformité. »*). C'est **Gemini** qui décide lui-même quels outils appeler, dans quel ordre, et s'auto-corrige si un ID manque !

---

## 3. Ce que Spring AI 1.1 fournit ici

- `spring-ai-starter-mcp-server-webmvc` (`protocol: STREAMABLE` dans `application.yml`) → expose automatiquement le endpoint MCP Streamable HTTP (`/mcp`) sur le même port `8080`.
- `@Tool` et `@ToolParam` → génèrent automatiquement le JSON Schema de chaque outil.
- `MethodToolCallbackProvider` → enregistre `EsgReadTools` et `EsgActionTools` dans le serveur MCP.
- `chatClient.prompt().tools(esgReadTools, esgActionTools)` → active la boucle de Tool Calling dans notre agent d'investigation interne (et chaque tour reste tracé automatiquement par notre `PromptAuditAdvisor` du Module 02 !).

---

## 4. Exercices pratiques du Module 03

1. **Exercice 1 — Observer l'agent autonome + HITL en live dans Bruno** :
   - Lance **Investigate ESG Drop (Autonomous Agent)** dans Bruno sur `"Nordic Materials Group"` (sans donner son `companyId` !).
   - Observe dans les logs Spring Boot la séquence autonome choisie par Gemini : `listCompanies` → `getEsgScoreHistory` → `searchControversies` → `requestComplianceAlert` (statut `PENDING_HUMAN_APPROVAL`).
   - Appelle ensuite `GET /api/v1/approvals` puis `POST /api/v1/approvals/{id}/approve` pour jouer le rôle de l'analyste humain !
2. **Exercice 2 — Anti-doublon (idempotence) sur le HITL** :
   - Que se passe-t-il si l'agent appelle `requestComplianceAlert` deux fois de suite pour la même entreprise et la même sévérité ? Ajoute une garde d'idempotence dans `PendingApprovalStore` pour renvoyer la demande `PENDING` existante au lieu d'en créer un doublon.
3. **Exercice 3 — Outillage *read-only* par profil** :
   - Ajoute un paramètre ou un endpoint d'investigation en mode **lecture seule** (`tools(esgReadTools)` uniquement, sans `esgActionTools`) — un réflexe sécurité fondamental (*principe du moindre privilège* : un agent de consultation ne doit même pas *voir* les outils d'écriture !).
