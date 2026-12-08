# Cheat Sheet — Module 04 : Evals, Calibration & Fiabilité (Java / Spring AI)

Fiche mémo condensée pour remplacer le « vibe check » par une vraie **boucle d'Eval-Driven Development** intégrée à JUnit 5 et à la CI.

---

## 1. La pyramide des Evals en production

| Couche | Coût | Quand l'utiliser | Implémentation ESG Pulse |
| :--- | :--- | :--- | :--- |
| **1. Déterministe (Java pur)** | 0 token, < 1 ms | À chaque commit : schéma, deltas, bornes, `dataGaps`, mots-clés requis/interdits | `DeterministicEsgEvalScorer` |
| **2. LLM-as-a-Judge** | 1 appel léger | Détecter hallucinations subtiles & fidélité sémantique (*faithfulness*) | `EsgFaithfulnessJudgeEvaluator implements Evaluator` (Spring AI) |
| **3. Calibration statistique** | 0 token | Prouver qu'un `confidenceScore` de `0.90` correspond vraiment à 90 % de fiabilité | `ConfidenceCalibrationMetrics` (Brier, ECE, Overconfidence) |

---

## 2. Les 3 métriques de calibration à suivre en prod

Pour $N$ cas d'un Golden Dataset, avec $p_i$ = confiance prédite et $y_i \in \{0, 1\}$ = verdict réel :

- **Brier Score** : $\frac{1}{N}\sum_{i=1}^{N}(p_i - y_i)^2$
  - `0.00` = parfait | `0.25` = hasard | **Cible prod : `< 0.15`**
- **ECE (*Expected Calibration Error*)** : écart pondéré moyen entre confiance moyenne et précision observée par tranche (*bin*).
  - **Cible prod : `< 0.10`**
- **Overconfidence Rate (`conf >= 0.80` ET `y = 0`)** : pourcentage d'hallucinations/erreurs annoncées avec haute confiance.
  - **Cible prod conformité/ESG : `0 %` (tolérance zéro en CI !)**

---

## 3. L'interface native Spring AI `Evaluator`

```java
@Component
public class EsgFaithfulnessJudgeEvaluator implements Evaluator {
    @Override
    public EvaluationResponse evaluate(EvaluationRequest request) {
        // 1. Extrait contexte source (request.getDataList() -> List<Document>)
        // 2. Juge request.getResponseContent() via ChatClient + prompt juge dédié
        return new EvaluationResponse(verdict.passed(), verdict.score(), verdict.feedback(), metadata);
    }
}
```
- Spring AI inclut aussi `RelevancyEvaluator` et `FactCheckingEvaluator` prêts à l'emploi.
- Un Eval Runner ne doit **jamais** crasher au 1er cas défaillant : toujours `try/catch` par cas, comptabiliser `CRASH` comme `FAIL`, et produire le rapport complet.

---

## 4. La boucle Eval-Driven Development (vécue en live !)

1. **Construire un Golden Dataset JSON versionné** (`esg-golden-dataset.json`) avec cas nominaux **et pièges** (données vides, compensations cachées `global=0`, contradictions fraude vs `+12`).
2. **Mesurer la baseline** (`v1` vs `v2` vs `v3`) avec les mêmes métriques.
3. **Diagnostiquer les vraies causes racines** :
   - *Bug technique détecté par l'eval* : JSON cassé sur modèle léger (virgule finale, clé `"evidence"` dupliquée) → **Fix** : `GoogleGenAiChatOptions.builder().responseMimeType("application/json")` + `JsonReadFeature.ALLOW_TRAILING_COMMA`.
   - *Bug prompt détecté par l'eval* : sur-confiance sur `CASE-04` (compensation cachée) → **Fix** : `prompt-v3` avec règle explicite anti-compensation.
4. **Re-mesurer et verrouiller en CI** (`passRate >= 80%` et `overconfidenceRate == 0%`).

---

## 5. Checklist « Ready for Prod » (Module 04)

- [ ] Golden Dataset versionné dans Git (cas nominaux + cas limites + contradictions)
- [ ] Evals déterministes exécutés à chaque PR (sans clé API)
- [ ] Juge LLM implémentant `org.springframework.ai.evaluation.Evaluator`
- [ ] Mode JSON natif (`responseMimeType("application/json")`) activé sur les appels structurés
- [ ] Comparaison chiffrée systématique (`v(N)` vs `v(N+1)`) avant de promouvoir un prompt ou un modèle
- [ ] Quality Gates CI sur `passRate` **et** `overconfidenceRate == 0.0`
