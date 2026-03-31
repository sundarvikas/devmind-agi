package com.devmindagi.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Service
public class SalesAgentService {

	private static final String OLLAMA_URL = "http://localhost:11434/api/generate";
	private static final String OLLAMA_MODEL = "phi3:mini";
	private static final String FALLBACK_MESSAGE = "Sorry, I couldn't process your request right now.";
	private static final String REPETITION_FALLBACK_MESSAGE = "Let me clarify that better. Could you tell me your budget and main use?";
	private static final int MAX_RESPONSE_CHARS = 550;
	private static final String DEFAULT_SESSION_ID = "default-session";
	private static final int MAX_INTERACTIONS = 5;
	private static final int MAX_MEMORY_LINES = MAX_INTERACTIONS * 2;
	private static final String GENERIC_DOMAIN_DRIFT_FALLBACK = "Let me stay focused. Could you confirm what product, use case, and budget you want?";
	private static final Pattern BUDGET_PATTERN = Pattern.compile("\\b(\\d{1,3})\\s*[kK]\\b|\\b(\\d{4,6})\\b");

	private final RestTemplate restTemplate;
	private final Map<String, List<String>> conversationMemory = new ConcurrentHashMap<>();
	private final Map<String, SessionContext> sessionContexts = new ConcurrentHashMap<>();

	public SalesAgentService(RestTemplate restTemplate) {
		this.restTemplate = restTemplate;
	}

	public String getReply(String message) {
		return getReply(null, message);
	}

	public String getReply(String sessionId, String message) {
		String resolvedSessionId = normalizeSessionId(sessionId);
		String userMessage = message == null ? "" : message;

		SessionContext sessionContext = sessionContexts.computeIfAbsent(resolvedSessionId, key -> new SessionContext());
		updateSessionContext(sessionContext, userMessage);

		List<String> sessionConversation = conversationMemory.computeIfAbsent(
				resolvedSessionId,
				key -> Collections.synchronizedList(new ArrayList<>()));

		appendConversationLine(sessionConversation, "User: " + userMessage);
		String prompt = buildPrompt(sessionConversation, userMessage, sessionContext);

		Map<String, Object> requestBody = new HashMap<>();
		requestBody.put("model", OLLAMA_MODEL);
		requestBody.put("prompt", prompt);
		requestBody.put("stream", false);

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);

		HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(requestBody, headers);

		try {
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
					OLLAMA_URL,
					HttpMethod.POST,
					requestEntity,
					new ParameterizedTypeReference<>() {
					});
			Map<String, Object> body = response.getBody();
			if (body != null) {
				Object modelResponse = body.get("response");
				if (modelResponse instanceof String responseText && !responseText.isBlank()) {
					// Guardrail #1 and #2 are applied here before returning model output.
					String guardedResponse = applyResponseGuardrails(responseText);
					String focusedResponse = enforceDomainFocus(guardedResponse, sessionContext);
					appendConversationLine(sessionConversation, "Assistant: " + focusedResponse);
					return focusedResponse;
				}
			}
		} catch (RestClientException | ClassCastException ex) {
			return FALLBACK_MESSAGE;
		}

		return FALLBACK_MESSAGE;
	}

	private String applyResponseGuardrails(String responseText) {
		if (hasObviousRepetition(responseText)) {
			return REPETITION_FALLBACK_MESSAGE;
		}
		return capResponseLength(responseText);
	}

	private String capResponseLength(String text) {
		String cleaned = text == null ? "" : text.trim();
		if (cleaned.length() <= MAX_RESPONSE_CHARS) {
			return cleaned;
		}

		int safeEnd = cleaned.lastIndexOf(' ', MAX_RESPONSE_CHARS);
		if (safeEnd < 1) {
			safeEnd = MAX_RESPONSE_CHARS;
		}

		return cleaned.substring(0, safeEnd).trim();
	}

	private boolean hasObviousRepetition(String text) {
		String cleaned = text == null ? "" : text.trim();
		if (cleaned.isEmpty()) {
			return false;
		}

		String[] sentences = cleaned.split("(?<=[.!?])\\s+");
		Map<String, Integer> sentenceCounts = new HashMap<>();
		for (String sentence : sentences) {
			String normalized = sentence.toLowerCase().replaceAll("[^a-z0-9 ]", "").trim();
			if (normalized.isBlank()) {
				continue;
			}
			int count = sentenceCounts.getOrDefault(normalized, 0) + 1;
			sentenceCounts.put(normalized, count);
			if (count >= 2) {
				return true;
			}
		}

		String normalizedText = cleaned.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
		if (normalizedText.isBlank()) {
			return false;
		}

		String[] words = normalizedText.split(" ");
		if (words.length < 8) {
			return false;
		}

		Map<String, Integer> phraseCounts = new HashMap<>();
		for (int i = 0; i <= words.length - 4; i++) {
			String phrase = words[i] + " " + words[i + 1] + " " + words[i + 2] + " " + words[i + 3];
			int count = phraseCounts.getOrDefault(phrase, 0) + 1;
			phraseCounts.put(phrase, count);
			if (count >= 3) {
				return true;
			}
		}

		return false;
	}

	private String buildPrompt(List<String> sessionConversation, String userMessage, SessionContext sessionContext) {
		String conversation = String.join("\n", snapshotConversation(sessionConversation));
		String product = sessionContext.productType == null ? "unknown" : sessionContext.productType;
		String useCase = sessionContext.useCase == null ? "unknown" : sessionContext.useCase;
		String budget = sessionContext.budget == null ? "unknown" : sessionContext.budget;

		if (userMessage.isBlank()) {
			return """
				You are a professional sales assistant.

				STRICT RULES:
				- NEVER change product domain unless user explicitly changes it.
				- ALWAYS stay within the current product category.
				- Combine all known details before responding.

				Current Context:
				Product: %s
				Use Case: %s
				Budget: %s

				Conversation:
				%s

				Respond with exactly 2 short sentences:
				1) A polite greeting.
				2) One concise clarifying question asking what product they want and their budget.
				Do not include bullet points or markdown in the final answer.

				User: %s
				Assistant:
				""".formatted(product, useCase, budget, conversation, userMessage);
		}

		return """
				You are a professional sales assistant.

				STRICT RULES:
				- NEVER change product domain unless user explicitly changes it.
				- ALWAYS stay within the current product category.
				- Combine all known details before responding.

				Current Context:
				Product: %s
				Use Case: %s
				Budget: %s

				Conversation:
				%s

				Response rules:
				- Write 2 to 5 sentences.
				- Ask at most 2 follow-up questions.
				- Keep the reply specific to the latest customer intent.
				- Do not use bullet points or markdown in the final answer.
				- If details are missing, ask concise clarifying questions.

				User: %s
				Assistant:
				""".formatted(product, useCase, budget, conversation, userMessage);
	}

	private void updateSessionContext(SessionContext sessionContext, String userMessage) {
		String message = userMessage == null ? "" : userMessage.toLowerCase();
		if (message.isBlank()) {
			return;
		}

		String detectedProduct = detectProductType(message);
		if (detectedProduct != null) {
			sessionContext.productType = detectedProduct;
		}

		String detectedUseCase = detectUseCase(message);
		if (detectedUseCase != null) {
			sessionContext.useCase = detectedUseCase;
		}

		String detectedBudget = detectBudget(message);
		if (detectedBudget != null) {
			sessionContext.budget = detectedBudget;
		}
	}

	private String detectProductType(String message) {
		if (containsWord(message, "laptop") || containsWord(message, "notebook")) {
			return "laptop";
		}
		if (containsWord(message, "phone") || containsWord(message, "smartphone") || containsWord(message, "mobile")) {
			return "phone";
		}
		if (containsWord(message, "tablet")) {
			return "tablet";
		}
		return null;
	}

	private String detectUseCase(String message) {
		if (containsWord(message, "gaming") || containsWord(message, "game")) {
			return "gaming";
		}
		if (containsWord(message, "office") || containsWord(message, "work")) {
			return "office";
		}
		if (containsWord(message, "study") || containsWord(message, "student")) {
			return "study";
		}
		if (containsWord(message, "editing") || containsWord(message, "design")) {
			return "content creation";
		}
		return null;
	}

	private String detectBudget(String message) {
		Matcher matcher = BUDGET_PATTERN.matcher(message);
		if (!matcher.find()) {
			return null;
		}

		if (matcher.group(1) != null) {
			return matcher.group(1) + "k";
		}
		if (matcher.group(2) != null) {
			return matcher.group(2);
		}
		return null;
	}

	private boolean containsWord(String source, String word) {
		return source.matches(".*\\b" + Pattern.quote(word) + "s?\\b.*");
	}

	private String enforceDomainFocus(String response, SessionContext sessionContext) {
		if (sessionContext.productType == null || sessionContext.productType.isBlank()) {
			return response;
		}

		String normalizedResponse = response == null ? "" : response.toLowerCase();
		String product = sessionContext.productType.toLowerCase();
		if (containsWord(normalizedResponse, product)) {
			return response;
		}

		return buildDomainDriftFallback(sessionContext);
	}

	private String buildDomainDriftFallback(SessionContext sessionContext) {
		String productType = sessionContext.productType == null ? "" : sessionContext.productType.trim();
		String useCase = sessionContext.useCase == null ? "" : sessionContext.useCase.trim();
		String budget = sessionContext.budget == null ? "" : sessionContext.budget.trim();

		if (productType.isBlank() && useCase.isBlank() && budget.isBlank()) {
			return GENERIC_DOMAIN_DRIFT_FALLBACK;
		}

		StringBuilder fallback = new StringBuilder("Let me stay focused. You're looking for ");
		if (!productType.isBlank()) {
			fallback.append("a ").append(productType);
			if (!useCase.isBlank()) {
				fallback.append(" for ").append(useCase);
			}
		} else {
			fallback.append("something");
			if (!useCase.isBlank()) {
				fallback.append(" for ").append(useCase);
			}
		}

		if (!budget.isBlank()) {
			fallback.append(" within ").append(budget).append(" budget");
		}

		fallback.append(". Could you confirm anything else like brand or battery preference?");
		return fallback.toString();
	}

	private String normalizeSessionId(String sessionId) {
		if (sessionId == null || sessionId.isBlank()) {
			return DEFAULT_SESSION_ID;
		}
		return sessionId.trim();
	}

	private void appendConversationLine(List<String> sessionConversation, String line) {
		synchronized (sessionConversation) {
			sessionConversation.add(line == null ? "" : line);
			while (sessionConversation.size() > MAX_MEMORY_LINES) {
				sessionConversation.remove(0);
			}
		}
	}

	private List<String> snapshotConversation(List<String> sessionConversation) {
		synchronized (sessionConversation) {
			return new ArrayList<>(sessionConversation);
		}
	}

	private static final class SessionContext {
		private String productType;
		private String useCase;
		private String budget;
	}
}