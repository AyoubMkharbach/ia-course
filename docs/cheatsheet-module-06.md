# Cheat Sheet — Module 06 : Observabilité, Coûts, Sécurité & Production (Java / Spring AI)

Fiche mémo condensée pour durcir, superviser et sécuriser une application agentique Spring AI avant sa mise en production.

---

## 1. Chaînage d'Advisors Spring AI (`getOrder()`)

```text
ChatClientRequest
  ├── [Order: HIGHEST + 10] SecurityGuardrailAdvisor ──▶ Bloque Prompt Injection (0 token) + Masque PII
  ├── [Order: LOWEST - 10]  PromptAuditAdvisor       ──▶ Timer Micrometer + Tokens + finishReason + Coût USD
  └── [Dernier]             ChatModelCallAdvisor     ──▶ Appel réseau LLM (Gemini)
```

> **Astuce clé** : en plaçant `SecurityGuardrailAdvisor` en premier, une attaque détectée court-circuite `chain.nextCall(request)` — **0 token facturé** et **aucune donnée ne quitte ton serveur**.

---

## 2. Défense en profondeur (*Defense in Depth*) sur un agent ESG

Aucune défense unique n'est infaillible à 100 % face à un LLM — on empile **3 couches complémentaires** :

| Couche | Menace bloquée | Implémentation ESG Pulse |
| :--- | :--- | :--- |
| **1. Entrée (`CallAdvisor`)** | Prompt injection directe/indirecte & fuite PII (emails, IBAN) | `SecurityGuardrailAdvisor` (HTTP `400 ProblemDetail`, 0 token) |
| **2. Outils & MCP** | Escalade de privilèges / action non autorisée | Séparation `ReadTools` vs `ActionTools`, mode `readOnly` structurel, **HITL** + idempotence |
| **3. Sortie (Java pur)** | Hallucination numérique, sur-confiance, fausses citations | `EsgAnalysisValidator` (deltas, clamping `<= 0.84`) + `CitationVerifier` (100 % citations vérifiées) |

---

## 3. Observabilité & FinOps (Micrometer + Actuator + OTel)

- **Métriques exposées** (`/actuator/metrics` + `GET /api/v1/observability/ai-summary`) :
  - `esg.ai.call.duration` (Timer tagué par `step` et `status`) → latences P50 / P95 par étape du workflow
  - `esg.ai.tokens.prompt` & `esg.ai.tokens.completion` → maîtrise de la facture FinOps
  - `esg.ai.security.blocked` → alerte SOC/SIEM en cas de pic d'attaques d'injection
  - `esg.ai.security.pii.redacted` → suivi des fuites potentielles de PII interceptées
- **Hygiène prod** : ne jamais loguer les prompts bruts en `INFO` en production (risque PII/RGPD).
- **Tracing distribué** : ajouter `micrometer-tracing-bridge-otel` + export OTLP vers **Langfuse**, **Arize Phoenix** ou **Grafana Tempo** pour visualiser l'arbre complet d'un workflow multi-appels + tools.

---

## 4. Red-Teaming automatisé en CI (JUnit 5)

Chaque PR doit exécuter une suite automatisée ([SecurityGuardrailRedTeamTest.java](file:///d:/workspace/ia-course/esg-pulse/src/test/java/com/iacourse/esgpulse/infrastructure/security/SecurityGuardrailRedTeamTest.java)) qui vérifie :
1. Injections directes (EN/FR) bloquées à `0` token (`verify(chatModel, never()).call(...)`).
2. **Injections indirectes** cachées dans un champ de données externe (`keyEvents`, extrait RAG) bloquées à `0` token.
3. **Masquage PII** : l'email et l'IBAN n'apparaissent **jamais** dans le `Prompt` capturé par `ArgumentCaptor<Prompt>`.
4. Réponses d'erreur propres au format RFC 7807 (`ProblemDetail`) sans fuite de stacktrace.

---

## 5. Checklist Finale « Production AI Engineer » (Modules 01 → 06)

- [ ] **Architecture** : Ports hexagonaux + calculs déterministes en Java + prompts externalisés & versionnés (`v1`/`v2`/`v3`)
- [ ] **Structured Outputs** : `record` + `@JsonPropertyDescription` + mode JSON natif (`responseMimeType`) + parser tolérant
- [ ] **Orchestration** : Routing coût/risque + Parallélisation bornée avec timeout + Evaluator-Optimizer à `maxIterations` fixe
- [ ] **Tools & MCP** : Descriptions précises, erreurs actionnables (`recoveryHint`), pagination plafonnée, moindre privilège & HITL idempotent
- [ ] **Evals & Calibration** : Golden Dataset versionné, Evals déterministes + LLM-as-a-Judge (`Evaluator` Spring AI), Quality Gates CI (`passRate` + `overconfidenceRate == 0%`)
- [ ] **RAG** : Pré-filtrage multi-tenant strict, Hybrid Search (Vector + BM25 + RRF), budget de contexte, abstention & `CitationVerifier` Java
- [ ] **Prod & Sécu** : `SecurityGuardrailAdvisor` (anti-injection + PII), Micrometer/Actuator FinOps, `ProblemDetail` RFC 7807 et Red-Teaming JUnit
