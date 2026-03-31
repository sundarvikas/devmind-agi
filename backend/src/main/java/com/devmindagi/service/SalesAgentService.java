package com.devmindagi.service;

import org.springframework.stereotype.Service;

@Service
public class SalesAgentService {

	public String getReply(String message) {
		if (message != null && message.toLowerCase().contains("laptop")) {
			return "Great! What type of laptop are you looking for?";
		}
		return "Can you tell me more about what you're looking for?";
	}
}