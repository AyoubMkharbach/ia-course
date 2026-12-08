# Cheat Sheet — Module 02 : Patterns Agentiques & Orchestration (Java / Spring AI)

Fiche mémo condensée pour concevoir des workflows LLM multi-étapes **rapides, bornés et auditables** en Java.

---

## 1. Workflows (Java) vs Agents Autonomes (LLM)

- **Workflow** : le graphe de contrôle est écrit en **Java** (`if`, `for`, `CompletableFuture`) → prévisible, auditable, coût/latence bornés. **Par défaut en prod** (finance, ESG, conformité).
- **Agent autonome** : le LLM décide lui-même des outils et du nombre d'étapes → réservé aux tâches ouvertes/imprévisibles *(Module 03)*.

> **Règle d'or** : *Ne paie jamais un agent autonome si un workflow déterministe en Java résout le problème.*

---

## 2. Les 4 patterns implémentés & leur coût réel

| Pattern | Rôle | Implémentation | Coût mesuré sur ESG Pulse |
| :--- | :--- | :--- | :--- |
| **Routing** | Éviter de surpayer les cas simples | `if` Java (0 token) sur deltas + mots-clés qualité (`préliminaire`, `non audité`...) | **-58 % de tokens** sur les cas calmes (`FAST_PATH` : 1 appel / ~2.5k tok) |
| **Parallelization** | Spécialiser par pilier sans multiplier la latence | 3 `CompletableFuture` sur `ThreadPoolTaskExecutor` borné | **×2.9 plus rapide** (`685 ms` au lieu de `1 989 ms` en séquentiel) |
| **Evaluator-Optimizer** | Auto-corriger un brouillon via un critique indépendant | Boucle `for` bornée (`maxIterations = 2`) avec `EvaluationFeedback` | `DEEP_ANALYSIS` = **5 appels** (1re passe OK) ou **7 appels max** (avec révision) |
| **`CallAdvisor`** *(Spring AI)* | Séparer le technique (latence, tokens, logs, sécu) du métier | `implements CallAdvisor` branché via `.defaultAdvisors(...)` | 0 duplication sur les 4 appels LLM |

---

## 3. Spring AI vs Java pur : qui fait quoi ?

| Brique | Fournie par | Utilisation |
| :--- | :--- | :--- |
| `CallAdvisor` / `CallAdvisorChain` | **Spring AI** | Intercepte `ChatClientRequest` / `ChatClientResponse` autour de chaque appel LLM |
| `advisors(s -> s.param("workflowStep", ...))` | **Spring AI** | Passe du contexte par appel vers les Advisors |
| `ChatResponse.getMetadata().getUsage()` | **Spring AI** | Lit `promptTokens` / `completionTokens` de manière agnostique du provider |
| `.entity(MonRecord.class)` | **Spring AI** | Structured outputs multi-contrats (`PillarDriver`, `EsgAnalysisResult`, `EvaluationFeedback`) |
| `EsgAnalysisRouter`, `CompletableFuture`, boucle `for` | **Java / Spring Boot** | Graphe d'orchestration lisible, typé et testable en JUnit |

> **Attention à la nuance** : l'Evaluator du Module 02 est un **pattern runtime** (un appel `ChatClient` qui corrige avant livraison). L'interface `org.springframework.ai.evaluation.Evaluator` de Spring AI sert surtout aux **tests automatisés hors-ligne / CI** *(Module 04)*.

---

## 4. Template `CallAdvisor` (Spring AI 1.0 / 1.1)

```java
public class PromptAuditAdvisor implements CallAdvisor {
    public String getName() { return "PromptAuditAdvisor"; }
    public int getOrder() { return Ordered.LOWEST_PRECEDENCE - 10; }

    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String step = String.valueOf(request.context().getOrDefault("workflowStep", "DEFAULT"));
        long start = System.nanoTime();
        ChatClientResponse response = chain.nextCall(request); // appel réel au LLM
        long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        Usage usage = response.chatResponse().getMetadata().getUsage();
        log.info("[AI-AUDIT] step={} latencyMs={} totalTokens={}", step, latencyMs, usage.getTotalTokens());
        return response;
    }
}
```

**Astuce clé** : quand ton service utilise `.call().entity(MyRecord.class)`, il perd l'accès à `ChatResponseMetadata` (`Usage`). Le `CallAdvisor` voit encore la réponse brute **avant** conversion, donc il capture les tokens sans polluer ton métier.

---

## 5. Les 4 garde-fous indispensables en production

1. **Toujours borner la boucle Evaluator-Optimizer** (`maxEvaluatorIterations = 2`) → jamais de boucle infinie ni de facture incontrôlée.
2. **Ne rejeter dans l'Evaluator que sur des défauts réels** (factualité, omissions majeures, calibration) → un critique perfectionniste consomme systématiquement toutes les itérations.
3. **Executor dédié et borné** (`corePoolSize=3, maxPoolSize=6`) → protège contre les `429 Too Many Requests` et évite de saturer `ForkJoinPool.commonPool()`.
4. **Timeout explicite sur les `CompletableFuture`** :
   ```java
   CompletableFuture.allOf(futures).get(timeoutMs, TimeUnit.MILLISECONDS);
   // En catch (TimeoutException) -> futures.forEach(f -> f.cancel(true));
   ```
   Un appel LLM bloqué ne doit jamais geler un thread HTTP Tomcat.

---

## 6. Checklist « Ready for Prod » (Module 02)

- [ ] Router déterministe avant les pipelines coûteux (deltas + signaux de qualité de données)
- [ ] Appels indépendants parallélisés sur un `Executor` dédié et borné
- [ ] Timeout + `cancel(true)` sur tous les appels parallèles (testé en JUnit)
- [ ] Boucle Evaluator-Optimizer strictement bornée (`maxIterations`)
- [ ] `CallAdvisor` en place pour tracer étape, latence et tokens de chaque appel
- [ ] Réponse du workflow enrichie des métadonnées d'exécution (`route`, `evaluatorIterations`, `approvedByEvaluator`, `evaluatorIssues`)
