# Module 02 — Patterns Agentiques & Orchestration (Workflows vs Agents)

## Objectif du module
Passer d'un appel LLM unique à un **système agentique orchestré, prévisible et borné en coût/latence**, en implémentant en Java + Spring AI les 4 briques fondamentales de la production :
1. **Routing** (chemin rapide vs chemin approfondi)
2. **Parallelization** (analyse concurrente des 3 piliers E / S / G)
3. **Evaluator-Optimizer** (boucle critique bornée qui raffine le brouillon)
4. **`CallAdvisor` Spring AI** (interception transversale : latence, tokens et étape de workflow)

---

## 1. La règle n°1 en production : Workflows vs Agents

Beaucoup de projets échouent parce qu'ils lancent un agent 100 % autonome dès le jour 1.

| Critère | Workflow (orchestration Java) | Agent autonome (boucle LLM + tools) |
| :--- | :--- | :--- |
| **Qui décide du flux ?** | Ton code Java (graphe déterministe) | Le LLM décide à chaque tour |
| **Prévisibilité & auditabilité** | Très élevée (rejouable, traçable) | Variable selon le raisonnement du modèle |
| **Coût & latence** | Bornés à l'avance | Peuvent exploser si boucle non bornée |
| **Cas d'usage idéal** | Finance, ESG, conformité, pipelines métier | Recherche ouverte, debugging, tâches imprévisibles |

> **Principe d'architecture** : commence toujours par le **workflow le plus simple qui résout le problème**. Ajoute de la complexité (parallélisation, boucle critique, puis autonomie au Module 03) uniquement quand tu mesures un gain concret.

---

## 2. L'architecture que nous construisons dans `esg-pulse`

```mermaid
flowchart TD
    A["EsgVariationInput"] --> B{"EsgAnalysisRouter (Java déterministe)"}
    B -->|"|delta| <= 3.0 partout (FAST_PATH)"| C["SpringAiEsgAnalyzer (1 appel LLM)"]
    B -->|"|delta| > 3.0 sur Global ou E/S/G (DEEP_ANALYSIS)"| D["Parallelization (CompletableFuture)"]
    D --> E1["Agent Pilier E"]
    D --> E2["Agent Pilier S"]
    D --> E3["Agent Pilier G"]
    E1 --> F["Synthétiseur Global"]
    E2 --> F
    E3 --> F
    F --> G{"EsgQualityEvaluator (Critique indépendant)"}
    G -->|"approved = true"| H["EsgWorkflowResult"]
    G -->|"approved = false & iter < maxIterations"| F
    G -->|"maxIterations atteint"| H
    C --> H
```

### Pourquoi chaque pattern a sa place ici ?
1. **Routing déterministe (`EsgAnalysisRouter`)** :
   - Sur un trimestre calme (`|delta| <= 3.0` partout), payer 5 appels LLM est du pur gaspillage.
   - Un simple `if` Java (0 token, 0 ms) route vers `FAST_PATH` (1 appel), et ne déclenche `DEEP_ANALYSIS` que sur les variations significatives.
2. **Parallelization (`CompletableFuture` sur E, S, G)** :
   - Chaque appel ne se concentre que sur **un seul pilier** → zéro dilution d'attention, meilleure classification des événements frontières.
   - Les 3 appels partent en parallèle → latence = $\max(T_E, T_S, T_G)$ au lieu de $T_E + T_S + T_G$.
3. **Evaluator-Optimizer (boucle bornée `maxIterations = 2`)** :
   - Un **Critique indépendant** vérifie le brouillon face aux données brutes : y a-t-il une spéculation ? Un écart majeur oublié dans `dataGaps` ? Un score de confiance incohérent avec la rubrique ?
   - **Garde-fou prod obligatoire** : **toujours borner `maxIterations`** (ici `2`) pour éviter toute boucle infinie et toute facture incontrôlée.
4. **Spring AI `CallAdvisor` (`PromptAuditAdvisor`)** :
   - Intercepte **tous** les appels `ChatClient` de manière transversale (comme un Servlet Filter / Spring AOP).
   - Lit le contexte d'exécution (`workflowStep`) pour loguer : `[STEP] latencyMs=... promptTokens=... completionTokens=...`.

---

## 3. Pièges classiques en production (à retenir)

- **Rate limits en parallélisation** : lancer 3 appels en parallèle sur le Free Tier Gemini (ou 20 en prod) peut déclencher des `429 Too Many Requests` → toujours dimensionner son `Executor` (et prévoir un backoff / circuit breaker au Module 06).
- **Critique trop perfectionniste** : si le prompt de l'Evaluator demande « la perfection absolue », il renvoie toujours `approved = false` et consomme systématiquement `maxIterations`. La règle d'or : **ne rejeter que sur des défauts factuels, omissions majeures ou erreurs de calibration**.
- **Traçabilité du chemin exécuté** : notre endpoint `POST /api/v1/esg/analyze/orchestrated` renvoie `EsgWorkflowResult` qui embarque l'analyse **et** les métadonnées d'exécution (`route`, `iterationsUsed`, `approvedByEvaluator`, `evaluationIssues`) — indispensable pour déboguer et évaluer en prod !

---

## 4. Exercices pratiques du Module 02

Une fois le pipeline validé en tests unitaires et dans Bruno :

1. **Exercice 1 — Tester le Routing en live (`FAST_PATH` vs `DEEP_ANALYSIS`)** :
   - Appelle `POST /api/v1/esg/analyze/orchestrated` dans Bruno avec :
     1. le cas calme (`Analyze Orchestrated - Fast Path`) → observe dans les logs `PromptAuditAdvisor` qu'un **seul** appel LLM part (`route: FAST_PATH`, `iterationsUsed: 0`).
     2. le cas contradictoire (`Analyze Orchestrated - Deep Path`) → observe les **3 appels parallèles** E/S/G, la synthèse, puis le verdict de l'Evaluator !
2. **Exercice 2 — Routage intelligent basé sur la qualité des données** :
   - Modifie `EsgAnalysisRouter` pour déclencher aussi `DEEP_ANALYSIS` si `dataQualityNotes` contient un mot-clé de risque (ex. `"préliminaire"`, `"incomplet"`, `"non audité"`), même si tous les deltas sont `<= 3.0`. Écris le test unitaire correspondant.
3. **Exercice 3 — Limiter le temps d'exécution en parallélisation** :
   - Ajoute un timeout explicite (`orTimeout` / `get(timeout, TimeUnit.SECONDS)`) sur les `CompletableFuture` des piliers E/S/G afin qu'un appel bloqué ne gèle jamais un thread Tomcat en production.
