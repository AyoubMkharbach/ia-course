# Module 01 — Fondations & Structured Outputs fiables

## Objectif du module
Construire une base **production-ready** pour intégrer un LLM en Java avec Spring AI, sans coupler ton domaine métier au SDK IA et sans faire confiance aveuglément aux sorties du modèle.

---

## 1. Les 4 règles d'architecture IA en Java

### Règle 1 : Isoler le LLM derrière un Port (Architecture Hexagonale)
Ton code métier ne doit jamais importer `ChatClient` directement.
- **Domaine (`domain/port/EsgAnalyzerPort`)** : exprime le besoin métier (`EsgAnalysisResult analyze(EsgVariationInput input)`).
- **Infrastructure (`infrastructure/ai/SpringAiEsgAnalyzer`)** : implémente l'appel Spring AI + Gemini.

**Pourquoi en prod ?** Tu peux tester ton domaine sans clé API, changer de modèle ou de framework (Spring AI -> LangChain4j) sans toucher au métier, et ajouter des décorateurs (cache, fallback, tracing) proprement.

### Règle 2 : Ne fais jamais calculer ce qui est déterministe au LLM
Dans notre prompt `esg-variation-analysis-v1.st`, **Java calcule les deltas** (`overallDelta`, `deltaE`, `deltaS`, `deltaG`) avant d'appeler Gemini.
- **Déterministe (Java)** : calculs arithmétiques, validation des bornes (`[0.0, 1.0]`), cohérence des écarts.
- **Probabiliste (LLM)** : synthèse textuelle, corrélation entre événements et variations, identification de zones d'ombre (`dataGaps`).

### Règle 3 : Structured Outputs typés + `@JsonPropertyDescription`
En Spring AI, `.entity(EsgAnalysisResult.class)` utilise `BeanOutputConverter` pour injecter automatiquement un JSON Schema dérivé de ton `record` Java.
L'annotation `@JsonPropertyDescription` sur chaque champ du record sert directement de **micro-prompt au niveau du schéma** : elle guide le modèle beaucoup plus fiablement qu'un long paragraphe en texte libre.

### Règle 4 : Prompts externalisés & versionnés
Un prompt est du **code de production**.
- Stocké dans `src/main/resources/prompts/esg-variation-analysis-v1.st` (jamais concaténé dans une classe Java).
- Chaque `EsgAnalysisResult` embarque `promptVersion` (`v1`) pour tracer quelle version du prompt a produit quelle analyse en base ou dans les logs.

---

## 2. Piège classique sur le « Score de Confiance »

Demander à un LLM *« donne un score de confiance entre 0 et 1 »* sans **rubrique explicite** produit presque toujours des scores sur-confiants regroupés entre `0.80` et `0.95`, même quand les données sont manquantes !

Dans ce Module 01, nous posons deux premiers garde-fous :
1. **Une rubrique d'ancrage par paliers** dans le prompt (`0.85-1.00`, `0.60-0.84`, `0.30-0.59`, `0.00-0.29`).
2. **Une validation déterministe post-LLM** en Java (bornes strictes + garde-fou si `dataGaps` est non vide).

*(Au Module 04, on ira beaucoup plus loin en mesurant mathématiquement la calibration réelle avec un Golden Dataset !)*

---

## 3. Lancer & tester le projet

### Tests unitaires (sans clé API)
```powershell
cd esg-pulse
mvn test
```

### Lancer l'application avec Google Gemini
```powershell
$env:GEMINI_API_KEY="ta-cle-api-google-ai-studio"
mvn spring-boot:run
```

Puis tester avec l'échantillon intégré :
```powershell
# Récupérer un payload d'exemple
$sample = Invoke-RestMethod http://localhost:8080/api/v1/esg/sample

# Lancer l'analyse Gemini
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/esg/analyze `
  -ContentType "application/json" `
  -Body ($sample | ConvertTo-Json -Depth 5)
```

---

## 4. Exercices pratiques du Module 01

Une fois que les tests passent, réalise ces 3 exercices progressifs (on pourra les revoir ensemble) :

1. **Exercice 1 — Garde-fou métier déterministe** :
   Dans `SpringAiEsgAnalyzer`, ajoute une règle qui vérifie que si `result.dataGaps()` est non vide, le `confidenceScore` ne peut pas dépasser `0.85` (ou lève une alerte / plafonne avec justification). Écris le test unitaire correspondant.
2. **Exercice 2 — Cas piégeux « Données contradictoires »** :
   Ajoute un second endpoint `/api/v1/esg/sample/contradictory` où le score Environnement chute de `-18` points mais aucun événement environnemental n'est fourni dans `currentSnapshot.keyEvents()`. Observe comment Gemini réagit sur `dataGaps` et `confidenceScore`.
3. **Exercice 3 — Prompt v2 (Few-Shot)** :
   Crée `esg-variation-analysis-v2.st` en ajoutant un exemple court (*1-shot*) d'analyse attendue sur un cas avec données incomplètes, et bascule la propriété `esg.ai.prompt-version` pour comparer `v1` vs `v2`.
