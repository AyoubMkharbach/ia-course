# Module 04 — Evals, Calibration & Fiabilité (Le cœur de la prod)

## Objectif du module
Passer du **« vibe check »** (*« j'ai testé 2 fois dans Bruno et ça avait l'air bien »*) à une vraie **ingénierie d'évaluation automatisée** en Java / JUnit 5 :
1. Construire un **Golden Dataset** versionné couvrant cas nominaux, compensations cachées et pièges contradictoires.
2. Combiner **Évaluateurs déterministes** (rapides, gratuits) + **LLM-as-a-Judge** via l'interface native Spring AI **`Evaluator`**.
3. Mesurer mathématiquement la **calibration du `confidenceScore`** (*Brier Score*, *ECE*, *Overconfidence Rate*) pour éliminer les hallucinations confiantes.
4. Comparer objectivement **`v1` vs `v2`** (ou deux modèles) avant toute mise en production.

---

## 1. La pyramide des Evals en production

```text
               /\
              /  \      3. Calibration statistique (Brier, ECE, Overconfidence)
             /────\        -> Mesure si un 0.90 vaut vraiment 90% de fiabilité
            /      \
           /────────\   2. LLM-as-a-Judge (Spring AI Evaluator)
          /          \     -> Évalue la fidélité factuelle & les nuances sémantiques
         /────────────\
        /              \ 1. Evals déterministes (Code Java pur, 0 token)
       /────────────────\   -> Schéma, deltas, bornes, mots-clés requis/interdits
```

> **Règle d'or** : commence toujours par les **Evals déterministes** (gratuits, 100 % reproductibles), puis ajoute **LLM-as-a-Judge** uniquement pour ce que du code Java ne peut pas juger (fidélité sémantique, ton, raisonnement).

---

## 2. Calibrer ton `confidenceScore` : les 3 métriques clés

Un LLM qui sort `confidenceScore = 0.92` alors que son analyse est fausse est **plus dangereux** en finance/ESG qu'un LLM qui dit `0.40`.

Sur un Golden Dataset de $N$ cas, pour chaque cas $i$, on dispose de :
- $p_i \in [0, 1]$ : le `confidenceScore` annoncé par l'agent,
- $y_i \in \{0, 1\}$ : `1` si l'analyse passe nos critères d'évaluation, `0` sinon.

### Les 3 métriques calculées par `ConfidenceCalibrationMetrics`
1. **Brier Score** :
   $$\text{Brier} = \frac{1}{N}\sum_{i=1}^{N}(p_i - y_i)^2$$
   - `0.00` = calibration parfaite (`1.0` quand juste, `0.0` quand faux).
   - `0.25` = aussi utile qu'un pile ou face (`0.5` partout).
   - **Cible prod** : `< 0.15`.
2. **ECE (*Expected Calibration Error*)** :
   - On regroupe les prédictions par tranches (*bins*, ex. `[0–0.25)`, `[0.25–0.50)`, `[0.50–0.75)`, `[0.75–1.0]`).
   - Dans chaque tranche, on compare la **confiance moyenne annoncée** vs la **précision réellement observée**.
   - **Cible prod** : `< 0.10`.
3. **Overconfidence Rate (la métrique n°1 en conformité ESG)** :
   - Part des cas où l'agent annonce **`confidenceScore >= 0.80`** alors que l'analyse est **fausse** ($y_i = 0$).
   - **Cible prod** : **`0 %`** !

---

## 3. L'interface native Spring AI `Evaluator`

Dans `org.springframework.ai.evaluation`, Spring AI fournit :
- `Evaluator` (`EvaluationResponse evaluate(EvaluationRequest request)`)
- `EvaluationRequest(userText, dataList, responseContent)`
- `EvaluationResponse(pass, score, feedback, metadata)`
- Des implémentations prêtes à l'emploi (`RelevancyEvaluator`, `FactCheckingEvaluator`) et la possibilité d'écrire ton propre juge métier : notre **`EsgFaithfulnessJudgeEvaluator implements Evaluator`** !

> **Règle d'or LLM-as-a-Judge** : le juge doit avoir un prompt dédié **binaire ou à rubrique courte** (`pass` + `score` + `unsupportedClaims`), idéalement avec un **modèle différent** ou une température `0.0` pour limiter le biais d'auto-validation (*self-preference bias*).

---

## 4. Architecture du Module 04 dans `esg-pulse`

- **Golden Dataset JSON** : `src/test/resources/evals/esg-golden-dataset.json` (6 cas couvrant nominaux, partiels, chute `-18` inexpliquée, **compensation cachée** `global = 0` mais `E = -10` / `S = +10`, trimestre calme, et **contradiction flagrante** score `+12` malgré scandale de fraude !).
- **Couche 1 (Déterministe)** : `DeterministicEsgEvalScorer` (vérifie delta, fourchette de confiance attendue, `dataGaps`, faits requis, spéculations interdites).
- **Couche 2 (LLM-as-a-Judge Spring AI)** : `EsgFaithfulnessJudgeEvaluator implements Evaluator` + prompt `esg-judge-faithfulness-v1.st`.
- **Couche 3 (Calibration)** : `ConfidenceCalibrationMetrics` (Brier Score, ECE, Overconfidence Rate, rapport formaté).
- **Tests CI** :
  - `EsgEvalHarnessTest` : 100 % rapide, sans clé API, vérifie tout le moteur d'éval + la validité du Golden Dataset.
  - `EsgGoldenDatasetLiveEvalIT` : benchmark live sur **vrai Gemini** (`mvn test -Dtest=EsgGoldenDatasetLiveEvalIT` avec `$env:GEMINI_API_KEY`) qui exécute les 6 cas sur `v1` et `v2`, affiche le tableau comparatif + Brier/ECE/Overconfidence, et vérifie le seuil CI (`passRate >= 80%`).

---

## 5. Exercices pratiques du Module 04

1. **Exercice 1 — Lancer le benchmark live `v1` vs `v2` sur Gemini** :
   - Exécute `mvn test -Dtest=EsgGoldenDatasetLiveEvalIT` (avec `$env:GEMINI_API_KEY` défini) et analyse le tableau comparatif généré : pass rate, Brier score, ECE, Overconfidence Rate, et quels cas pièges posent problème !
2. **Exercice 2 — Ajouter 2 nouveaux cas pièges dans le Golden Dataset** :
   - Ajoute un cas `CASE-07-EMPTY-EVENTS` (aucun événement fourni sur les deux trimestres mais variation de `-7.0`) et un cas `CASE-08-POSITIVE-AUDIT` (hausse `+8.0` entièrement auditée et justifiée -> confiance `>= 0.85`).
3. **Exercice 3 — Gate CI sur l'Overconfidence Rate** :
   - Ajoute une règle dans `EsgGoldenDatasetLiveEvalIT` qui fait **échouer le build CI** dès que `overconfidenceRate > 0.0` (zéro tolérance pour une hallucination confiante `>= 0.80`).
