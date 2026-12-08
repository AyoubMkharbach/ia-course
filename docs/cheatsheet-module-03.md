# Cheat Sheet — Module 03 : MCP Avancé & Tool Engineering (Java / Spring AI 1.1)

Fiche mémo condensée pour concevoir des **tools fiables**, un **serveur MCP durci** et des **agents autonomes sécurisés** en production.

---

## 1. Les 4 règles d'or du Tool Engineering

| Règle | Mauvaise pratique | Pratique Production |
| :--- | :--- | :--- |
| **Descriptions `@Tool` / `@ToolParam`** | `"Get controversies"` | Expliquer **quand** l'appeler, le format exact (`CORP-MAT-09`), les bornes (`limit <= 5`) et l'outil de repli (`listCompanies`) |
| **Erreurs actionnables** | `throw new EntityNotFoundException()` | Renvoyer `ToolResponse(status="NOT_FOUND", errorMessage=..., recoveryHint="Appelle listCompanies()...")` → le LLM s'auto-corrige |
| **Context Budgeting** | Renvoyer 500 lignes brutes | Plafonner `limit` côté Java (`MAX=5`), trier par sévérité, renvoyer `totalCount`, `returnedCount`, `truncated=true` + `recoveryHint` |
| **Lecture vs Action** | Un seul gros `EsgTools` qui lit et écrit | Séparer `EsgReadTools` (idempotent, lecture pure) et `EsgActionTools` (effets de bord protégés par HITL) |

---

## 2. Human-in-the-Loop (HITL) + Idempotence

Un agent autonome ne doit **jamais** exécuter directement une action critique (alerte réglementaire, gel de titre, envoi client).

```text
Agent IA (ou client MCP) ──▶ requestComplianceAlert() ──▶ Ticket PENDING_HUMAN_APPROVAL (APR-XXXX)
                                                                      │
Analyste humain ──▶ GET /api/v1/approvals ──▶ POST /api/v1/approvals/{id}/approve | reject
```

- **Exiger des preuves** : refuser toute demande d'alerte sans `evidenceIds` ni sévérité `>= HIGH`.
- **Idempotence obligatoire** : un crash après l'appel d'outil (ex. timeout réseau ou `JsonEOFException`) ou un retry de l'agent ne doit **jamais** créer de doublon dans la file humaine → réutiliser le ticket `PENDING` existant pour le même couple `(companyId, severity)`.
- **Transition unique** : impossible d'approuver/rejeter un ticket déjà traité (`409 Conflict`).

---

## 3. Principe du moindre privilège : structurel, pas dans le prompt !

- **Mauvais** : passer `EsgActionTools` au LLM et écrire dans le prompt *« Ne crée pas d'alerte »* → contournable par une prompt injection ou un oubli du modèle.
- **Bon (défense structurelle)** :
  ```java
  Object[] exposedTools = readOnly
          ? new Object[]{readTools}              // l'outil d'action n'existe pas pour le LLM
          : new Object[]{readTools, actionTools};
  chatClient.prompt().tools(exposedTools)...
  ```
- **Test de non-régression sécurité en JUnit** : capturer `Prompt` via `Mockito` et vérifier `((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks()` ne contient pas `requestComplianceAlert` en mode `readOnly`.

---

## 4. Double exposition Spring AI 1.1 (Agent interne + Serveur MCP)

1. **Dépendance** (`pom.xml`) : `org.springframework.ai:spring-ai-starter-mcp-server-webmvc`
2. **Configuration** (`application.yml`) :
   ```yaml
   spring:
     ai:
       mcp:
         server:
           name: esg-pulse-mcp
           version: 1.0.0
           protocol: STREAMABLE   # expose /mcp (Streamable HTTP)
   ```
3. **Enregistrement MCP** :
   ```java
   @Bean
   public ToolCallbackProvider esgMcpToolCallbackProvider(EsgReadTools read, EsgActionTools action) {
       return MethodToolCallbackProvider.builder().toolObjects(read, action).build();
   }
   ```
   Les **mêmes `@Tool`** servent à ton serveur MCP (Claude Code / Codex) **et** à ton `ChatClient.prompt().tools(...)` interne → **mêmes garde-fous HITL partout**.

---

## 5. Piège vécu en prod : `MAX_TOKENS` & `JsonEOFException`

En boucle multi-tours avec tool calling, les tokens de sortie s'accumulent vite. Si `max-output-tokens` est trop bas, le LLM coupe son JSON au milieu -> `BeanOutputConverter` échoue avec `JsonEOFException`.

- **Prévention** : configurer explicitement `spring.ai.google.genai.chat.options.max-output-tokens: 2048` (ou plus selon la taille du rapport).
- **Diagnostic immédiat** : toujours loguer **`finishReason`** (`STOP` vs `MAX_TOKENS`) dans le `CallAdvisor` (`PromptAuditAdvisor`).

---

## 6. Checklist « Ready for Prod » (Module 03)

- [ ] `@Tool` et `@ToolParam` décrivent format exact, limites et outil de découverte
- [ ] Aucune exception brute renvoyée au LLM : `ToolResponse` structuré avec `recoveryHint`
- [ ] Pagination plafonnée côté Java + indicateur `truncated` explicite
- [ ] Séparation physique `ReadTools` vs `ActionTools` (moindre privilège testé en JUnit)
- [ ] Actions critiques protégées par **HITL** (`PENDING -> APPROVED/REJECTED`) + **idempotence anti-doublon**
- [ ] `max-output-tokens` dimensionné + `finishReason` tracé dans `PromptAuditAdvisor`
