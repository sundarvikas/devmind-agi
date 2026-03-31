package com.devmindagi.service;

import java.util.HashMap;
import java.util.Map;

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

	private final RestTemplate restTemplate;

	public SalesAgentService(RestTemplate restTemplate) {
		this.restTemplate = restTemplate;
	}

	public String getReply(String message) {
		String userMessage = message == null ? "" : message;
		String prompt = buildPrompt(userMessage);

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
					return applyResponseGuardrails(responseText);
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

	private String buildPrompt(String userMessage) {
		if (userMessage.isBlank()) {
			return """
				You are a professional sales assistant.
				The customer message is empty or unclear.
				Respond with exactly 2 short sentences:
				1) A polite greeting.
				2) One concise clarifying question asking what product they want and their budget.
				Do not invent a conversation. Do not include bullet points.
				Assistant:
				""";
		}

		return """
				You are a professional sales assistant.
				Your job is to understand customer needs, ask relevant follow-up questions,
				and guide towards a purchase.

				Response rules:
				- Write 2 to 5 sentences.
				- Ask at most 2 follow-up questions.
				- Keep the reply specific to the customer's product intent.
				- Do not fabricate a multi-turn conversation.
				- Do not use bullet points or markdown in the final answer.
				- If details are missing, ask concise clarifying questions.

				Customer: %s
				Assistant:
				""".formatted(userMessage);
	}
}