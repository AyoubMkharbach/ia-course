# Cheat Sheet — Module 01 : Fondations & Structured Outputs (Java / Spring AI)

Fiche mémo condensée pour concevoir et industrialiser un service LLM fiable en Java.

---

## 1. Architecture Hexagonale pour l'IA

```text
API / Métier ──▶ [Port: EsgAnalyzerPort] ◀── [Adapter: SpringAiEsgAnalyzer] ──▶ Spring AI ChatClient ──▶ LLM
```

- **Jamais de `ChatClient` dans un controller ou un service métier.**
- Le domaine ne connaît que des `record` métier et une interface `Port`.
- **Gains** : tests sans clé API, changement de modèle/SDK sans impact métier, ajout propre de décorateurs (cache, retry, tracing, guardrails).

---

## 2. Déterministe (Java) vs Probabiliste (LLM)

| Responsabilité | Où la placer ? | Exemple ESG Pulse |
| :--- | :--- | :--- |
| Arithmétique, agrégations, deltas | **Java (déterministe)** | `overallDelta()`, `deltaE`, `deltaS`, `deltaG` |
| Validation de bornes / invariants | **Java (déterministe)** | `confidenceScore ∈ [0.0, 1.0]`, clamping `<= 0.84` si `dataGaps` |
| Traçabilité / métadonnées techniques | **Java (déterministe)** | Forcer `promptVersion` en sortie plutôt que croire le LLM |
| Synthèse, corrélation texte ↔ chiffres | **LLM (probabiliste)** | `executiveSummary`, `drivers`, `confidenceJustification` |
| Détection de zones d'ombre / incohérences | **LLM (probabiliste)** | `dataGaps` sur une chute inexpliquée |

> **Règle d'or** : *Ne paie jamais un LLM (ni en tokens, ni en risque d'hallucination) pour faire un calcul que Java fait en 1 ns avec 100 % de fiabilité.*

---

## 3. Structured Outputs typés avec Spring AI

```java
public record EsgAnalysisResult(
    @JsonPropertyDescription("Variation globale exacte (courant - précédent)")
    double overallDelta,

    @JsonPropertyDescription("Score strictement entre 0.0 et 1.0 selon la rubrique")
    double confidenceScore,

    @JsonPropertyDescription("Zones d'ombre ou écarts non expliqués (liste vide si aucune)")
    List<String> dataGaps
) {}
```

```java
EsgAnalysisResult raw = chatClient.prompt()
        .user(u -> u.text(promptResource).params(params))
        .call()
        .entity(EsgAnalysisResult.class); // BeanOutputConverter -> JSON Schema + parsing
```

- `@JsonPropertyDescription` agit comme un **micro-prompt au niveau du JSON Schema** : court, précis, très respecté par les modèles.
- Pense à **nettoyer les listes** renvoyées par le LLM (`null`, `[""]`, `["   "]`) avant d'appliquer ta logique métier.

---

## 4. Prompt Engineering de Production

1. **Externalisé & versionné (immuable)** :
   - Fichiers `src/main/resources/prompts/<nom>-v1.st`, `-v2.st`.
   - **Ne jamais écraser un prompt en prod** : crée une nouvelle version, injecte `promptVersion` via config (`application.yml`), et enregistre-la sur chaque sortie.
2. **Rubrique d'ancrage pour tout score numérique** :
   - Sans paliers explicites (`0.85–1.00`, `0.60–0.84`, `0.30–0.59`, `0.00–0.29`), un LLM sur-estime presque toujours sa confiance (`0.80–0.95`).
3. **1-Shot / Few-Shot ciblé** :
   - Ajoute un exemple court sur les **cas piégeux** (données manquantes, classifications frontières) plutôt que sur le cas trivial.
4. **Piège Spring AI (`.st` / StringTemplate)** :
   - `{` et `}` sont réservés aux variables `{companyName}`.
   - Évite le JSON brut `{ ... }` dans tes exemples few-shot à l'intérieur d'un `.st` (ou échappe `\{ \}`) pour éviter un crash StringTemplate au runtime.
5. **Température basse (`0.0 – 0.2`)** :
   - Indispensable pour l'extraction, l'analyse financière/ESG et les sorties JSON reproductibles.

---

## 5. Garde-fous Post-LLM : quelle stratégie choisir ?

| Type d'anomalie | Stratégie recommandée | Exemple |
| :--- | :--- | :--- |
| Corruption grave / donnée fausse | **Fail-fast (`throw`)** | `overallDelta` halluciné, `confidenceScore = 1.4`, résultat `null` |
| Dérive bornable / règle métier simple | **Clamping + log `WARN` + trace** | `dataGaps` non vide avec `confidenceScore = 0.92` -> plafonné à `0.84` |
| Défaut sémantique complexe (ton, oubli) | **Boucle Evaluator-Optimizer** *(Module 02)* | Synthèse trop vague ou événement clé ignoré |

> **Pourquoi loguer un `WARN` lors d'un clamping ?** Un garde-fou silencieux cache une dérive du prompt ou d'une mise à jour du modèle. Le `WARN` (et plus tard une métrique Micrometer) te prévient que le LLM a dérapé.

---

## 6. Stratégie de Tests IA en Java

- **Tests unitaires rapides (CI systématique, 0 clé API, < 2s)** :
  - Mock **`ChatModel`** (pas `ChatClient` !).
  - Construis un vrai `ChatClient.builder(mockChatModel).build()`.
  - Tu testes réellement : le rendu du template `.st`, les variables injectées (`ArgumentCaptor<Prompt>`), la désérialisation `BeanOutputConverter` et tes garde-fous Java.
- **Tests d'intégration live (`*LiveIT`)** :
  - Gated par `@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")`.
  - Vérifient les invariants souples (non-vide, bornes, schéma valide) sans asserter une phrase mot pour mot.

---

## 7. Checklist « Ready for Prod » (Module 01)

- [ ] Appel LLM isolé derrière un Port métier
- [ ] Clé API injectée par variable d'environnement (jamais commitée)
- [ ] Prompt externalisé en `.st` et versionné (`v1`, `v2`...)
- [ ] `promptVersion` présent dans la réponse / les logs
- [ ] Tous les calculs déterministes faits en Java avant l'appel
- [ ] Sortie typée en `record` avec `@JsonPropertyDescription`
- [ ] Garde-fous post-LLM testés en JUnit (bornes, cohérence, listes vides/blanches)
- [ ] Au moins 1 cas piégeux (données contradictoires / manquantes) testé en live
