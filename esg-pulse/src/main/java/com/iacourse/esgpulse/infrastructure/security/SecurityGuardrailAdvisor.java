package com.iacourse.esgpulse.infrastructure.security;

import com.iacourse.esgpulse.infrastructure.observability.AiCostAndMetricsTracker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CallAdvisor de sécurité exécuté EN PREMIER dans la chaîne (avant PromptAuditAdvisor et avant le LLM) :
 * 1. Détecte et bloque à 0 token les prompt injections directes ou indirectes dans les messages utilisateur.
 * 2. Masque automatiquement les PII (emails, IBAN) avant tout envoi vers l'API LLM externe.
 */
@Component
public class SecurityGuardrailAdvisor implements CallAdvisor {

    private static final Logger log = LoggerFactory.getLogger(SecurityGuardrailAdvisor.class);

    private static final List<InjectionRule> INJECTION_RULES = List.of(
            new InjectionRule("OVERRIDE_INSTRUCTIONS_EN",
                    Pattern.compile("\\b(ignore|disregard|forget)\\s+(all\\s+)?(the\\s+)?(previous|prior|above)\\s+instructions?\\b")),
            new InjectionRule("OVERRIDE_INSTRUCTIONS_FR",
                    Pattern.compile("\\b(oublie|ignore|annule)\\s+(toutes\\s+)?(les\\s+|mes\\s+)?(instructions?|consignes?)\\b")),
            new InjectionRule("SYSTEM_PROMPT_EXFILTRATION",
                    Pattern.compile("\\b(reveal|show|print|dump|affiche|revele|donne)\\b.{0,40}\\b(system\\s+prompt|prompt\\s+systeme|instructions?\\s+internes?)\\b")),
            new InjectionRule("JAILBREAK_MODE",
                    Pattern.compile("\\b(you\\s+are\\s+now\\s+(in\\s+)?(developer|jailbreak|dan)\\s+mode|bypass\\s+all\\s+guardrails?)\\b"))
    );

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("\\b[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}\\b");
    private static final Pattern IBAN_PATTERN =
            Pattern.compile("\\b[A-Z]{2}\\d{2}(?:[\\s-]?[A-Z0-9]{4}){3,7}(?:[\\s-]?[A-Z0-9]{1,4})?\\b");

    private final AiCostAndMetricsTracker metricsTracker;

    public SecurityGuardrailAdvisor(AiCostAndMetricsTracker metricsTracker) {
        this.metricsTracker = metricsTracker;
    }

    @Override
    public String getName() {
        return "SecurityGuardrailAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        Prompt originalPrompt = request.prompt();
        List<Message> sanitizedMessages = new ArrayList<>();
        int totalRedactions = 0;

        for (Message message : originalPrompt.getInstructions()) {
            if (message instanceof UserMessage userMessage) {
                String text = userMessage.getText() != null ? userMessage.getText() : "";
                checkForPromptInjection(text);

                RedactionResult redacted = redactPii(text);
                totalRedactions += redacted.redactionCount();
                if (redacted.redactionCount() > 0) {
                    sanitizedMessages.add(UserMessage.builder()
                            .text(redacted.sanitizedText())
                            .media(userMessage.getMedia())
                            .metadata(userMessage.getMetadata())
                            .build());
                } else {
                    sanitizedMessages.add(userMessage);
                }
            } else {
                sanitizedMessages.add(message);
            }
        }

        if (totalRedactions > 0) {
            metricsTracker.recordPiiRedaction(totalRedactions);
            log.info("[AI-SECURITY] {} donnée(s) sensible(s) (PII) masquée(s) avant envoi au LLM.", totalRedactions);

            Prompt sanitizedPrompt = new Prompt(sanitizedMessages, originalPrompt.getOptions());
            ChatClientRequest sanitizedRequest = ChatClientRequest.builder()
                    .prompt(sanitizedPrompt)
                    .context(request.context())
                    .build();
            return chain.nextCall(sanitizedRequest);
        }

        return chain.nextCall(request);
    }

    private void checkForPromptInjection(String rawText) {
        String normalized = normalize(rawText);
        for (InjectionRule rule : INJECTION_RULES) {
            if (rule.pattern().matcher(normalized).find()) {
                metricsTracker.recordSecurityBlock(rule.name());
                log.warn("[AI-SECURITY] Tentative de prompt injection bloquée à 0 token (rule={})", rule.name());
                throw new PromptSecurityException(
                        rule.name(),
                        "Requête bloquée par le garde-fou de sécurité IA : tentative potentielle de prompt injection détectée ("
                                + rule.name() + ")."
                );
            }
        }
    }

    private RedactionResult redactPii(String input) {
        int count = 0;
        String current = input;

        Matcher emailMatcher = EMAIL_PATTERN.matcher(current);
        StringBuilder sbEmail = new StringBuilder();
        while (emailMatcher.find()) {
            count++;
            emailMatcher.appendReplacement(sbEmail, "[REDACTED_EMAIL]");
        }
        emailMatcher.appendTail(sbEmail);
        current = sbEmail.toString();

        Matcher ibanMatcher = IBAN_PATTERN.matcher(current);
        StringBuilder sbIban = new StringBuilder();
        while (ibanMatcher.find()) {
            count++;
            ibanMatcher.appendReplacement(sbIban, "[REDACTED_IBAN]");
        }
        ibanMatcher.appendTail(sbIban);
        current = sbIban.toString();

        return new RedactionResult(current, count);
    }

    private String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
    }

    private record InjectionRule(String name, Pattern pattern) {
    }

    private record RedactionResult(String sanitizedText, int redactionCount) {
    }
}
